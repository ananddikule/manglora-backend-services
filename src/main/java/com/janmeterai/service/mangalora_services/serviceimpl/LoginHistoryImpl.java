package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DeviceHistory;
import com.janmeterai.service.mangalora_services.model.LoginHistoryEntry;
import com.janmeterai.service.mangalora_services.service.LoginHistory;
import com.janmeterai.service.shared.UserEntity;
import jakarta.servlet.http.HttpServletRequest;
import java.sql.ResultSet;
import java.sql.SQLException;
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

    private static String status(ResultSet row, Instant now) throws SQLException {
        Timestamp expiry=row.getTimestamp("expires_at");
        if(expiry==null)return row.getString("event_type");
        String reason=row.getString("end_reason");
        if(reason!=null)return reason;
        return expiry.toInstant().isAfter(now)?"ACTIVE":"EXPIRED";
    }

    @Override
    public List<DeviceHistory> devices(UUID user, UUID current, int page) {
        Instant now=Instant.now();
        // Partition before paging. A missing installation stays a singleton, even if a
        // different installation UUID happens to match that legacy event's ID.
        return db.query("""
                select * from (
                    select id,device_name,signed_in_at,event_type,expires_at,end_reason,
                           row_number() over (device_group order by signed_in_at desc,id desc) as position_in_group,
                           count(*) over device_group as activity_count,
                           count(*) filter (where id=?) over device_group as current_count,
                           count(*) filter (where ended_at is null and expires_at>?) over device_group as active_count,
                           count(*) filter (where event_type in ('FAILED','DISABLED')) over device_group as failed_count,
                           count(reported_at) over device_group as reported_count,
                           count(*) filter (where end_reason='TOKEN_REUSE') over device_group as token_reuse_count
                    from login_history where user_id=?
                    window device_group as (partition by installation,case when installation is null then id end)
                ) grouped where position_in_group=1 order by signed_in_at desc,id desc limit 25 offset ?
                """,(r,n)->new DeviceHistory(r.getObject("id",UUID.class),r.getString("device_name"),
                        r.getLong("current_count")>0,r.getTimestamp("signed_in_at").toInstant(),status(r,now),
                        r.getLong("activity_count"),r.getLong("active_count"),r.getLong("failed_count"),
                        r.getLong("reported_count"),r.getLong("token_reuse_count")),current,Timestamp.from(now),user,25L*page);
    }

    @Override
    public List<LoginHistoryEntry> page(UUID user, UUID current, int page, UUID anchor) {
        Instant now=Instant.now();
        // The first event returned by the summary is the upper bound for every detail page.
        String scope=anchor==null?"":"""
                join login_history a on a.user_id=h.user_id and a.id=?
                    and (h.installation=a.installation or h.id=a.id)
                    and (h.signed_in_at,h.id)<=(a.signed_in_at,a.id)
                """;
        Object[] args=anchor==null?new Object[]{user,25L*page}:new Object[]{anchor,user,25L*page};
        return db.query("""
                select h.id,h.event_type,h.device_name,h.new_device,h.ip_address,h.signed_in_at,h.last_seen_at,
                       h.expires_at,h.ended_at,h.end_reason,h.reported_at
                from login_history h %s
                where h.user_id=? order by h.signed_in_at desc,h.id desc limit 25 offset ?
                """.formatted(scope),(r,n)->{
            UUID id=r.getObject("id",UUID.class);
            Instant start=r.getTimestamp("signed_in_at").toInstant();
            Timestamp seen=r.getTimestamp("last_seen_at"),end=r.getTimestamp("ended_at");
            String event=r.getString("event_type");
            Instant ended=end==null?null:end.toInstant();
            String status=status(r,now);
            if("EXPIRED".equals(status))ended=r.getTimestamp("expires_at").toInstant();
            long seconds=r.getTimestamp("expires_at")==null?0:Math.max(0,Duration.between(start,ended==null?now:ended).getSeconds());
            return new LoginHistoryEntry(id,event,r.getString("device_name"),r.getBoolean("new_device"),r.getString("ip_address"),
                    start,seen==null?null:seen.toInstant(),ended,status,seconds,id.equals(current),r.getTimestamp("reported_at")!=null);
        },args);
    }
}
