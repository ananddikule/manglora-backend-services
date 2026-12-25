package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.shared.UserRole;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.*;

@Service
public class ProviderService {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final UserRepository users;
    public ProviderService(JdbcTemplate db,ObjectMapper json,UserRepository users){
        this.db=db;this.json=json;this.users=users;
    }
    public record Link(UUID id,String service,UUID profileId,String name,UUID userId){}
    public record Assignment(String service,UUID profileId,UUID userId,boolean remove){}
    public record Entry(LocalDate day,String event,String client,String status){}
    public record CalendarData(Link link,Data data,List<Entry> bookings,List<LocalDate> blocked){}
    private record Profile(Link link,Data data){}
    private static String table(String service){
        if(service==null||!DashboardService.TABLES.containsKey(service))throw new ResponseStatusException(BAD_REQUEST);
        return DashboardService.TABLES.get(service)+"_profiles";
    }
    private List<Profile> profiles(String service,UUID profileId){
        String sql="SELECT p.id,p.profile_data,l.id AS link,l.user_id FROM "+table(service)
            +" p LEFT JOIN provider_links l ON l.profile_id=p.id AND l.service=?"
            +(profileId==null?" ORDER BY p.id":" WHERE p.id=?");
        return db.query(sql,(r,i)->{
            Data data=json.readValue(r.getString("profile_data"),Data.class);
            var f=data.fields();
            String name=f.getOrDefault("Business name",f.getOrDefault("Venue name",f.getOrDefault("Anchor name","")));
            if(!f.getOrDefault("Stage name","").isBlank())name=f.get("Stage name");
            return new Profile(new Link(r.getObject("link",UUID.class),service,r.getObject("id",UUID.class),
                name,r.getObject("user_id",UUID.class)),data);
        },profileId==null?new Object[]{service}:new Object[]{service,profileId});
    }
    public List<Link> directory(String service){
        return profiles(service,null).stream().map(Profile::link).sorted(Comparator.comparing(Link::name)).toList();
    }
    @Transactional
    public void assign(Assignment a){
        if(a.profileId()==null||a.userId()==null)throw new ResponseStatusException(BAD_REQUEST);
        var user=users.findById(a.userId()).orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        if(user.getRole()!=UserRole.SERVICE_PROVIDER)throw new ResponseStatusException(BAD_REQUEST);
        if(db.queryForList("SELECT id FROM "+table(a.service())+" WHERE id=? FOR UPDATE",UUID.class,a.profileId()).isEmpty())
            throw new ResponseStatusException(NOT_FOUND);
        if(a.remove()){
            if(db.update("UPDATE provider_links SET user_id=NULL WHERE profile_id=? AND service=? AND user_id=?",
                a.profileId(),a.service(),a.userId())!=1)throw new ResponseStatusException(CONFLICT);
        }else{
            var current=profiles(a.service(),a.profileId()).get(0).link();
            if(current.userId()!=null)throw new ResponseStatusException(CONFLICT);
            if(current.id()==null)db.update("INSERT INTO provider_links(id,service,profile_id,user_id) VALUES(?,?,?,?)",
                UUID.randomUUID(),a.service(),a.profileId(),a.userId());
            else db.update("UPDATE provider_links SET user_id=? WHERE id=?",a.userId(),current.id());
        }
    }
    private List<Profile> owned(UUID user,UUID link){
        var refs=db.query("SELECT id,service,profile_id FROM provider_links WHERE user_id=? ORDER BY service,id",
            (r,i)->new Link(r.getObject(1,UUID.class),r.getString(2),r.getObject(3,UUID.class),"",user),user);
        List<Profile> list=new ArrayList<>();
        for(var ref:refs)if(link==null||link.equals(ref.id()))
            for(var p:profiles(ref.service(),ref.profileId()))if(user.equals(p.link().userId()))list.add(p);
        return list;
    }
    public List<Link> mine(UUID user){return owned(user,null).stream().map(Profile::link).toList();}

    private static boolean privateKey(String key){
        String k=key.toLowerCase(Locale.ROOT);
        return k.matches(".*(internal|private|document|registration|licen[cs]e|insurance|inspection|identity|certificate|permissions|gst number|fssai|/doc/|admin|approval status|permission status).*");
    }
    @Transactional(readOnly=true)
    public CalendarData portal(UUID user,UUID id){
        Profile profile=owned(user,id).stream().findFirst().orElseThrow(()->new ResponseStatusException(NOT_FOUND));
        var data=profile.data();
        data.fields().keySet().removeIf(ProviderService::privateKey);
        data.albums().keySet().removeIf(ProviderService::privateKey);
        var entries=db.query("SELECT event_day,event_name,client,status FROM dashboard_bookings WHERE link_id=? ORDER BY event_day,id",
            (r,i)->new Entry(r.getObject(1,LocalDate.class),r.getString(2),r.getString(3),r.getString(4)),id);
        var blocks=db.query("SELECT blocked_day FROM provider_blocks WHERE link_id=? ORDER BY blocked_day",
            (r,i)->r.getObject(1,LocalDate.class),id);
        return new CalendarData(profile.link(),data,entries,blocks);
    }
    @Transactional
    public void block(UUID user,UUID id,LocalDate day,boolean blocked){
        if(day.isBefore(LocalDate.now(ZoneId.of("Asia/Kolkata"))))throw new ResponseStatusException(BAD_REQUEST);
        if(db.queryForList("SELECT id FROM provider_links WHERE id=? AND user_id=? FOR UPDATE",UUID.class,id,user).isEmpty()
                ||owned(user,id).isEmpty())throw new ResponseStatusException(NOT_FOUND);
        db.update("DELETE FROM provider_blocks WHERE link_id=? AND blocked_day=?",id,day);
        if(blocked)db.update("INSERT INTO provider_blocks(link_id,blocked_day) VALUES(?,?)",id,day);
    }
    void checkBooking(String service,UUID link,LocalDate day){
        if(link==null)return;
        var ids=db.queryForList("SELECT profile_id FROM provider_links WHERE id=? AND service=? AND user_id IS NOT NULL FOR UPDATE",
            UUID.class,link,service);
        if(ids.isEmpty()||profiles(service,ids.get(0)).isEmpty())throw new ResponseStatusException(BAD_REQUEST);
        if(!db.queryForList("SELECT link_id FROM provider_blocks WHERE link_id=? AND blocked_day=?",UUID.class,link,day).isEmpty())
            throw new ResponseStatusException(UNPROCESSABLE_CONTENT,"Provider unavailable");
    }
}
