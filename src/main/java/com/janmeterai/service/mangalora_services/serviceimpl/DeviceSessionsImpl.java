package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.Device;
import com.janmeterai.service.mangalora_services.model.Grant;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.mangalora_services.service.LoginHistory;
import com.janmeterai.service.shared.UserEntity;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DeviceSessionsImpl implements DeviceSessions {
    private record Entry(UUID user, long version, String hash, Instant expiry) {}
    private final SecureRandom random = new SecureRandom();
    private final JdbcTemplate db;
    private final UserRepository users;
    private final LoginHistory history;

    DeviceSessionsImpl(JdbcTemplate db, UserRepository users, LoginHistory history) {
        this.history=history;
        this.db = db;
        this.users = users;
    }

    private String generate(UUID id) {
        byte[] nonce = new byte[32];
        random.nextBytes(nonce);
        return id + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(nonce);
    }

    private static String digest(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Transactional
    @Override
    public Grant open(UserEntity user, String device, String event) {
        UUID id = UUID.randomUUID();
        Instant now = Instant.now(), end = now.plus(Duration.ofDays(30));
        String token = generate(id);
        String label = device == null || device.isBlank() ? "Android" : device.strip();
        db.update("delete from device_sessions where expires_at <= current_timestamp");
        db.update("""
                insert into device_sessions (id,user_id,auth_version,device_name,current_hash,created_at,last_used_at,expires_at)
                values (?,?,?,?,?,?,?,?)
                """,id,user.getId(),user.getAuthVersion(),label.substring(0,Math.min(100,label.length())),
                digest(token),Timestamp.from(now),Timestamp.from(now),Timestamp.from(end));
        history.record(id,user,event,device,now,end);
        return new Grant(id,user,token,end);
    }

    // Return null instead of throwing inside this transaction so replay revocation commits.
    @Transactional
    @Override
    public Grant rotate(String token) {
        if(token==null || !token.matches("[0-9a-f-]{36}\\.[a-zA-Z0-9_-]{43}"))return null;
        UUID id;
        try { id=UUID.fromString(token.substring(0,36)); }
        catch(IllegalArgumentException invalid){return null;}
        var rows=db.query("""
                select user_id,auth_version,current_hash,expires_at from device_sessions where id=? for update
                """,(r,n)->new Entry(r.getObject(1,UUID.class),r.getLong(2),r.getString(3),r.getTimestamp(4).toInstant()),id);
        if(rows.isEmpty())return null;
        Entry row=rows.get(0);
        String hash=digest(token);
        if(!MessageDigest.isEqual(hash.getBytes(StandardCharsets.US_ASCII),row.hash().getBytes(StandardCharsets.US_ASCII))){
            if(Boolean.TRUE.equals(db.queryForObject(
                    "select exists(select 1 from consumed_refresh_tokens where session_id=? and token_hash=?)",
                    Boolean.class,id,hash))) revoke(row.user(),id,"TOKEN_REUSE");
            return null;
        }
        UserEntity user=users.findById(row.user()).orElse(null);
        if(user==null||!user.isActive()||row.version()!=user.getAuthVersion()||!row.expiry().isAfter(Instant.now())){
            revoke(row.user(),id,"INVALIDATED");
            return null;
        }
        String next=generate(id);
        db.update("insert into consumed_refresh_tokens(token_hash,session_id) values (?,?)",hash,id);
        db.update("update device_sessions set current_hash=?,last_used_at=current_timestamp where id=?",digest(next),id);
        history.seen(id);
        return new Grant(id,user,next,row.expiry());
    }

    @Override
    public boolean live(UUID id, UserEntity user) {
        boolean live=Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from device_sessions where id=? and user_id=? and auth_version=?
                and expires_at>current_timestamp)
                """,Boolean.class,id,user.getId(),user.getAuthVersion()));
        if(live)history.seen(id);
        return live;
    }

    @Override
    public List<Device> list(UserEntity user, UUID current) {
        // Keep legacy sessions without an installation separate, even when an installation UUID
        // happens to match a legacy session ID. Prefer the caller's own session as representative.
        return db.query("""
                select id,device_name,created_at,last_used,expires_at,session_count
                from (
                    select s.id,s.device_name,s.created_at,s.expires_at,
                           max(greatest(s.last_used_at,h.last_seen_at)) over device as last_used,
                           count(*) over device as session_count,
                           row_number() over (device order by case when s.id=? then 0 else 1 end,
                                              s.created_at desc,s.id desc) as priority
                    from device_sessions s
                    left join login_history h on h.user_id=s.user_id and h.id=s.id
                    where s.user_id=? and s.auth_version=? and s.expires_at>current_timestamp
                    window device as (partition by h.installation,case when h.installation is null then s.id end)
                ) ranked where priority=1
                order by case when id=? then 0 else 1 end,last_used desc,id desc
                """,(r,n)->new Device(r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3).toInstant(),
                        r.getTimestamp(4).toInstant(),r.getTimestamp(5).toInstant(),current.equals(r.getObject(1,UUID.class)),
                        r.getInt("session_count")),current,user.getId(),user.getAuthVersion(),current);
    }

    @Transactional
    @Override
    public void logoutDevice(UserEntity user, UUID current, UUID selected) {
        // A device-list action selects a whole installation, including this device.
        // A delayed background logout must not invalidate a later sign-in.
        UUID id=selected==null?current:selected;
        var ids=db.queryForList("""
                select s.id from device_sessions s
                where s.user_id=? and s.auth_version=? and s.expires_at>current_timestamp
                  and (s.id=? or exists (
                      select 1 from device_sessions target
                      join login_history a on a.user_id=target.user_id and a.id=target.id
                      join login_history h on h.user_id=a.user_id and h.installation=a.installation
                      where target.id=? and target.user_id=s.user_id and target.auth_version=s.auth_version
                        and target.expires_at>current_timestamp and h.id=s.id
                        and (? or s.created_at<=target.created_at)
                  ))
                order by s.id for update
                """,UUID.class,user.getId(),user.getAuthVersion(),id,id,selected!=null);
        String reason=ids.contains(current)?"LOGOUT":"REMOTE_LOGOUT";
        for(UUID session:ids)revoke(user.getId(),session,reason);
    }

    @Transactional
    @Override
    public void revoke(UUID user, UUID id, String reason) {
        db.update("delete from device_sessions where user_id=? and id=?",user,id);
        history.end(user,id,reason);
    }
    @Transactional
    @Override
    public void revokeAll(UUID user, String reason) {
        db.update("delete from device_sessions where user_id=?",user);
        history.endAll(user,reason);
    }
}
