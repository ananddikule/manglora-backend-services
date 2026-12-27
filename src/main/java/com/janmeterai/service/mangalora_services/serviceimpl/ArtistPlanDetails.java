package com.janmeterai.service.mangalora_services.serviceimpl;

import java.math.BigDecimal;
import java.util.*;

/** Describe the quoted item and its linked components, never the provider's whole inventory. */
final class ArtistPlanDetails {
    private ArtistPlanDetails() {}

    static void describe(PlanDetails d){
        String id=d.line.itemId();
        d.field("Description",id+"/Description");
        switch(d.line.service()){
            case "PHOTOGRAPHER" -> photography(d,id);
            case "MEHENDI" -> {
                tags(d,id,"Customer","Style","Sides");
                d.fields(id,"Hand coverage","Feet coverage","Material","Complexity","Duration","Artists");
                d.field("Hands per person",id+"/Hands");
            }
            case "MAKEUP_ARTIST" -> {
                tags(d,id,"For","Technique","Regional look","Makeup brand");
                included(d,id,"Hairstyle","Draping","Jewellery setting","Touch-up");
                d.fields(id,"Preparation","Wear time");
            }
            case "BRIDAL_SERVICES" -> d.field("Duration",id+"/Duration");
            case "DECORATORS" -> decoration(d,id);
            case "DJ" -> {
                d.list("Artists & equipment",items(d,id));
                included(d,id,"Transport included","Setup included","Operator included","Custom playlist");
                d.field("Guest capacity",id+"/Guests");
                d.field("Base hours",id+"/Hours");
                BigDecimal hours=PlanRates.amount(d.text(id+"/Hours"));
                BigDecimal extra=BigDecimal.valueOf(PlanRates.count(d.request,"dj.hours",0)).subtract(hours);
                if(hours.signum()>0 && extra.signum()>0 && PlanRates.amount(d.text(id+"/Overtime")).signum()>0)
                    d.add("Overtime in price",extra.stripTrailingZeros().toPlainString()+" h × ₹"+d.text(id+"/Overtime"));
            }
            case "TENT" -> {
                d.list("Tents & rental items",items(d,id));
                included(d,id,"Transport included","Installation included","Dismantling included");
                d.field("Rental days",id+"/Days");
                d.fields(id,"Min guests","Max guests");
            }
        }
    }

    private static void tags(PlanDetails d,String id,String... keys){
        for(String key:keys)d.list(key,d.album(id+"/"+key));
    }

    private static void included(PlanDetails d,String id,String... flags){
        d.list("Included",Arrays.stream(flags).filter(flag->d.flag(id+"/"+flag))
                .map(flag->flag.replace(" included","")).toList());
    }

    private static List<String> items(PlanDetails d,String parent){
        var result=new ArrayList<String>();
        for(String item:d.album(parent+"/Items")){
            String key=parent+"/"+item+"/";
            String qty=d.text(key+"Qty"),name=d.text(item+"/Name");
            if(d.flag(key+"Optional") || name.isBlank() || qty.isBlank() || qty.equals("0"))continue;
            // A tent's dimensions do not change the number of tents. Rental flooring is sold by area.
            boolean area=d.line.service().equals("TENT") && d.album("Rental items").contains(item)
                    && d.text(item+"/Unit").equals("Per sq. ft.");
            String entry=area?name+" ("+qty+" sq. ft.)":qty+" × "+name;
            String hours=d.text(key+"Hours");
            if(!hours.isBlank() && d.text(item+"/Unit").equals("Per hour"))entry+=" ("+hours+" h)";
            if(d.line.service().equals("DECORATORS")){
                String mode=d.text(key+"Mode");
                if(mode.isEmpty())mode=d.text(item+"/Mode");
                if(mode.equals("Sale") || mode.equals("Rental"))entry+=" ("+mode+")";
            }
            result.add(entry);
        }
        return result;
    }

    private static void decoration(PlanDetails d,String id){
        d.list("Decor",items(d,id));
        if(d.line.group().equals("Packages")){
            included(d,id,"Setup included","Dismantling included","Transportation included","Labour included");
            String extra=d.text(id+"/Extra");
            if(PlanRates.amount(extra).signum()>0)
                d.add("Additional charge in price","₹"+extra);
            for(String design:d.album(id+"/Items")){
                if(!d.album("Designs").contains(design) || d.flag(id+"/"+design+"/Optional"))continue;
                String name=d.text(design+"/Name");
                if(!name.isBlank())d.list("Per "+name,items(d,design));
            }
        }else{
            d.list("Theme",d.album(id+"/Theme").stream().map(theme->d.text(theme+"/Name")).toList());
            tags(d,id,"Decoration category","Material","Colour");
            d.fields(id,"Width (ft)","Length (ft)","Height (ft)","Setup hours","Dismantling hours");
        }
    }

    private static void photography(PlanDetails d,String id){
        if(d.line.group().equals("Packages")){
            for(String group:List.of("Shoot services","Products","Equipment")){
                if(group.equals("Equipment") && !d.flag("Show kit"))continue;
                var entries=new ArrayList<String>();
                for(String item:d.album(id+"/"+group)){
                    String name=d.text(item+"/Name"),qty=d.text(id+"/"+item+"/Quantity");
                    if(!name.isBlank())entries.add(qty.isEmpty()?name:qty+" × "+name);
                }
                d.list(group,entries);
            }
            for(String event:d.album(id+"/Events")){
                List<String> crew=new ArrayList<>();
                for(String role:List.of("Photographers","Videographers","Drone operators","Hours")){
                    String n=d.text(id+"/"+event+"/"+role);
                    if(n.isEmpty() || n.equals("0"))continue;
                    String unit=n.equals("1")?role.substring(0,role.length()-1):role;
                    crew.add(n+" "+unit.toLowerCase(Locale.ROOT));
                }
                d.list(event+" coverage",crew);
            }
            d.fields(id,"Inclusions","Exclusions");
        }else d.fields(id,"Duration (hours)","Photographers","Videographers");
        included(d,id,"Raw photos","Online gallery");
        for(String key:List.of("Edited photos","Full video (min)","Cinematic film (min)","Highlights (min)",
                "Teaser (sec)","Reels","Video resolution","Cloud storage (months)","Editing revisions","Delivery days")){
            if(!d.text(id+"/"+key).equals("0"))d.field(key,id+"/"+key);
        }
        if(d.flag(id+"/Online gallery"))d.field("Gallery validity (days)",id+"/Gallery validity (days)");
    }
}
