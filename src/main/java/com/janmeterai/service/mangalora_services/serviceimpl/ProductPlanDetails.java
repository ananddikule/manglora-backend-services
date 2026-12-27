package com.janmeterai.service.mangalora_services.serviceimpl;

import java.util.*;

/** Read only the selected offer and its linked public catalogue records. */
final class ProductPlanDetails {
    private ProductPlanDetails() {}

    static void describe(PlanDetails d){
        String id=d.line.itemId();
        String selected=d.line.variantId().isEmpty()?id:d.line.variantId();
        switch(d.line.service()){
            case "CAKES" -> cake(d,id);
            case "DESSERTS" -> desserts(d,id);
            case "FLORISTS" -> flowers(d,id,selected);
            case "FURNITURE" -> {
                d.fields(id,"Brand","Furniture type");
                for(String key:List.of("Material","Colour","Dimensions","Finish","Weight","Warranty")){
                    String value=d.text(selected+"/"+key);
                    d.add(key,value.isEmpty()?d.text(id+"/"+key):value);
                }
                d.field("Production time",id+"/Production");
                d.field("Description",id+"/Description");
            }
            case "PRINTING_SERVICES" -> {
                String prefix="service/"+id+"/";
                d.field("Preparation time",prefix+"time");
                d.field("Minimum order",prefix+"minimum");
            }
            case "EVENT_ANCHORS" -> anchor(d,id);
            case "FIRECRACKER_SERVICES" -> {
                d.field("Description",id+"/Description");
                d.check("Professional team available",id+"/Team");
            }
        }
    }

    private static void cake(PlanDetails d,String id){
        if(d.line.group().equals("Packages")){
            for(String group:List.of("Cake designs","Add-ons"))
                d.list(group,d.album(id+"/"+group).stream().map(ref->d.text(ref+"/Name")).toList());
            d.list("Flavours",d.album(id+"/Flavours"));
            d.list("Services",d.album(id+"/Services"));
            d.fields(id,"Servings");
        }else{
            d.field("Servings",d.line.variantId()+"/Servings");
            d.fields(id,"Tiers");
            var flavours=new ArrayList<String>();
            for(String flavour:d.album(id+"/Flavours")){
                String fee=d.text(id+"/fee/"+flavour);
                flavours.add(fee.isEmpty() || fee.equals("0")?flavour:flavour+" (+₹"+fee+"/kg)");
            }
            d.list("Flavour options",flavours);
            for(String key:List.of("Shapes","Cream","Food preference","Allergens"))
                d.list(key,d.album(id+"/"+key));
        }
        d.field("Preparation time",id+"/Time");
        d.field("Description",id+"/Description");
    }

    private static void desserts(PlanDetails d,String id){
        // The package can reference dishes outside the standalone menu, including
        // renamed custom dishes and variants whose IDs are not display names.
        Map<String,String> names=new HashMap<>();
        d.data.fields().forEach((key,ref)->{
            if(key.startsWith("item/"))names.put(ref,key.substring("item/".length()));
        });
        d.data.albums().forEach((key,refs)->{
            if(!key.startsWith("variants/"))return;
            String base=key.substring("variants/".length());
            String name=dishName(names,base);
            if(name.isBlank())return;
            for(String ref:refs){
                String variant=d.text(ref+"/Name");
                names.put(ref,variant.isEmpty()?name:name+" ("+variant+")");
            }
        });
        var dishes=new ArrayList<String>();
        var counters=new ArrayList<String>();
        for(String ref:d.album(id+"/Includes")){
            if(ref.startsWith("live-") || d.album("Counters").contains(ref)){
                String name=d.text(ref+"/Name");
                if(name.isEmpty() && ref.startsWith("live-"))name=ref.substring("live-".length());
                if(!name.isBlank())counters.add(name);
            }else{
                String name=dishName(names,ref);
                if(!name.isBlank())dishes.add(name);
            }
        }
        d.list("Desserts",dishes);
        d.list("Live counters",counters);
        d.field("Description",id+"/Description");
        d.field("Minimum guests",id+"/Minimum");
    }

    private static String dishName(Map<String,String> names,String ref){
        return names.getOrDefault(ref,ref.startsWith("dish/")?ref.substring("dish/".length()):"");
    }

    private static void flowers(PlanDetails d,String id,String selected){
        if(d.line.group().equals("Packages")){
            Map<String,String> parents=new HashMap<>();
            for(String group:List.of("Loose flowers","Floral products"))
                for(String product:d.album(group))
                    for(String v:d.album(product+"/Variants"))parents.put(v,product);
            var items=new ArrayList<String>();
            for(String ref:d.album(id+"/Items")){
                String name=d.text(ref+"/Name");
                if(name.isBlank())continue;
                if(parents.containsKey(ref)){
                    String parent=d.text(parents.get(ref)+"/Name");
                    if(!parent.isBlank())name=parent+" ("+name+")";
                }
                String qty=d.text(id+"/"+ref+"/Qty");
                String amount=(qty+" "+d.text(ref+"/Unit")).strip();
                items.add(qty.isEmpty()?name:amount+" "+name);
            }
            d.list("Flowers and arrangements",items);
            d.check("Delivery included",id+"/Delivery included");
        }else{
            d.list("Flowers",d.album(id+"/Flowers"));
            d.list("Colours",d.album(selected+"/Colours"));
            d.fields(selected,"Material","Length","Weight","Quantity included","Advance notice");
        }
        d.fields(selected,"Preparation time","Description");
    }

    private static void anchor(PlanDetails d,String event){
        String prefix="event/"+event+"/";
        d.field("Hosting",prefix+"Description");
        if(!d.line.unit().equals("event"))return;
        String hours=d.text(prefix+"Hours").replaceFirst("[.]0+$","");
        if(!hours.matches("[0-9]{1,12}"))return;
        d.add("Base duration",hours+" h");
        int requested=PlanRates.count(d.request,"event_anchors.hours",0);
        long overtime=requested-Long.parseLong(hours);
        if(overtime>0)d.add("Extra time in quote",overtime+" h × ₹"+d.text(prefix+"Extra")+"/h");
    }
}
