package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import java.util.*;
import java.util.stream.Collectors;

/** Public, selected-item facts captured from the same masked profile used for pricing.
 * Only explicit fields and resolved catalogue names belong in a customer quote. */
final class PlanDetails {
    final Request request;
    final Data data;
    final Line line;
    private final Map<String,String> rows=new LinkedHashMap<>();

    private PlanDetails(Request request,Data data,Line line){
        this.request=request;
        this.data=data;
        this.line=line;
    }

    static Map<String,String> describe(Request request,Data data,Line line){
        PlanDetails d=new PlanDetails(request,data,line);
        switch(line.service()){
            case "HALL","CATERERS","TRANSPORTATION","ACCOMMODATION" -> VenuePlanDetails.describe(d);
            case "PHOTOGRAPHER","MEHENDI","MAKEUP_ARTIST","BRIDAL_SERVICES","DECORATORS","DJ","TENT" ->
                    ArtistPlanDetails.describe(d);
            case "CAKES","DESSERTS","EVENT_ANCHORS","FURNITURE","FLORISTS","PRINTING_SERVICES","FIRECRACKER_SERVICES" ->
                    ProductPlanDetails.describe(d);
        }
        return Collections.unmodifiableMap(d.rows);
    }

    String text(String key){return data.fields().getOrDefault(key,"").strip();}
    List<String> album(String key){return data.albums().getOrDefault(key,List.of());}
    boolean flag(String key){return Boolean.parseBoolean(text(key));}

    void add(String label,String value){
        if(label==null || label.isBlank() || value==null || value.isBlank())return;
        rows.merge(ContactMask.text(label.strip()),ContactMask.text(value.strip()),
                (a,b)->a.equals(b)?a:a+" · "+b);
    }
    void list(String label,Collection<String> values){
        add(label,values.stream().filter(Objects::nonNull).map(String::strip).filter(v->!v.isEmpty())
                .distinct().collect(Collectors.joining(" · ")));
    }
    void field(String label,String key){add(label,text(key));}
    void fields(String id,String... keys){
        for(String key:keys)field(key,id+"/"+key);
    }
    void check(String label,String key){if(flag(key))add(label,"Yes");}
}
