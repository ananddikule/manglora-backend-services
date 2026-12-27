package com.janmeterai.service.mangalora_services.serviceimpl;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Follow only references on the priced offer. Provider-wide amenities are not package inclusions. */
final class VenuePlanDetails {
    private static final List<String> RESOURCES=List.of("Spaces","Dining areas","Kitchens","Parking areas",
            "Rooms","Furniture","Stages","Technical facilities");
    private static final DateTimeFormatter CLOCK=DateTimeFormatter.ofPattern("h:mm a",Locale.ENGLISH);

    static void describe(PlanDetails d){
        String id=d.line.itemId();
        switch(d.line.service()){
            case "HALL" -> venue(d,id);
            case "CATERERS" -> menu(d,id);
            case "TRANSPORTATION" -> transport(d,id);
            case "ACCOMMODATION" -> room(d,id);
        }
    }

    private static String join(String... parts){
        StringJoiner result=new StringJoiner(", ");
        for(String part:parts)if(!part.isBlank())result.add(part);
        return result.toString();
    }

    private static String units(String number,String unit){
        return number.isEmpty()?"":number+" "+unit;
    }

    private static String money(String amount){
        return amount.isEmpty() || amount.matches("0+([.]0+)?")?"":"₹"+amount;
    }

    private static String space(PlanDetails d,String id){
        return join(d.text(id+"/Setting"),d.flag(id+"/AC")?"AC":"",
                units(d.text(id+"/Seats"),"seats"),units(d.text(id+"/Floating"),"floating"));
    }

    private static void venue(PlanDetails d,String id){
        if(d.line.group().equals("Spaces")){
            d.add("Space",join(d.text(id+"/Type"),space(d,id)));
            d.check("Stage available",id+"/Stage");
            d.field("Description",id+"/Description");
            fees(d);
            return;
        }
        String p=id+"/";
        String days=d.text(p+"Days");
        d.add("Venue",join(d.text(p+"Type"),units(days,"1".equals(days)?"day":"days"),
                units(d.text(p+"Maximum guests"),"guests maximum")));
        List<String> extras=new ArrayList<>();
        Set<String> included=new HashSet<>();
        for(String group:RESOURCES){
            List<String> items=new ArrayList<>();
            for(String child:d.album(p+group)){
                String name=d.text(child+"/Name");
                if(name.isEmpty())continue;
                String key=p+child+"/";
                String qty=d.text(key+"Quantity");
                if(!qty.isEmpty() && !qty.equals("1"))name=qty+" × "+name;
                if(d.flag(key+"Extra charge")){
                    extras.add(join(name,money(d.text(key+"Additional fee (₹)"))));
                    continue;
                }
                included.add(child);
                String detail=switch(group){
                    case "Spaces" -> join(space(d,child),d.text(key+"Usage"),
                            d.text(key+"Timing").isEmpty()?d.text(key+"Time"):d.text(key+"Timing"),
                            units(d.text(key+"AC hours"),"AC hours"));
                    case "Dining areas" -> units(d.text(child+"/Seats per batch"),"seats per batch");
                    case "Parking areas" -> join(units(d.text(key+"Reserved cars"),"cars"),
                            units(d.text(key+"Reserved bikes"),"bikes"));
                    case "Rooms" -> units(d.text(child+"/Guests per room"),"guests per room");
                    case "Technical facilities" -> units(d.text(key+"Hours"),"hours");
                    default -> "";
                };
                items.add(detail.isEmpty()?name:name+" ("+detail+")");
            }
            d.list(group,items);
        }
        List<String> schedule=new ArrayList<>();
        for(String slot:d.album(p+"Functions")){
            String key=p+slot+"/";
            List<String> areas=d.album(key+"Areas").stream().filter(included::contains).map(a->d.text(a+"/Name")).toList();
            schedule.add(join(d.text(key+"Name"),d.text(key+"Timing"),String.join(" + ",areas)));
        }
        d.list("Schedule",schedule);
        String backup=d.text(p+"Backup");
        if(!backup.isEmpty() && !d.text(backup+"/Name").isEmpty()){
            String name=join(d.text(backup+"/Name"),units(d.text(backup+"/Seats"),"seats"));
            if(d.flag(p+"Backup included"))d.add("Rain backup",name);
            else extras.add(join("Rain backup at "+name,money(d.text(p+"Backup fee (₹)"))));
        }
        d.field("Inclusions",p+"Inclusions");
        fees(d);
        d.field("Exclusions",p+"Exclusions");
        d.list("Billed separately",extras);
        d.add("Separate deposit",money(d.text(p+"Deposit (₹)")));
        d.field("Description",p+"Description");
    }

    // These are already in the venue total. Refundable and optional charges are separate.
    private static void fees(PlanDetails d){
        List<String> fees=new ArrayList<>();
        for(String service:d.request.services()){
            String vendor=PlanRates.VENDORS.get(service);
            if(vendor==null)continue;
            String cost=money(d.text(vendor+"/Entry fee (₹)"));
            if(!cost.isEmpty())fees.add(vendor+" entry "+cost);
        }
        for(String fee:d.album("Charges")){
            if(!d.flag(fee+"/Mandatory") || d.flag(fee+"/Refundable") || d.flag(fee+"/Included"))continue;
            fees.add(join(d.text(fee+"/Name"),money(d.text(fee+"/Price"))));
        }
        d.list("Included fees",fees);
    }

