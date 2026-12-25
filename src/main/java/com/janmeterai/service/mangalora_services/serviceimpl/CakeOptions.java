package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.CakeProfile.Data;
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
public class CakeOptions implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    static final List<String> CATEGORIES=List.of("Occasions", "Designer cakes", "Special cakes", "Premium wedding cakes", "Small cakes");
    static final List<String> FLAVOURS=List.of("Classic flavours", "Premium flavours", "Indian flavours", "Fruit flavours");
    public record Option(String group,String label) {}

    public CakeOptions(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public Map<String,List<String>> list(){
        Map<String,List<String>> result=new LinkedHashMap<>();
        db.query("SELECT option_group,label FROM cake_options ORDER BY option_group,sort_order,option_key",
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
                || !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM cake_options WHERE option_group=?)",Boolean.class,group)))
            throw new ResponseStatusException(BAD_REQUEST);
        List<String> family=CATEGORIES.contains(group)?CATEGORIES:FLAVOURS.contains(group)?FLAVOURS:List.of();
        if(!family.isEmpty()&&db.queryForList("SELECT option_group FROM cake_options WHERE option_key=?",String.class,key(label))
                .stream().anyMatch(g->family.contains(g)&&!g.equals(group)))throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO cake_options(option_group,option_key,label) VALUES(?,?,?) ON CONFLICT DO NOTHING",group,key(label),label);
        return new Option(group,db.queryForObject("SELECT label FROM cake_options WHERE option_group=? AND option_key=?",String.class,group,key(label)));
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
        void grouped(String path,List<String> groups,String feePrefix){
            List<String> selected=new ArrayList<>();
            for(String raw:ids(path)){
                String group=groups.stream().filter(g->labels.get(g).containsKey(key(raw))).findFirst()
                        .orElseThrow(()->new ResponseStatusException(BAD_REQUEST));
                String value=match(group,raw,true);
                if(!selected.contains(value))selected.add(value);
                if(feePrefix!=null&&!value.equals(raw)&&fields.containsKey(feePrefix+raw))
                    fields.put(feePrefix+value,fields.remove(feePrefix+raw));
            }
            if(albums.containsKey(path))albums.put(path,selected);
        }
        Data apply(Data data){
            field("Business type","Business type");
            for(int i=0;i<CATEGORIES.size();i++)many("custom/Categories/"+i,CATEGORIES.get(i),false);
            for(int i=0;i<FLAVOURS.size();i++)many("custom/Flavours/"+i,FLAVOURS.get(i),false);
            grouped("Categories",CATEGORIES,null);
            grouped("Flavours",FLAVOURS,null);
            for(String group:List.of("Food preference","Allergens"))many(group,group,true);
            for(String group:List.of("Services","Delivery"))
                for(String label:labels.get(group).values())if(Boolean.parseBoolean(fields.get(label)))links.add(new Option(group,label));
            Set<String> categories=new LinkedHashSet<>(ids("Categories"));
            for(String id:ids("Cake designs")){
                grouped(id+"/Categories",CATEGORIES,null);
                grouped(id+"/Flavours",FLAVOURS,id+"/fee/");
                for(String group:List.of("Food preference","Allergens","Shapes","Cream"))many(id+"/"+group,group,true);
                if(!Boolean.parseBoolean(fields.get(id+"/Hidden")))categories.addAll(ids(id+"/Categories"));
            }
            for(String id:ids("Add-ons"))field(id+"/Name","Add-ons");
            for(String id:ids("Packages")){
                grouped(id+"/Flavours",FLAVOURS,null);
                grouped(id+"/Services",List.of("Services","Delivery"),null);
            }
            return new Data(fields,albums,List.copyOf(categories),data.images());
        }
        void link(UUID id){
            db.update("DELETE FROM cake_option_links WHERE cake_id=?",id);
            db.batchUpdate("INSERT INTO cake_option_links(cake_id,option_group,option_key) VALUES(?,?,?)",
                    links,100,(ps,o)->{ps.setObject(1,id);ps.setString(2,o.group());ps.setString(3,key(o.label()));});
        }
    }

    @Override @Transactional
    public void run(ApplicationArguments args){
        // Only previously unlinked profiles need backfilling after migration or a later demo import.
        var ids=db.queryForList("SELECT id FROM cake_profiles h WHERE NOT EXISTS (SELECT 1 FROM cake_option_links l WHERE l.cake_id=h.id)",UUID.class);
        for(UUID id:ids){
            var rows=db.queryForList("SELECT profile_data FROM cake_profiles WHERE id=? FOR UPDATE",String.class,id);
            if(rows.isEmpty())continue;
            Data old=json.readValue(rows.get(0),Data.class);
            var alignment=new Alignment(old,true);
            Data aligned=alignment.apply(old);
            if(!old.equals(aligned))db.update("UPDATE cake_profiles SET profile_data=?,version=version+1 WHERE id=?",json.writeValueAsString(aligned),id);
            alignment.link(id);
        }
    }
}
