package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DecoratorProfile.Data;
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
public class DecoratorOptions implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private static final Set<String> FIXED = Set.of("Custom requests","Mode","Line mode","Unit","Venue","Flowers");
    public record Option(String group,String label) {}

    public DecoratorOptions(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public Map<String,List<String>> list(){
        Map<String,List<String>> result=new LinkedHashMap<>();
        db.query("SELECT option_group,label FROM decorator_options ORDER BY option_group,sort_order,option_key",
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
        if(group==null || FIXED.contains(group) || label.isEmpty() || label.length()>120 || key(label).length()>256
                || label.chars().anyMatch(Character::isISOControl))throw new ResponseStatusException(BAD_REQUEST);
        if(group.startsWith("Service/") && group.endsWith("/Item") && group.length()>13){
            String category=add(new Option("Decoration category",group.substring(8,group.length()-5))).label();
            group="Service/"+category+"/Item";
        }else if(!Set.of("Event type","Colour","Material","Decoration category","Theme").contains(group))
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO decorator_options(option_group,option_key,label) VALUES(?,?,?) ON CONFLICT DO NOTHING",group,key(label),label);
        return new Option(group,db.queryForObject("SELECT label FROM decorator_options WHERE option_group=? AND option_key=?",String.class,group,key(label)));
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
            var groupLabels=labels.computeIfAbsent(group,k->new HashMap<>());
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
            for(String group:List.of("Event type","Decoration category","Custom requests"))many(group,group,true);
            for(String group:List.of("Decoration category","Colour","Material","Event type"))many("Custom "+group,group,false);
            for(String path:new ArrayList<>(albums.keySet())){
                boolean custom=path.startsWith("Custom ");
                String group=custom?path.substring(7):path;
                if(!group.startsWith("Service/")||!group.endsWith("/Item")||group.length()<=13||ids(path).isEmpty())continue;
                String category=match("Decoration category",group.substring(8,group.length()-5),!custom);
                String canonical="Service/"+category+"/Item";
                String target=(custom?"Custom ":"")+canonical;
                if(!path.equals(target)){var merged=new ArrayList<>(ids(target));merged.addAll(albums.remove(path));albums.put(target,merged);}
                many(target,canonical,!custom);
            }
            for(String id:ids("Themes"))field(id+"/Name","Theme");
            for(String kind:List.of("Designs","Inventory","Packages","Event packages")){
                for(String id:ids(kind)){
                    for(String group:List.of("Event type","Colour","Material"))many(id+"/"+group,group,true);
                    String categoryPath=id+"/Decoration category";
                    if(albums.containsKey(categoryPath)){
                        List<String> matched=new ArrayList<>();
                        for(String value:ids(categoryPath)){
                            String group="Decoration category";
                            for(String path:albums.keySet()){
                                if(path.startsWith("Service/")&&path.endsWith("/Item")&&ids(path).stream().anyMatch(value::equalsIgnoreCase)){
                                    group=path;
                                    break;
                                }
                            }
                            matched.add(match(group,value,true));
                        }
                        albums.put(categoryPath,matched.stream().distinct().toList());
                    }
                    for(String key:List.of("Mode","Unit","Venue","Flowers"))field(id+"/"+key,key);
                    lineModes(id);
                    for(String row:ids(id+"/Functions")){
                        field(row+"/Name","Event type");
                        lineModes(row);
                    }
                }
            }
            return new Data(fields,albums,ids("Event type"),data.images());
        }
        void lineModes(String parent){
            for(String item:ids(parent+"/Items"))field(parent+"/"+item+"/Mode","Line mode");
        }
        void link(UUID id){
            db.update("DELETE FROM decorator_option_links WHERE decorator_id=?",id);
            db.batchUpdate("INSERT INTO decorator_option_links(decorator_id,option_group,option_key) VALUES(?,?,?)",
                    links,100,(ps,o)->{ps.setObject(1,id);ps.setString(2,o.group());ps.setString(3,key(o.label()));});
        }
    }

    @Override @Transactional
    public void run(ApplicationArguments args){
        // Only previously unlinked profiles need backfilling after migration or a later demo import.
        var ids=db.queryForList("SELECT id FROM decorator_profiles h WHERE NOT EXISTS (SELECT 1 FROM decorator_option_links l WHERE l.decorator_id=h.id)",UUID.class);
        for(UUID id:ids){
            var rows=db.queryForList("SELECT profile_data FROM decorator_profiles WHERE id=? FOR UPDATE",String.class,id);
            if(rows.isEmpty())continue;
            Data old=json.readValue(rows.get(0),Data.class);
            var alignment=new Alignment(old,true);
            Data aligned=alignment.apply(old);
            if(!old.equals(aligned))db.update("UPDATE decorator_profiles SET profile_data=?,version=version+1 WHERE id=?",json.writeValueAsString(aligned),id);
            alignment.link(id);
        }
    }
}
