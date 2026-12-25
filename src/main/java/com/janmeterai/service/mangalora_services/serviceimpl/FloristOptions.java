package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.FloristProfile.Data;
import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.springframework.http.HttpStatus.BAD_REQUEST;

@Service
public class FloristOptions implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    static final List<String> GROUPS=List.of("Fresh flowers", "Leaves & greenery", "Artificial flowers", "Special flowers", "Varmala", "Bridal jewellery", "Hair accessories", "Maharashtrian wedding", "Bouquets & gifts", "Puja flowers", "Event accessories");
    private static final Set<String> FIXED = Set.of("Unit","Mode","Status","Material");
    public record Option(String group,String label) {}

    public FloristOptions(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public Map<String,List<String>> list(){
        Map<String,List<String>> result=new LinkedHashMap<>();
        db.query("SELECT option_group,label FROM florist_options ORDER BY option_group,sort_order,option_key",
                rs->{result.computeIfAbsent(rs.getString(1),k->new ArrayList<>()).add(rs.getString(2));});
        return result;
    }

    private static String clean(String label){
        return label==null?"":label.strip().replaceAll("(?U)\\s+"," ").strip();
    }
    private static String key(String label){return clean(label).toLowerCase(Locale.ROOT);}

    @Transactional
    public Option add(Option option){
        String group=option.group(), label=clean(option.label());
        if(("Colours".equals(group)&&!label.matches("#[0-9a-fA-F]{6}")) || group==null || FIXED.contains(group) || label.isEmpty() || label.length()>120 || key(label).length()>256
                || label.chars().anyMatch(Character::isISOControl)
                || !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM florist_options WHERE option_group=?)",Boolean.class,group)))
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO florist_options(option_group,option_key,label) VALUES(?,?,?) ON CONFLICT DO NOTHING",group,key(label),label);
        return new Option(group,db.queryForObject("SELECT label FROM florist_options WHERE option_group=? AND option_key=?",String.class,group,key(label)));
    }

    // Preserve the editor's nested identifiers. Only reusable labels belong in the catalog.
    public Alignment align(Data data){return new Alignment(data,false);}

    class Alignment {
        final Map<String,Map<String,String>> labels=new HashMap<>();
        final Set<Option> links=new LinkedHashSet<>();
        final Map<String,List<String>> albums=new LinkedHashMap<>();
        final Map<String,String> fields;
        final boolean legacy;

        Alignment(Data data,boolean legacy){
            this.legacy=legacy;
            fields=new LinkedHashMap<>(data.fields());
            data.albums().forEach((k,v)->albums.put(k,new ArrayList<>(v)));
            list().forEach((g,values)->values.forEach(v->labels.computeIfAbsent(g,t->new HashMap<>()).put(key(v),v)));
        }
        String match(String group,String raw,boolean selected){
            if(clean(raw).isEmpty())return raw;
            var groupLabels=labels.get(group);
            String label=groupLabels.get(key(raw));
            if(label==null){
                if(FIXED.contains(group))return raw;
                if(legacy && (clean(raw).length()>120 || key(raw).length()>256 || clean(raw).chars().anyMatch(Character::isISOControl)))return raw;
                label=add(new Option(group,raw)).label();
                groupLabels.put(key(label),label);
            }
            if(selected)links.add(new Option(group,label));
            return label;
        }
        void many(String path,String group,boolean selected){
            if(albums.containsKey(path))albums.put(path,albums.get(path).stream().filter(s->!clean(s).isEmpty())
                    .map(s->match(group,s,selected)).distinct().toList());
        }
        void field(String path,String group){
            fields.computeIfPresent(path,(k,v)->match(group,v,true));
        }
        List<String> ids(String group){return albums.getOrDefault(group,List.of());}
        Data apply(Data data){
            for(String group:List.of("Business type","Events","Facilities"))many(group,group,true);
            many("Custom events","Events",false);
            many("Palette","Colours",false);
            Map<String,String> categories=new HashMap<>();
            for(int i=0;i<GROUPS.size();i++){
                String group=GROUPS.get(i);
                many("custom/"+i,group,false);
                for(String name:labels.get(group).keySet())categories.putIfAbsent(name,group);
            }
            List<String> types=new ArrayList<>();
            for(String raw:ids("Types")){
                String group=categories.get(key(raw));
                if(group==null)throw new ResponseStatusException(BAD_REQUEST);
                String label=match(group,raw,true);
                if(!types.contains(label))types.add(label);
            }
            albums.put("Types",types);
            for(String kind:List.of("Loose flowers","Floral products")){
                for(String id:ids(kind)){
                    String path=id+"/Type";
                    String group=categories.get(key(fields.get(path)));
                    if(group==null || (GROUPS.indexOf(group)<4)!=kind.equals("Loose flowers"))
                        throw new ResponseStatusException(BAD_REQUEST);
                    field(path,group);
                    if(!types.contains(fields.get(path)))throw new ResponseStatusException(BAD_REQUEST);
                    if(albums.containsKey(id+"/Flowers")){
                        List<String> used=new ArrayList<>();
                        for(String raw:ids(id+"/Flowers")){
                            String g=categories.get(key(raw));
                            if(g==null||GROUPS.indexOf(g)>=4)throw new ResponseStatusException(BAD_REQUEST);
                            String value=match(g,raw,true);
                            if(!types.contains(value))throw new ResponseStatusException(BAD_REQUEST);
                            if(!used.contains(value))used.add(value);
                        }
                        albums.put(id+"/Flowers",used);
                    }
                    listing(id);
                    for(String variant:ids(id+"/Variants"))listing(variant);
                }
            }
            for(String id:ids("Packages"))field(id+"/Event","Events");
            return new Data(fields,albums,List.copyOf(types),data.images());
        }
        void listing(String id){
            for(String group:List.of("Mode","Status","Material","Unit"))field(id+"/"+group,group);
            many(id+"/Colours","Colours",true);
        }
        void link(UUID id){
            db.update("DELETE FROM florist_option_links WHERE florist_id=?",id);
            db.batchUpdate("INSERT INTO florist_option_links(florist_id,option_group,option_key) VALUES(?,?,?)",
                    links,100,(ps,o)->{ps.setObject(1,id);ps.setString(2,o.group());ps.setString(3,key(o.label()));});
        }
    }

    @Override @Transactional
    public void run(ApplicationArguments args){
        // Only previously unlinked profiles need backfilling after migration or a later demo import.
        var ids=db.queryForList("SELECT id FROM florist_profiles h WHERE NOT EXISTS (SELECT 1 FROM florist_option_links l WHERE l.florist_id=h.id)",UUID.class);
        for(UUID id:ids){
            var rows=db.queryForList("SELECT profile_data FROM florist_profiles WHERE id=? FOR UPDATE",String.class,id);
            if(rows.isEmpty())continue;
            Data old=json.readValue(rows.get(0),Data.class);
            var alignment=new Alignment(old,true);
            Data aligned=alignment.apply(old);
            if(!old.equals(aligned))db.update("UPDATE florist_profiles SET profile_data=?,version=version+1 WHERE id=?",json.writeValueAsString(aligned),id);
            alignment.link(id);
        }
    }
}
