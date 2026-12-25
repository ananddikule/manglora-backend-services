package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.mangalora_services.service.LoginHistory;
import com.janmeterai.service.shared.UserEntity;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class LoginHistoryImpl implements LoginHistory {
    private final JdbcTemplate db;
    private final HttpServletRequest request;

    LoginHistoryImpl(JdbcTemplate db,HttpServletRequest request){
        this.db=db;
        this.request=request;
    }

    @Override
    public void record(UUID id, UserEntity user, String event, String device, Instant start, Instant expiry) {
        UUID install=null;
        String raw=request.getHeader("X-Installation-Id");
        if(raw!=null)try{install=UUID.fromString(raw);}catch(IllegalArgumentException ignored){}
        boolean first=install!=null&&expiry!=null&&Boolean.FALSE.equals(db.queryForObject("""
                select exists(select 1 from login_history where user_id=? and installation=? and expires_at is not null)
                """,Boolean.class,user.getId(),install));
        String label=device==null||device.isBlank()?"Unknown device":device.strip();
        db.update("""
                insert into login_history (id,user_id,event_type,device_name,installation,new_device,ip_address,
                    signed_in_at,last_seen_at,expires_at) values (?,?,?,?,?,?,?,?,?,?)
                """,id,user.getId(),event,label.substring(0,Math.min(100,label.length())),install,first,
                request.getRemoteAddr(),Timestamp.from(start),expiry==null?null:Timestamp.from(start),
                expiry==null?null:Timestamp.from(expiry));
    }

    @Override
    public void seen(UUID id) {
        db.update("""
                update login_history set last_seen_at=current_timestamp where id=? and ended_at is null
                and last_seen_at < ?
                """,id,Timestamp.from(Instant.now().minusSeconds(30)));
    }

    @Override
    public void end(UUID user, UUID id, String reason) {
        db.update("""
                update login_history set ended_at=current_timestamp,end_reason=?
                where user_id=? and id=? and ended_at is null and expires_at>current_timestamp
                """,reason,user,id);
    }

    @Override
    public void endAll(UUID user, String reason) {
        db.update("""
                update login_history set ended_at=current_timestamp,end_reason=?
                where user_id=? and ended_at is null and expires_at>current_timestamp
                """,reason,user);
    }

    @Override
    public boolean report(UUID user, UUID id) {
        return db.update("""
                update login_history set reported_at=coalesce(reported_at,current_timestamp)
                where user_id=? and id=?
                """,user,id)>0;
    }

    @Override
    public UUID laterLogin(UUID user, UUID current) {
        return db.query("""
                select h.id from login_history h join login_history me on me.id=? and me.user_id=h.user_id
                where h.user_id=? and h.signed_in_at>me.signed_in_at and h.expires_at is not null
                and h.reported_at is null and h.event_type='LOGIN'
                order by h.signed_in_at desc,h.id desc limit 1
                """,(r,n)->r.getObject(1,UUID.class),current,user).stream().findFirst().orElse(null);
    }

    @Override
    public List<LoginHistoryEntry> page(UUID user, UUID current, int page) {
        Instant now=Instant.now();
        return db.query("""
                select id,event_type,device_name,new_device,ip_address,signed_in_at,last_seen_at,
                       expires_at,ended_at,end_reason,reported_at
                from login_history where user_id=? order by signed_in_at desc,id desc limit 25 offset ?
                """,(r,n)->{
            UUID id=r.getObject("id",UUID.class);
            Instant start=r.getTimestamp("signed_in_at").toInstant();
            Timestamp seen=r.getTimestamp("last_seen_at"),expiry=r.getTimestamp("expires_at"),end=r.getTimestamp("ended_at");
            String event=r.getString("event_type");
            Instant ended=end==null?null:end.toInstant();
            String status=expiry==null?event:r.getString("end_reason");
            if(status==null){
                if(expiry.toInstant().isAfter(now))status="ACTIVE";
                else {status="EXPIRED";ended=expiry.toInstant();}
            }
            long seconds=expiry==null?0:Math.max(0,Duration.between(start,ended==null?now:ended).getSeconds());
            return new LoginHistoryEntry(id,event,r.getString("device_name"),r.getBoolean("new_device"),r.getString("ip_address"),
                    start,seen==null?null:seen.toInstant(),ended,status,seconds,id.equals(current),r.getTimestamp("reported_at")!=null);
        },user,25L*page);
    }
}