    private static void menu(PlanDetails d,String id){
        String p=id+"/";
        boolean custom="Customisable".equalsIgnoreCase(d.text(p+"Mode"));
        d.add("Menu",join(d.text(p+"Mode"),units(d.text(p+"Serving"),"serving")));
        d.list("Diet",d.album(p+"Diet").stream().map(diet->"Both".equalsIgnoreCase(diet)
                ?"Vegetarian and non-vegetarian":diet).toList());
        d.list("Cuisine",d.album(p+"Cuisine"));
        List<String> dishes=new ArrayList<>(),counters=new ArrayList<>(),limits=new ArrayList<>();
        Set<String> categories=new LinkedHashSet<>();
        for(String dish:d.album(p+"Items")){
            String name=d.text(dish+"/Name");
            if(name.isEmpty())continue;
            boolean counter=d.album("Live counters").contains(dish);
            if(counter){
                List<String> items=new ArrayList<>(d.album(dish+"/Counter dishes"));
                for(String child:d.album(dish+"/Items")){
                    String entry=d.text(child+"/Name");
                    if(!entry.isEmpty())items.add(entry);
                }
                if(!items.isEmpty())name+=" ("+String.join(", ",items)+")";
            }
            if(custom){
                categories.add(counter?"Live counters":d.text(dish+"/Category"));
                if(d.flag(p+dish+"/Required"))name+=" (required)";
                String upgrade=money(d.text(p+dish+"/Upgrade"));
                if(!upgrade.isEmpty())name+=" (+"+upgrade+"/plate)";
            }
            (counter?counters:dishes).add(name);
        }
        for(String category:categories){
            String key=p+"rules/"+category.replace("%","%25").replace("/","%2F")+"/";
            String min=d.text(key+"Min"),max=d.text(key+"Max"),extra=money(d.text(key+"Extra"));
            String rule=join(min.isEmpty()?"":"min "+min,max.isEmpty()?"":"max "+max,
                    extra.isEmpty()?"":extra+" per extra choice per plate");
            if(!category.isEmpty() && !rule.isEmpty())limits.add(category+" ("+rule+")");
        }
        d.list(custom?"Menu choices":"Dishes",dishes);
        d.list(custom?"Counter choices":"Live counters",counters);
        d.list("Choice limits",limits);
        d.list("Included",d.album(p+"Included"));
        d.field("Description",p+"Description");
    }

    private static void transport(PlanDetails d,String id){
        String p=id+"/";
        if(d.line.group().equals("Vehicles")){
            String unit=d.line.variantId()+"/";
            d.add("Vehicle",join(d.text(p+"Category"),units(d.text(p+"Seats"),"seats"),
                    d.flag(p+"AC")?"AC":"",d.text(unit+"Year"),d.text(unit+"Colour")));
            d.field("Luggage",p+"Luggage");
            String rate=d.text(unit+"Rate").isEmpty()?d.text(p+"Rate"):d.text(unit+"Rate");
            d.add("Rate per km",money(rate));
            d.add("Minimum distance",units(d.text(p+"Minimum km"),"km"));
            d.add("Minimum fare",money(d.text(p+"Minimum fare (₹)")));
            if(!d.album(p+"Included").contains("Driver"))
                d.add("Driver fee in total",money(d.text(p+"Driver per day (₹)")));
            d.list("Amenities",d.album(p+"Amenities"));
        }else{
            List<String> fleet=new ArrayList<>();
            for(String model:d.album(p+"Vehicle models")){
                String name=d.text(model+"/Name"),key=p+model+"/";
                if(name.isEmpty())continue;
                String extra=money(d.text(key+"Extra"));
                String allowance=join(units(d.text(model+"/Seats"),"seats"),
                        units(d.text(key+"Km"),"km each"),extra.isEmpty()?"":extra+"/extra km");
                fleet.add(d.text(key+"Qty")+" × "+name+(allowance.isEmpty()?"":" ("+allowance+")"));
            }
            d.list("Vehicles",fleet);
            d.add("Duration",join(d.text(p+"Duration"),units(d.text(p+"Hours"),"hours included")));
            d.list("Services",d.album(p+"Services"));
            d.list("Wedding extras",d.album(p+"Wedding extras"));
        }
        d.list("Included",d.album(p+"Included"));
        d.field("Description",p+"Description");
    }

    private static void room(PlanDetails d,String id){
        d.field("Guests per room",id+"/Guests");
        d.field("Bed type",id+"/Bed");
        d.add("Room size",units(d.text(id+"/Size"),"sq ft"));
        for(String key:List.of("AC","Breakfast")){
            String value=d.text(id+"/"+key);
            if(!value.isEmpty())d.add(key.equals("AC")?"Air conditioning":"Breakfast included",
                    Boolean.parseBoolean(value)?"Yes":"No");
        }
        for(String time:List.of("Check-in","Checkout")){
            String raw=d.text(time);
            if(!raw.matches("[0-9]{1,4}"))continue;
            int minute=Integer.parseInt(raw);
            if(minute<1440)d.add(time,LocalTime.of(minute/60,minute%60).format(CLOCK));
        }
    }
}
