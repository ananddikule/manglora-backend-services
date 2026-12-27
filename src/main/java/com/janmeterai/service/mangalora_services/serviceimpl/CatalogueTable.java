package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Source;
import java.util.*;
import java.util.regex.Pattern;

/** Share identical terms across providers, retaining each value and its vendor position. */
final class CatalogueTable {
    private static final Pattern NUMBER=Pattern.compile("[0-9]+(?:\\.[0-9]+)?");
    private record Template(String service,String title,List<String> parts) {}
    private record Values(int vendor,List<String> numbers) {}
    record Row(List<Integer> vendors,String text) {}

    private static String ids(List<Integer> refs){
        return "V"+String.join(",",refs.stream().map(Object::toString).toList());
    }

    static List<Row> rows(List<Source> sources){
        var result=new ArrayList<Row>();
        var tables=new LinkedHashMap<Template,List<Values>>();
        for(int vendor=0;vendor<sources.size();vendor++){
            var source=sources.get(vendor);
            String heading=source.key().service()+(source.blocked()?" blocked":"")
                    +" rating "+source.rating()+"/"+source.reviews()
                    +(source.metres()==null?"":" "+source.metres()+"m");
            List<String> entries=source.rows();
            // Short profiles and all vendor metadata fit directly in an individual row.
            boolean single=entries.size()<=1;
            if(single)heading+=" "+(entries.isEmpty()?"no published rates":entries.get(0));
            result.add(new Row(List.of(vendor),"V"+vendor+" "+heading));
            if(single)continue;
            for(String row:entries){
                int split=row.indexOf(": ");
                String title=split<0?"":row.substring(0,split+2);
                String facts=row.substring(title.length());
                var numbers=NUMBER.matcher(facts).results().map(match->match.group()).toList();
                var key=new Template(source.key().service(),title,List.of(NUMBER.split(facts,-1)));
                tables.computeIfAbsent(key,k->new ArrayList<>()).add(new Values(vendor,numbers));
            }
        }
        tables.forEach((key,rows)->{
            for(int i=0;i<rows.size();i+=12){
                var batch=rows.subList(i,Math.min(i+12,rows.size()));
                List<Integer> vendors=batch.stream().map(Values::vendor).toList();
                var text=new StringBuilder(ids(vendors)).append(' ').append(key.title()).append(key.parts().get(0));
                for(int column=0;column<key.parts().size()-1;column++){
                    int index=column;
                    List<String> values=batch.stream().map(v->v.numbers().get(index)).toList();
                    if(values.stream().allMatch(values.get(0)::equals))text.append(values.get(0));
                    else text.append('[').append(String.join(",",values)).append(']');
                    text.append(key.parts().get(column+1));
                }
                result.add(new Row(vendors,text.toString()));
            }
        });
        return result;
    }
}
