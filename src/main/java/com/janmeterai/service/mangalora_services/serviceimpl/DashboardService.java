package com.janmeterai.service.mangalora_services.serviceimpl;

import java.time.*;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class DashboardService {
    private final JdbcTemplate db;
    private final ProviderService providers;
    public DashboardService(JdbcTemplate db,ProviderService providers){this.db=db;this.providers=providers;}

    public record Booking(UUID id,String client,String event,String service,LocalDate day,String status,UUID linkId,
                          UUID managerId,UUID clientId){}
    public record Change(String expected,String status){}
    public record Page(List<Booking> rows,boolean more){}
    public record Overview(LocalDate today,Map<String,Long> totals,Map<String,Long> profiles,
                           Map<String,Long> demos,Map<String,Long> bookings,List<Booking> upcoming){}

    // Table identifiers are fixed here and never supplied by callers.
    static final Map<String,String> TABLES=Map.ofEntries(
        Map.entry("HALL","hall"),Map.entry("PHOTOGRAPHER","photographer"),Map.entry("MEHENDI","mehendi"),
        Map.entry("DECORATORS","decorator"),Map.entry("CATERERS","caterer"),Map.entry("MAKEUP_ARTIST","makeup"),
        Map.entry("BRIDAL_SERVICES","bride_groom"),Map.entry("DJ","dj_sound"),Map.entry("FLORISTS","florist"),
        Map.entry("TENT","tent"),Map.entry("FURNITURE","furniture"),Map.entry("TRANSPORTATION","transport"),
        Map.entry("ACCOMMODATION","accommodation"),Map.entry("CAKES","cake"),Map.entry("DESSERTS","dessert"),
        Map.entry("EVENT_ANCHORS","anchor"),Map.entry("PRINTING_SERVICES","printing"),Map.entry("FIRECRACKER_SERVICES","firecracker"));
    private static final String COUNTS=TABLES.entrySet().stream().map(e->
        "SELECT '"+e.getKey()+"' AS category,count(*),count(case when demo then 1 end) FROM "+e.getValue()+"_profiles")
        .collect(Collectors.joining(" UNION ALL "));
    private static final Set<String> STATUSES=Set.of("PENDING","CONFIRMED","COMPLETED","CANCELLED","DECLINED");
    private static final RowMapper<Booking> ROW=(r,i)->new Booking(r.getObject("id",UUID.class),r.getString("client"),
        r.getString("event_name"),r.getString("service"),r.getObject("event_day",LocalDate.class),r.getString("status"),
        r.getObject("link_id",UUID.class),r.getObject("manager_id",UUID.class),r.getObject("client_id",UUID.class));
    private static LocalDate today(){return LocalDate.now(ZoneId.of("Asia/Kolkata"));}

    @Transactional(readOnly=true,isolation=org.springframework.transaction.annotation.Isolation.REPEATABLE_READ)
    public Overview overview(){
        LocalDate day=today();
        Map<String,Long> totals=new HashMap<>(),profiles=new TreeMap<>(),demos=new TreeMap<>(),bookings=new TreeMap<>();
        db.query(COUNTS,r->{
            profiles.put(r.getString(1),r.getLong(2));
            demos.put(r.getString(1),r.getLong(3));
        });
        totals.put("profiles",profiles.values().stream().mapToLong(Long::longValue).sum());
        totals.put("demos",demos.values().stream().mapToLong(Long::longValue).sum());
        db.query("SELECT role,count(*),count(case when active then 1 end),count(case when created_at>=? then 1 end) FROM app_users GROUP BY role",
            r->{
                String role=r.getString(1);
                totals.put(role,r.getLong(2));
                totals.merge("users",r.getLong(2),Long::sum);
                totals.merge("activeUsers",r.getLong(3),Long::sum);
                if(role.equals("APP_USER")){
                    totals.put("activeClients",r.getLong(3));
                    totals.put("newClients",r.getLong(4));
                }
            },OffsetDateTime.now(ZoneOffset.UTC).minusDays(30));
        totals.put("sessions",db.queryForObject("""
            SELECT count(*) FROM device_sessions s JOIN app_users u ON u.id=s.user_id
            WHERE u.active AND u.auth_version=s.auth_version AND s.expires_at>CURRENT_TIMESTAMP
            """,Long.class));
        totals.put("repeatClients",db.queryForObject("""
            SELECT count(*) FROM (SELECT u.id FROM app_users u JOIN dashboard_bookings b
            ON b.client_id=u.id OR (b.client_id IS NULL AND lower(b.client)=u.username)
            WHERE u.role='APP_USER' AND b.status='COMPLETED' GROUP BY u.id HAVING count(*)>=2) recurring
            """,Long.class));
        db.query("""
            SELECT service,status,count(*),count(case when event_day>=? then 1 end),
            count(case when event_day=? then 1 end),count(case when event_day between ? and ? then 1 end)
            FROM dashboard_bookings GROUP BY service,status
            """,r->{
                long count=r.getLong(3);
                bookings.merge(r.getString(1),count,Long::sum);
                totals.merge("ALL",count,Long::sum);
                totals.merge(r.getString(2),count,Long::sum);
                if("CONFIRMED".equals(r.getString(2))){
                    totals.merge("UPCOMING",r.getLong(4),Long::sum);
                    totals.merge("TODAY",r.getLong(5),Long::sum);
                    totals.merge("WEEK",r.getLong(6),Long::sum);
                    totals.merge("OVERDUE",count-r.getLong(4),Long::sum);
                }
            },day,day,day,day.plusDays(6));
        return new Overview(day,totals,profiles,demos,bookings,query("UPCOMING",day,3,0));
    }

    private List<Booking> query(String filter,LocalDate day,int limit,int offset){
        String where;
        List<Object> args=new ArrayList<>();
        switch(filter){
            case "ALL" -> where="1=1";
            case "TODAY","WEEK","UPCOMING","OVERDUE" -> {
                where="status='CONFIRMED' AND event_day "+switch(filter){
                    case "TODAY" -> "= ?";
                    case "WEEK" -> "BETWEEN ? AND ?";
                    case "OVERDUE" -> "< ?";
                    default -> ">= ?";
                };
                args.add(day);
                if(filter.equals("WEEK"))args.add(day.plusDays(6));
            }
            default -> {
                if(STATUSES.contains(filter))where="status=?";
                else if(TABLES.containsKey(filter))where="service=?";
                else throw new ResponseStatusException(BAD_REQUEST);
                args.add(filter);
            }
        }
        args.add(limit);args.add(offset);
        return db.query("SELECT * FROM dashboard_bookings WHERE "+where+" ORDER BY event_day,id LIMIT ? OFFSET ?",ROW,args.toArray());
    }
    public Page bookings(String filter,int page){
        if(page<0||page>Integer.MAX_VALUE/50)throw new ResponseStatusException(BAD_REQUEST);
        var rows=query(filter,today(),51,page*50);
        return new Page(rows.subList(0,Math.min(50,rows.size())),rows.size()>50);
    }

    @Transactional
    public Booking create(Booking b){
        if(b.id()==null||b.service()==null||!TABLES.containsKey(b.service())||b.day()==null||b.day().isBefore(today())
            ||b.client()==null||b.client().isBlank()||b.client().length()>160||b.event()==null||b.event().isBlank()||b.event().length()>160
            ||!("PENDING".equals(b.status())||"CONFIRMED".equals(b.status())))throw new ResponseStatusException(BAD_REQUEST);
        if (b.clientId()!=null && !activeClient(b.clientId()).equalsIgnoreCase(b.client().strip()))
            throw new ResponseStatusException(BAD_REQUEST,"Client account and username must match");
        providers.checkBooking(b.service(),b.linkId(),b.day());
        try{
            db.update("INSERT INTO dashboard_bookings(id,client,event_name,service,event_day,status,link_id,client_id) VALUES (?,?,?,?,?,?,?,?)",
                b.id(),b.client().strip(),b.event().strip(),b.service(),b.day(),b.status(),b.linkId(),b.clientId());
        }catch(org.springframework.dao.DuplicateKeyException e){throw new ResponseStatusException(CONFLICT);}
        return find(b.id());
    }
    private Booking find(UUID id){
        return db.query("SELECT * FROM dashboard_bookings WHERE id=?",ROW,id).stream().findFirst()
            .orElseThrow(()->new ResponseStatusException(NOT_FOUND));
    }

    private String activeClient(UUID clientId) {
        return db.queryForList("SELECT username FROM app_users WHERE id=? AND active AND role='APP_USER' FOR UPDATE",
            String.class,clientId).stream().findFirst().orElseThrow(()->new ResponseStatusException(BAD_REQUEST,"Active client required"));
    }

    @Transactional
    public Booking linkClient(UUID id,UUID clientId,String expected){
        if (!"PENDING".equals(expected) && !"CONFIRMED".equals(expected)) throw new ResponseStatusException(BAD_REQUEST);
        activeClient(clientId);
        // Retain the original booking label and never transfer a booking to another customer.
        if (db.update("UPDATE dashboard_bookings SET client_id=? WHERE id=? AND client_id IS NULL AND status=?",
                clientId,id,expected)!=1) throw new ResponseStatusException(CONFLICT);
        return find(id);
    }
    @Transactional
    public Booking manager(UUID id,UUID managerId,UUID expected){
        Booking booking=find(id);
        if(!Objects.equals(booking.managerId(),expected))throw new ResponseStatusException(CONFLICT);
        if(managerId!=null && db.queryForList("SELECT id FROM app_users WHERE id=? AND active AND role='EVENT_MANAGER' FOR UPDATE",
            UUID.class,managerId).isEmpty())throw new ResponseStatusException(BAD_REQUEST);
        int changed=expected==null
            ?db.update("UPDATE dashboard_bookings SET manager_id=? WHERE id=? AND manager_id IS NULL",managerId,id)
            :db.update("UPDATE dashboard_bookings SET manager_id=? WHERE id=? AND manager_id=?",managerId,id,expected);
        if(changed!=1)throw new ResponseStatusException(CONFLICT);
        return find(id);
    }

    public record Event(LocalDate day,String client,String event,String service,String status){}
    public List<Event> calendar(UUID manager){
        return db.query("SELECT event_day,client,event_name,service,status FROM dashboard_bookings WHERE manager_id=? ORDER BY event_day,id",
            (r,i)->new Event(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3),r.getString(4),r.getString(5)),manager);
    }

    @Transactional
    public Booking assign(UUID id,UUID linkId){
        Booking b=find(id);
        if(b.linkId()!=null||!("PENDING".equals(b.status())||"CONFIRMED".equals(b.status())))
            throw new ResponseStatusException(CONFLICT);
        providers.checkBooking(b.service(),linkId,b.day());
        if(db.update("UPDATE dashboard_bookings SET link_id=? WHERE id=? AND link_id IS NULL AND status=?",
            linkId,id,b.status())!=1)throw new ResponseStatusException(CONFLICT);
        return find(id);
    }
    @Transactional
    public Booking change(UUID id,Change c){
        Booking b=find(id);
        if(!b.status().equals(c.expected()))throw new ResponseStatusException(CONFLICT);
        boolean allowed=switch(b.status()){
            case "PENDING" -> "DECLINED".equals(c.status())||"CONFIRMED".equals(c.status())&&!b.day().isBefore(today());
            case "CONFIRMED" -> "CANCELLED".equals(c.status())||"COMPLETED".equals(c.status())&&!b.day().isAfter(today());
            default -> false;
        };
        if(!allowed)throw new ResponseStatusException(BAD_REQUEST);
        if(db.update("UPDATE dashboard_bookings SET status=? WHERE id=? AND status=?",c.status(),id,c.expected())!=1)
            throw new ResponseStatusException(CONFLICT);
        return find(id);
    }
}
