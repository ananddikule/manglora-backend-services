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
        return db.query("""
                select id,device_name,created_at,last_used_at,expires_at from device_sessions
                where user_id=? and auth_version=? and expires_at>current_timestamp order by last_used_at desc
                """,(r,n)->new Device(r.getObject(1,UUID.class),r.getString(2),r.getTimestamp(3).toInstant(),
                        r.getTimestamp(4).toInstant(),r.getTimestamp(5).toInstant(),current.equals(r.getObject(1,UUID.class))),
                user.getId(),user.getAuthVersion());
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
