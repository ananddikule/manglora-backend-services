package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.DessertProfile.Data;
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
public class DessertOptions implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    static final List<String> CATEGORIES=List.of("Indian Desserts", "Traditional Sweets", "Ice Cream & Frozen Desserts", "Western Desserts", "Fruit & Special Desserts");
    public record Option(String group,String label) {}

    public DessertOptions(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public Map<String,List<String>> list(){
        Map<String,List<String>> result=new LinkedHashMap<>();
        db.query("SELECT option_group,label FROM dessert_options ORDER BY option_group,sort_order,option_key",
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
        if(group==null || label.isEmpty() || label.length()>120 || key(label).length()>256
                || label.chars().anyMatch(Character::isISOControl)
                || !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM dessert_options WHERE option_group=?)",Boolean.class,group)))
            throw new ResponseStatusException(BAD_REQUEST);
        List<String> family=CATEGORIES.contains(group)?CATEGORIES:List.of();
        if(!family.isEmpty()&&db.queryForList("SELECT option_group FROM dessert_options WHERE option_key=?",String.class,key(label))
                .stream().anyMatch(g->family.contains(g)&&!g.equals(group)))throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO dessert_options(option_group,option_key,label) VALUES(?,?,?) ON CONFLICT DO NOTHING",group,key(label),label);
        return new Option(group,db.queryForObject("SELECT label FROM dessert_options WHERE option_group=? AND option_key=?",String.class,group,key(label)));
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
        void pricing(String id){
            field(id+"/Unit","Unit");
            for(String group:List.of("Diet","Allergens"))many(id+"/"+group,group,true);
        }
        Data apply(Data data){
            for(String group:List.of("Diet","Allergens"))many(group,group,true);
            for(String label:labels.get("Facilities").values())
                if(Boolean.parseBoolean(fields.get(label)))links.add(new Option("Facilities",label));
            Map<String,String> categories=new HashMap<>();
            for(String group:CATEGORIES){
                many("custom/"+group,group,false);
                for(String name:labels.get(group).keySet())categories.put(name,group);
            }
            Set<String> selected=new LinkedHashSet<>();
            for(String raw:data.services()){
                String group=categories.get(key(raw));
                if(group==null)throw new ResponseStatusException(BAD_REQUEST);
                String name=match(group,raw,true);
                if(!name.equals(raw)){
                    String id=fields.getOrDefault("item/"+raw,"dish/"+raw);
                    fields.remove("item/"+raw);
                    fields.put("item/"+name,id);
                }
                selected.add(name);
            }
            Set<String> valid=new HashSet<>();
            for(String group:CATEGORIES)for(String name:labels.get(group).values()){
                String id=fields.getOrDefault("item/"+name,"dish/"+name);
                if(id.isBlank()||!valid.add(id))throw new ResponseStatusException(BAD_REQUEST);
                pricing(id);
                for(String variant:ids("variants/"+id)){
                    if(variant.isBlank()||!valid.add(variant))throw new ResponseStatusException(BAD_REQUEST);
                    pricing(variant);
                }
            }
            for(String counter:ids("Counters")){
                if(!valid.add(counter))throw new ResponseStatusException(BAD_REQUEST);
                pricing(counter);
                String name=fields.get(counter+"/Name").replaceFirst("(?i)^Live +","");
                if(!name.isBlank()&&!name.equals("Custom counter"))match("Counters",name,true);
            }
            for(String label:labels.get("Counters").values())valid.add("live-"+label);
            for(String pack:ids("Packages")){
                pricing(pack);
                var items=ids(pack+"/Includes");
                if(valid.contains(pack)||!valid.containsAll(items)||new HashSet<>(items).size()!=items.size())
                    throw new ResponseStatusException(BAD_REQUEST);
                for(String item:items){
                    if(item.startsWith("live-"))match("Counters",item.substring(5),true);
                    if(item.startsWith("dish/")){
                        String name=item.substring(5),group=categories.get(key(name));
                        if(group!=null)match(group,name,true);
                    }
                }
            }
            return new Data(fields,albums,List.copyOf(selected),data.images());
        }
        void link(UUID id){
            db.update("DELETE FROM dessert_option_links WHERE dessert_id=?",id);
            db.batchUpdate("INSERT INTO dessert_option_links(dessert_id,option_group,option_key) VALUES(?,?,?)",
                    links,100,(ps,o)->{ps.setObject(1,id);ps.setString(2,o.group());ps.setString(3,key(o.label()));});
        }
    }

    @Override @Transactional
    public void run(ApplicationArguments args){
        // Only previously unlinked profiles need backfilling after migration or a later demo import.
        var ids=db.queryForList("SELECT id FROM dessert_profiles h WHERE NOT EXISTS (SELECT 1 FROM dessert_option_links l WHERE l.dessert_id=h.id)",UUID.class);
        for(UUID id:ids){
            var rows=db.queryForList("SELECT profile_data FROM dessert_profiles WHERE id=? FOR UPDATE",String.class,id);
            if(rows.isEmpty())continue;
            Data old=json.readValue(rows.get(0),Data.class);
            var alignment=new Alignment(old,true);
            Data aligned=alignment.apply(old);
            if(!old.equals(aligned))db.update("UPDATE dessert_profiles SET profile_data=?,version=version+1 WHERE id=?",json.writeValueAsString(aligned),id);
            alignment.link(id);
        }
    }
}
