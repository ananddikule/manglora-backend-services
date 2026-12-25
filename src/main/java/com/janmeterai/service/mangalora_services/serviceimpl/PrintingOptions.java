package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.PrintingProfile.Data;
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
public class PrintingOptions implements ApplicationRunner {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    public record Option(String group,String label) {}

    public PrintingOptions(JdbcTemplate db,ObjectMapper json){this.db=db;this.json=json;}

    public Map<String,List<String>> list(){
        Map<String,List<String>> result=new LinkedHashMap<>();
        db.query("SELECT option_group,label FROM printing_options ORDER BY option_group,sort_order,option_key",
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
        if("Services".equals(group) && (label.contains("/") || Set.of("business logo","cover image","portfolio").contains(key(label))))throw new ResponseStatusException(BAD_REQUEST);
        if(group==null || !Set.of("Services","Unit").contains(group) || label.isEmpty() || label.length()>120 || key(label).length()>256
                || label.chars().anyMatch(Character::isISOControl)
                || !Boolean.TRUE.equals(db.queryForObject("SELECT EXISTS(SELECT 1 FROM printing_options WHERE option_group=?)",Boolean.class,group)))
            throw new ResponseStatusException(BAD_REQUEST);
        db.update("INSERT INTO printing_options(option_group,option_key,label) VALUES(?,?,?) ON CONFLICT DO NOTHING",group,key(label),label);
        return new Option(group,db.queryForObject("SELECT label FROM printing_options WHERE option_group=? AND option_key=?",String.class,group,key(label)));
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
        void field(String path,String group){
            fields.computeIfPresent(path,(k,v)->match(group,v,true));
        }
        List<String> ids(String group){return albums.getOrDefault(group,List.of());}
        Data apply(Data data){
            field("Weekly holiday","Weekly holiday");
            for(String label:labels.get("Facilities").values())
                if(Boolean.parseBoolean(fields.get(label)))match("Facilities",label,true);
            Set<String> services=new LinkedHashSet<>();
            for(String raw:data.services()){
                String name=match("Services",raw,true);
                if(!services.add(name))throw new ResponseStatusException(BAD_REQUEST);
                String prefix="service/"+name+"/";
                if(!raw.equals(name)){
                    String old="service/"+raw+"/";
                    for(String k:new ArrayList<>(fields.keySet()))
                        if(k.startsWith(old))fields.put(prefix+k.substring(old.length()),fields.remove(k));
                    if(albums.containsKey(raw))albums.put(name,albums.remove(raw));
                }
                field(prefix+"unit","Unit");
            }
            return new Data(fields,albums,List.copyOf(services),data.images());
        }
        void link(UUID id){
            db.update("DELETE FROM printing_option_links WHERE printing_id=?",id);
            db.batchUpdate("INSERT INTO printing_option_links(printing_id,option_group,option_key) VALUES(?,?,?)",
                    links,100,(ps,o)->{ps.setObject(1,id);ps.setString(2,o.group());ps.setString(3,key(o.label()));});
        }
    }

    @Override @Transactional
    public void run(ApplicationArguments args){
        // Only previously unlinked profiles need backfilling after migration or a later demo import.
        var ids=db.queryForList("SELECT id FROM printing_profiles h WHERE NOT EXISTS (SELECT 1 FROM printing_option_links l WHERE l.printing_id=h.id)",UUID.class);
        for(UUID id:ids){
            var rows=db.queryForList("SELECT profile_data FROM printing_profiles WHERE id=? FOR UPDATE",String.class,id);
            if(rows.isEmpty())continue;
            Data old=json.readValue(rows.get(0),Data.class);
            var alignment=new Alignment(old,true);
            Data aligned=alignment.apply(old);
            if(!old.equals(aligned))db.update("UPDATE printing_profiles SET profile_data=?,version=version+1 WHERE id=?",json.writeValueAsString(aligned),id);
            alignment.link(id);
        }
    }
}
