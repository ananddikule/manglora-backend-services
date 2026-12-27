package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Profile;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.*;
import java.util.regex.Pattern;
import static java.math.BigDecimal.*;

/** Convert structured public profile fields into selectable, priced event lines.
 * A service's package price and a product's unit price have different meanings.
 * Read prices from numeric fields only. An absent price is not a free service. */
final class PlanRates {
    static final String EXTRA_FLOWERS="FLORISTS · Extra flowers";
    private static final String FLORAL_PRODUCTS="Floral products";
    private static final Pattern ACCESSORY=Pattern.compile(
            "(?iu)\\b(jewell?ery|earrings?|necklace|bangles?|hair|gajra|wristbands?|ornaments?|accessories|jewels?)\\b");
    private static final Pattern AMOUNT=Pattern.compile("[0-9]{1,12}(?:[.][0-9]{1,3})?");
    private static final Pattern EVENT_SEPARATORS=Pattern.compile("[^\\p{L}\\p{M}\\p{N}]+");
    private static final Set<String> GENERAL_EVENTS=Set.of("other","otherevents","allevents","anyevent",
            "allfunctions","anyfunction","alloccasions","anyoccasion");
    private static final String OTHER_EVENTS="Other Events";
    private static final Pattern WEIGHT=Pattern.compile("([0-9]+(?:[.][0-9]+)?) *(kg|g)",Pattern.CASE_INSENSITIVE);
    // Untagged menus and offers can still have an unambiguous occasion in their title.
    private static final Pattern OCCASION_IN_TITLE=Pattern.compile(
            "(?iu)\\b((?:wedding|marriage) anniversary|(?:wedding|marriage) reception|wedding|marriage|"
            +"birthday|anniversary|engagement|reception|haldi|sangeet|baby shower|naming ceremony|"
            +"corporate event|bridal|bride|groom|baraat|varmala|mundavalya)\\b");
    static final Map<String,String> VENDORS=Map.of(
            "CATERERS","Caterers","DECORATORS","Decorators","PHOTOGRAPHER","Photographers","DJ","DJ & Sound",
            "FLORISTS","Florists","MAKEUP_ARTIST","Makeup artists","ACCOMMODATION","Accommodation",
            "TRANSPORTATION","Transportation","TENT","Tent providers","FURNITURE","Furniture");

    private final Request request;
    private final Profile profile;
    private final Data data;
    private final String service;
    private final String provider;
    private final String occasion;
    private final String customName;
    private final Integer distanceMetres;
    private Map<String,List<Line>> groups;

    PlanRates(Request request,Profile profile,Integer distanceMetres){
        this.request=request;
        this.profile=profile;
        this.distanceMetres=distanceMetres;
        data=profile.data();
        service=profile.service();
        provider=ExploreService.listingName(service,data.fields());
        String id=request.questionnaireId();
        // Standalone service searches have no occasion constraint. An unlisted function
        // still excludes packages explicitly reserved for another occasion.
        occasion=id.equals("custom") ? "custom" : PlannerScope.primaryAnchorEvent(id).isEmpty() ? "" : id;
        customName=occasion.equals("custom")?eventKey(request.occasionName()):"";
    }

    static String answer(Request request,String key,String fallback){
        List<String> values=request.answers().get(key);
        return values==null || values.isEmpty()?fallback:values.get(0).strip();
    }
    private String answer(String key,String fallback){return answer(request,key,fallback);}
    static List<String> meals(Request request){
        var selected=request.answers().get("caterers.meals");
        return selected==null || selected.isEmpty()?List.of("Lunch"):selected;
    }
    static List<String> anchorEvents(Request request){
        var selected=request.answers().get("event_anchors.event");
        if(selected==null || selected.isEmpty()){
            String primary=PlannerScope.primaryAnchorEvent(request.questionnaireId());
            return primary.isEmpty()?List.of():List.of(primary);
        }
        return selected.stream().map(String::strip)
                .map(event->event.equalsIgnoreCase("Birthday")?"Birthday Party":event).distinct().toList();
    }
    static String anchorKey(String event){return "EVENT_ANCHORS · "+event;}
    private static List<String> printProducts(Request request){
        var selected=request.answers().get("printing_services.product");
        return selected==null || selected.isEmpty()?List.of("Invitation Cards"):selected;
    }
    static String printQuantityKey(List<String> products,String product){
        return products.size()>1?"printing_services.quantity."+product:"printing_services.quantity";
    }
    private static String printKey(String product){return "PRINTING_SERVICES · "+product;}
    static void printGroups(Request request,Map<String,List<Line>> groups){
        for(String product:printProducts(request))groups.put(printKey(product),new ArrayList<>());
    }
    static boolean extraFlowers(Request request){
        return answer(request,"florists.extras","").equals("Add extra flower sets");
    }

    /** With extras, pair a package with one priced set. At a set-only destination quote both
     * sets together so one stock check and the supplier's quantity rate cover the whole order. */
    static void finishFlowers(Map<String,List<Line>> groups){
        if(!groups.containsKey(EXTRA_FLOWERS))return;
        var base=groups.get("FLORISTS");
        if(base.stream().anyMatch(item->item.group().equals("Packages")))
            base.removeIf(item->!item.group().equals("Packages"));
        else groups.remove(EXTRA_FLOWERS);
    }
    static int count(Request request,String key,int fallback){
        String raw=answer(request,key,"");
        if(raw.isEmpty())return fallback;
        if(!AMOUNT.matcher(raw).matches())return 0;
        try{return new BigDecimal(raw).setScale(0,RoundingMode.CEILING).intValueExact();}
        catch(ArithmeticException tooLarge){return 0;}
    }

    private List<String> album(String key){return data.albums().getOrDefault(key,List.of());}
    private String text(String key){return data.fields().getOrDefault(key,"").strip();}
    private boolean flag(String key){return Boolean.parseBoolean(text(key));}
    private BigDecimal number(String key){return amount(text(key));}
    static BigDecimal amount(String raw){
        return AMOUNT.matcher(raw).matches()?new BigDecimal(raw):ZERO;
    }
    private int count(String key){
        try{return number(key).intValueExact();}
        catch(ArithmeticException invalid){return 0;}
    }
    private boolean fits(String prefix,int people,String min,String max){
        return people>0 && people>=count(prefix+min)
                && (text(prefix+max).isEmpty() || people<=count(prefix+max));
    }
    private boolean dated(String id){
        String date=request.date().toString();
        return text(id+"/From").compareTo(date)<=0
                && (text(id+"/Until").isEmpty() || text(id+"/Until").compareTo(date)>=0);
    }
    private boolean eligible(String id){
        return !flag(id+"/Quote") && !flag(id+"/Request") && !flag(id+"/Free")
                && !text(id+"/Mode").equalsIgnoreCase("Price on request") && dated(id) && matchesFunction(id);
    }

    private void add(String group,String id,String variant,String label,long quantity,String unit,BigDecimal total){
        String slot=service.equals("CATERERS")?service+" · "+text(id+"/Meal"):service;
        addTo(slot,group,id,variant,label,quantity,unit,total);
    }

    private void addTo(String slot,String group,String id,String variant,String label,long quantity,String unit,BigDecimal total){
        if(total.signum()<=0 || quantity<=0 || label.isBlank()
                || !CartCatalog.accepts(service,data,group,id,variant,request.date()))return;
        Line line=new Line(service,profile.id(),provider,group,id,variant,label,
                valueOf(quantity),unit,total.setScale(2,RoundingMode.CEILING),distanceMetres);
        line=line.withDetails(PlanDetails.describe(request,data,line));
        if(service.equals("EVENT_ANCHORS"))addAnchor(line);
        else groups.get(slot).add(line);
    }

    private void addAnchor(Line line){
        var other=groups.get(anchorKey(OTHER_EVENTS));
        if(!occasion.equals("custom") || other==null){
            groups.get(anchorKey(line.itemId())).add(line);
            return;
        }
        // One required function, regardless of which provider supplied the rate. Only a
        // valid, priced exact match can displace the fallback, in either iteration order.
        boolean fallback=OTHER_EVENTS.equals(line.itemId());
        if(!other.isEmpty() && fallback!=OTHER_EVENTS.equals(other.get(0).itemId())){
            if(fallback)return;
            other.clear();
        }
        other.add(line);
    }
    private void fixed(String group,String id,BigDecimal total){
        add(group,id,"",text(id+"/Name"),1,"package",total);
    }

    void collect(Map<String,List<Line>> output,Set<String> blockedAreas){
        if(provider==null)return;
        groups=output;
        switch(service){
            case "HALL" -> venues(blockedAreas);
            case "CATERERS" -> catering();
            case "TRANSPORTATION" -> transport();
            case "ACCOMMODATION" -> rooms();
            case "CAKES" -> cakes();
            case "EVENT_ANCHORS" -> {
                boolean other=occasion.equals("custom") && groups.containsKey(anchorKey(OTHER_EVENTS));
                for(String event:data.services()){
                    if(other ? OTHER_EVENTS.equals(event) || customEvent(event) : groups.containsKey(anchorKey(event)))
                        anchor(event);
                }
            }
            case "PRINTING_SERVICES" -> {
                var products=printProducts(request);
                for(String product:products)printing(product,printQuantityKey(products,product));
            }
            case "MEHENDI" -> {
                if(count(request,"mehendi.guests",1)>1 || album("Designs").isEmpty())
                    perPerson("Group services","mehendi.guests",1);
                else
                    for(String id:album("Designs"))if(eligible(id))
                        add("Designs",id,"",text(id+"/Name"),1,"design",number(id+"/Price"));
            }
            case "MAKEUP_ARTIST" -> perPerson("Makeup looks","makeup_artist.guests",1);
            case "BRIDAL_SERVICES" -> perPerson("Styling services","bridal_services.guests",1);
            case "DESSERTS" -> perPerson("Packages","desserts.guests",request.guests());
            case "FLORISTS" -> florists();
            case "FURNITURE" -> products("Catalogue","furniture.quantity");
            case "FIRECRACKER_SERVICES" -> packages("Services");
            case "PHOTOGRAPHER" -> {
                packages("Packages");
                for(String id:album("Shoot services")){
                    if(!text(id+"/Category").equalsIgnoreCase("Photography")
                            || !text(id+"/Unit").equalsIgnoreCase("Full day") || !eligible(id))continue;
                    add("Shoot services",id,"",text(id+"/Name"),1,"day",
                            number(id+"/Price").subtract(number(id+"/Discount")));
                }
            }
            case "DECORATORS" -> {
                packages("Packages");
                packages("Designs");
            }
            case "TENT", "DJ" -> packages("Packages");
            default -> { /* No price adapter yet. Never invent a rate. */ }
        }
    }

    private void venues(Set<String> blockedAreas){
        int limit=count("Property guest limit");
        if(limit>0 && request.guests()>limit)return;
        var diets=request.answers().getOrDefault("caterers.food",List.of());
        if(request.services().contains("CATERERS") && diets.contains("Non-vegetarian")
                && text("Non-vegetarian food").equalsIgnoreCase("false"))return;
        BigDecimal extra=ZERO;
        for(String category:request.services()){
            String vendor=VENDORS.get(category);
            if(vendor==null)continue;
            String policy=text(vendor+"/Policy");
            if(policy.equalsIgnoreCase("In-house only") || policy.equalsIgnoreCase("Not available"))return;
            extra=extra.add(number(vendor+"/Entry fee (₹)"));
        }
        for(String fee:album("Charges")){
            if(!flag(fee+"/Mandatory") || flag(fee+"/Refundable") || flag(fee+"/Included"))continue;
            if(!List.of("Per day","Per event","").contains(text(fee+"/Unit"))
                    || number(fee+"/Price").signum()==0)return;
            extra=extra.add(number(fee+"/Price"));
        }
        var settings=request.answers().getOrDefault("hall.setting",List.of());
        if(settings.size()>1 && !(settings.size()==2 && settings.contains("Indoor") && settings.contains("Outdoor")))return;
        String setting=settings.size()>1?"Indoor + outdoor":answer("hall.setting","No preference");
        for(String group:List.of("Spaces","Packages")){
            boolean pack=group.equals("Packages");
            for(String id:album(group)){
                if(!eligible(id) || !fits(id+"/",request.guests(),"Minimum guests","Maximum guests"))continue;
                if(blockedAreas.contains(id) || pack && (blockedAreas.contains(text(id+"/Backup"))
                        || !Collections.disjoint(album(id+"/Spaces"),blockedAreas)
                        || !Collections.disjoint(album(id+"/Dining areas"),blockedAreas)
                        || !Collections.disjoint(album(id+"/Kitchens"),blockedAreas)))continue;
                if(pack && count(id+"/Days")>1)continue;
                if(!pack && count(id+"/Seats")<request.guests())continue;
                if(pack && count(id+"/Maximum guests")==0 && album(id+"/Spaces").stream()
                        .noneMatch(space->count(space+"/Seats")>=request.guests()))continue;
                if(!matchesSetting(id,pack,setting))continue;
                BigDecimal amount=pack && text(id+"/Price").isEmpty()?automaticRent(id):number(id+"/Price");
                if(pack)amount=amount.subtract(number(id+"/Discount"));
                if(amount.signum()<=0)continue;
                String label=text(id+"/Name");
                if(extra.signum()>0)label+=" (includes ₹"+extra.toPlainString()+" in fees)";
                add(group,id,"",label,1,pack?"package":"space",amount.add(extra));
            }
        }
    }

    private boolean matchesSetting(String id,boolean pack,String setting){
        if(setting.equalsIgnoreCase("No preference"))return true;
        String type=text(id+(pack?"/Type":"/Setting")).replaceAll("(?i) only$","");
        if(!setting.equalsIgnoreCase("Indoor + outdoor"))return setting.equalsIgnoreCase(type);
        if(!pack)return false;
        // Legacy packages may specify only a combined type. Otherwise verify both
        // settings are part of the price, including for custom and whole-venue packages.
        var spaces=album(id+"/Spaces");
        if(spaces.isEmpty())return setting.equalsIgnoreCase(type);
        boolean indoor=false,outdoor=false;
        for(String space:spaces){
            if(flag(id+"/"+space+"/Extra charge"))continue;
            String location=text(space+"/Setting");
            if(location.equalsIgnoreCase("Indoor"))indoor=true;
            if(location.equalsIgnoreCase("Outdoor"))outdoor=true;
        }
        return indoor && outdoor;
    }

    // HallData.net uses the resource sum when no fixed package price is set.
    private BigDecimal automaticRent(String pack){
        BigDecimal total=ZERO;
        for(String group:List.of("Spaces","Dining areas","Kitchens","Parking areas","Rooms","Furniture","Stages","Technical facilities")){
            for(String item:album(pack+"/"+group)){
                String prefix=pack+"/"+item+"/";
                if(flag(prefix+"Extra charge") || flag(item+"/Included") || flag(item+"/Free"))continue;
                if(number(item+"/Price").signum()<=0)return ZERO;
                long units=(long)Math.max(1,count(prefix+"Days"))*Math.max(1,count(prefix+"Quantity"));
                total=total.add(number(item+"/Price").multiply(valueOf(units)));
            }
        }
        return total;
    }

    private void catering(){
        int guests=request.guests();
        if(!fits("",guests,"Minimum guests","Maximum guests"))return;
        var diets=request.answers().getOrDefault("caterers.food",List.of());
        for(String id:album("Plate packages")){
            String meal=text(id+"/Meal");
            if(!meals(request).contains(meal) || !eligible(id)
                    || !fits(id+"/",guests,"Minimum guests","Maximum guests"))continue;
            if(!matchesDiets(id,diets))continue;
            add("Plate packages",id,"",meal+" · "+text(id+"/Name"),guests,"plates",
                    number(id+"/Price").multiply(valueOf(guests)));
        }
    }
    // Match one plate package per meal, never one full guest count per diet. The
    // caterer's general capabilities cannot guarantee a particular mixed menu.
    private boolean matchesDiets(String id,List<String> diets){
        if(diets.isEmpty() || diets.equals(List.of("No preference")))return true;
        var tags=album(id+"/Diet");
        if(tags.isEmpty() && diets.size()==1)tags=album("Diet");
        for(String diet:diets){
            if(diet.equals("Vegetarian") && diets.contains("Non-vegetarian")
                    && tags.stream().anyMatch("Both"::equalsIgnoreCase))continue;
            if(tags.stream().noneMatch(value->matchesDiet(diet,value)))return false;
        }
        return true;
    }

    private static boolean matchesDiet(String requested,String tag){
        return switch(requested){
            case "Vegetarian" -> Set.of("vegetarian","pure vegetarian","veg").contains(tag.toLowerCase(Locale.ROOT));
            case "Non-vegetarian" -> Set.of("non vegetarian","non-vegetarian","non-veg","non veg","both").contains(tag.toLowerCase(Locale.ROOT));
            case "Jain" -> Set.of("jain","jain food").contains(tag.toLowerCase(Locale.ROOT));
            default -> requested.equalsIgnoreCase(tag);
        };
    }

    private void perPerson(String group,String key,int fallback){
        int guests=count(request,key,fallback);
        for(String id:album(group)){
            if(!eligible(id) || !fits(id+"/",guests,"Minimum","Maximum"))continue;
            String unit=text(id+"/Unit").toLowerCase(Locale.ROOT);
            if(List.of("per person","per guest","per plate","per look","per piece").contains(unit))
                add(group,id,"",text(id+"/Name"),guests,unit.substring(4),number(id+"/Price").multiply(valueOf(guests)));
            else if(unit.equals("per event") && count(id+"/Capacity")>=guests)
                fixed(group,id,number(id+"/Price"));
        }
    }

    private void rooms(){
        int guests=count(request,"accommodation.guests",request.guests());
        int nights=count(request,"accommodation.nights",1);
        for(String id:album("Rooms")){
            int capacity=count(id+"/Guests");
            if(!eligible(id) || capacity<1 || guests<1 || nights<1)continue;
            long rooms=1L+(guests-1)/capacity;
            if(rooms>count(id+"/Count"))continue;
            long quantity=rooms*nights;
            add("Rooms",id,"",text(id+"/Name")+" · "+rooms+" rooms × "+nights+" nights",
                    quantity,"room nights",number(id+"/Price").multiply(valueOf(quantity)));
        }
    }

    private void printing(String product,String quantityKey){
        String prefix="service/"+product+"/";
        // A design or a welcome board is shared. When unsure use the shop's minimum
        // even for invitations, since a guest count is not a count of households.
        int copies=count(request,quantityKey,1);
        if(copies<1)return;
        int quantity=Math.max(copies,count(prefix+"minimum"));
        String unit=text(prefix+"unit").toLowerCase(Locale.ROOT);
        if(!List.of("per piece","per card","per copy","per sheet","per design").contains(unit))return;
        addTo(printKey(product),"Printing services",product,"",product,quantity,unit.substring(4),
                number(prefix+"price").multiply(valueOf(quantity)));
    }

    private void anchor(String event){
        String prefix="event/"+event+"/";
        int included=count(prefix+"Hours");
        int hours=count(request,"event_anchors.hours",Math.max(1,included));
        BigDecimal rate=number(prefix+"Price");
        if(hours<1 || rate.signum()==0)return;
        if(text(prefix+"Unit").equalsIgnoreCase("Per hour")){
            add("Event rates",event,"",event,hours,"hours",rate.multiply(valueOf(hours)));
        }else{
            int overtime=Math.max(0,hours-included);
            if(overtime>0 && (included==0 || number(prefix+"Extra").signum()==0))return;
            add("Event rates",event,"",event+" · "+hours+" h",1,"event",
                    rate.add(number(prefix+"Extra").multiply(valueOf(overtime))));
        }
    }

    private void transport(){
        boolean knownDistance=request.answers().containsKey("transportation.km");
        int km=count(request,"transportation.km",0);
        int passengers=count(request,"transportation.passengers",0);
        if(passengers<1 || (knownDistance && km<1))return;
        // A minimum fare cannot price a journey of unknown length. Only show fixed packages then.
        if(knownDistance)for(String model:album("Vehicle models")){
            if(count(model+"/Seats")<passengers || !matchesFunction(model))continue;
            int billed=Math.max(km,count(model+"/Minimum km"));
            for(String vehicle:album(model+"/Vehicles")){
                if(!eligible(vehicle))continue;
                BigDecimal rate=number((text(vehicle+"/Rate").isEmpty()?model:vehicle)+"/Rate");
                if(rate.signum()<=0)continue;
                BigDecimal cost=rate.multiply(valueOf(billed)).max(number(model+"/Minimum fare (₹)"));
                if(!album(model+"/Included").contains("Driver"))cost=cost.add(number(model+"/Driver per day (₹)"));
                add("Vehicles",model,vehicle,text(model+"/Name")+" · "+text(vehicle+"/Name"),billed,"km",cost);
            }
        }
        fleet: for(String id:album("Packages")){
            if(!eligible(id))continue;
            long seats=0;
            BigDecimal price=number(id+(text(id+"/Discount").isEmpty()?"/Price":"/Discount"));
            StringJoiner allowances=new StringJoiner(", ");
            for(String model:album(id+"/Vehicle models")){
                String prefix=id+"/"+model+"/";
                int vehicles=count(prefix+"Qty");
                int included=count(prefix+"Km");
                seats+=(long)vehicles*count(model+"/Seats");
                if(!knownDistance){
                    if(included<1)continue fleet;
                    allowances.add(vehicles+" × "+text(model+"/Name")+" ("+included+" km"+(vehicles>1?" each":"")+")");
                }else if(km>included){
                    BigDecimal rate=number(prefix+"Extra");
                    if(rate.signum()<=0)continue fleet;
                    price=price.add(rate.multiply(valueOf((long)(km-included)*vehicles)));
                }
            }
            if(seats>=passengers){
                String details=knownDistance?km+" km per vehicle":"Includes "+allowances;
                add("Packages",id,"",text(id+"/Name")+" · "+details,1,"package",price);
            }
        }
    }

    private static final Pattern CAKE_PORTIONS=Pattern.compile(
            "([1-9][0-9]{0,5})(?: *(?:[-–]|to) *([1-9][0-9]{0,5}))?(?: +(servings|people|guests|slices))?",Pattern.CASE_INSENSITIVE);

    private static BigDecimal cakeKg(String weight){
        var matcher=WEIGHT.matcher(weight);
        if(!matcher.matches())return null;
        BigDecimal kg=new BigDecimal(matcher.group(1));
        return matcher.group(2).equalsIgnoreCase("g")?kg.movePointLeft(3):kg;
    }

    private void cakes(){
        BigDecimal kg=null;
        if(request.answers().containsKey("cakes.weight")){
            String raw=answer("cakes.weight","");
            if(!AMOUNT.matcher(raw).matches())return;
            kg=new BigDecimal(raw);
            if(kg.signum()<=0)return;
        }
        for(String id:album("Cake designs")){
            if(!matchesFunction(id))continue;
            for(String weight:album(id+"/Weights"))
                cake("Cake designs",id,weight,text(weight+"/Name"),kg);
        }
        for(String id:album("Packages"))
            cake("Packages",id,"",text(id+"/Weight"),kg);
    }

    private void cake(String group,String id,String variant,String weight,BigDecimal kg){
        String key=variant.isEmpty()?id:variant;
        if(weight.isBlank() || !eligible(key))return;
        BigDecimal size=cakeKg(weight);
        if(size!=null && size.signum()<=0)return;
        if(kg!=null && (size==null || size.compareTo(kg)<0))return;
        String label=text(id+"/Name")+" · "+weight;
        if(kg==null){
            var portions=CAKE_PORTIONS.matcher(cakeServings(id,variant,weight,size));
            if(portions.matches()){
                String max=portions.group(2);
                label+=" · serves about "+portions.group(1)+(max==null?"":"–"+max);
                if(Integer.parseInt(max==null?portions.group(1):max)<request.guests())label+=" · for cutting";
            }else label+=" · servings not listed";
        }
        // Cake and transport discount fields store the final payable price.
        BigDecimal amount=number(key+(text(key+"/Discount").isEmpty()?"/Price":"/Discount"));
        add(group,id,variant,label,1,"cake",amount);
    }

    // A package can reference multiple designs. Only inherit portions from an
    // unambiguous, same-sized design. Never infer portions from weight alone.
    private String cakeServings(String id,String variant,String weight,BigDecimal size){
        if(!variant.isEmpty())return text(variant+"/Servings");
        String stated=text(id+"/Servings");
        var designs=album(id+"/Cake designs");
        if(!stated.isEmpty() || designs.size()!=1)return stated;
        String found=null;
        for(String item:album(designs.get(0)+"/Weights")){
            String name=text(item+"/Name");
            BigDecimal linked=cakeKg(name);
            if(weight.equalsIgnoreCase(name) || (size!=null && linked!=null && size.compareTo(linked)==0)){
                String servings=text(item+"/Servings");
                if(found!=null && !found.equals(servings))return "";
                found=servings;
            }
        }
        return found==null?"":found;
    }

    private void florists(){
        // The studio has already counted and priced the ingredients. Never multiply these
        // quantities by attendance, or offer a single garland as a whole event package.
        for(String id:album("Packages")){
            if(!eligible(id) || count(id+"/Days")>1)continue;
            StringJoiner contents=new StringJoiner(", ");
            for(String item:album(id+"/Items")){
                String qty=number(id+"/"+item+"/Qty").stripTrailingZeros().toPlainString();
                contents.add(qty+" "+text(item+"/Unit")+" "+text(item+"/Name"));
            }
            String label=text(id+"/Name");
            if(contents.length()>0)label+=" · "+contents;
            add("Packages",id,"",label,1,"package",number(id+"/Price"));
        }
        for(String id:album(FLORAL_PRODUCTS)){
            if(!matchesFunction(id))continue;
            floralSet(id,"");
            for(String variant:album(id+"/Variants"))floralSet(id,variant);
        }
    }

    private void floralSet(String id,String variant){
        String item=variant.isEmpty()?id:variant;
        if(!text(item+"/Unit").equalsIgnoreCase("set") || !eligible(item))return;
        String name=text(id+"/Name")+(variant.isEmpty()?"":" · "+text(item+"/Name"));
        if(ACCESSORY.matcher(text(id+"/Type")+" "+name).find())return;
        String valid=text(item+"/Valid until");
        if(!valid.isEmpty() && valid.compareTo(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).toString())<0)return;
        int minimum=Math.max(1,count(item+"/Minimum"));
        boolean extra=extraFlowers(request);
        if(extra && groups.containsKey(EXTRA_FLOWERS)){
            // When a package is the base, the additional set is an independent, verifiable
            // catalogue line. Only use sets that are available in the listed quantity.
            pricedSet(EXTRA_FLOWERS,id,variant,item,"Extra flowers · "+name,minimum);
        }
        pricedSet(service,id,variant,item,extra?name+" (includes one extra set)":name,extra?minimum+1:minimum);
    }

    private void pricedSet(String slot,String id,String variant,String item,String name,int quantity){
        if(!text(item+"/Stock").isEmpty() && number(item+"/Stock").compareTo(valueOf(quantity))<0)return;
        BigDecimal price=number(item+"/Price"),threshold=ZERO;
        if(text(item+"/Mode").equals("Bulk"))for(String tier:album(item+"/Bulk")){
            BigDecimal from=number(tier+"/From");
            if(from.compareTo(threshold)>0 && from.compareTo(valueOf(quantity))<=0){
                threshold=from;
                price=number(tier+"/Price");
            }
        }
        addTo(slot,FLORAL_PRODUCTS,id,variant,name,quantity,quantity==1?"set":"sets",price.multiply(valueOf(quantity)));
    }

    private void products(String group,String key){
        int quantity=count(request,key,1);
        if(quantity<1)return;
        for(String id:album(group)){
            if(!matchesFunction(id))continue;
            List<String> choices=new ArrayList<>(album(id+"/Variants"));
            choices.add("");
            for(String variant:choices){
                String item=variant.isEmpty()?id:variant;
                int billed=Math.max(quantity,count(item+"/Minimum"));
                if(!eligible(item) || !text(item+"/Stock").isEmpty() && count(item+"/Stock")<billed)continue;
                String label=text(id+"/Name")+(variant.isEmpty()?"":" · "+text(item+"/Name"));
                String unit=text(item+"/Unit");
                add(group,id,variant,label,billed,unit.isEmpty()?"pieces":unit,
                        number(item+"/Price").multiply(valueOf(billed)));
            }
        }
    }

    private static String eventKey(String label){
        String lower=Normalizer.normalize(label,Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        return EVENT_SEPARATORS.matcher(lower).replaceAll("");
    }

    private boolean customEvent(String label){
        return !customName.isEmpty() && customName.equals(eventKey(label));
    }

    private boolean related(String label){
        if(service.equals("FLORISTS") && GENERAL_EVENTS.contains(eventKey(label)))return true;
        if(!occasion.equals("custom"))return occasion.equals(PlannerScope.occasion(label));
        String key=eventKey(label);
        return GENERAL_EVENTS.contains(key) || !key.isEmpty() && key.equals(customName);
    }

    private boolean eventListFits(List<String> labels){
        if(!occasion.equals("custom"))return occasionFits(labels);
        return labels.isEmpty() || labels.stream().anyMatch(this::related);
    }

    // Categories and function schedules also contain ordinary labels like "Double tier"
    // and "Dining". Only an explicitly identified occasion limits those lists.
    private boolean occasionFits(List<String> labels){
        boolean restricted=false;
        for(String label:labels){
            if(customEvent(label))return true;
            String tag=PlannerScope.occasion(label);
            if(tag.isEmpty())continue;
            if(occasion.equals(tag))return true;
            restricted=true;
        }
        return !restricted;
    }

    private boolean titleFits(String name){
        var match=OCCASION_IN_TITLE.matcher(name);
        if(!match.find())return true;
        String label=match.group();
        String type=PlannerScope.occasion(label);
        if(type.isEmpty())type="wedding"; // Bridal, groom and baraat offers
        if(occasion.equals(type))return true;
        // Within a wedding, a meal may be labelled for a particular ceremony.
        return occasion.equals("wedding") && service.equals("CATERERS")
                && Set.of("haldi","sangeet","reception","engagement").contains(type);
    }

    private boolean cakeFits(String id){
        var categories=album(id+"/Categories");
        if(!occasionFits(categories))return false;
        for(String category:categories){
            if(PlannerScope.occasion(category).isEmpty() && !titleFits(category))return false;
        }
        return true;
    }

    private boolean matchesFunction(String id){
        if(occasion.isEmpty())return true;
        String event=text(id+"/Event");
        if(!event.isEmpty())return related(event);
        for(String field:List.of("/Events","/Event type","/Event")){
            var tags=album(id+field);
            if(!tags.isEmpty())return tags.stream().anyMatch(this::related);
        }
        switch(service){
            case "HALL" -> {
                var functions=album(id+"/Functions");
                if(!functions.isEmpty()){
                    var events=functions.stream().map(f->text(id+"/"+f+"/Name")).toList();
                    if(!occasionFits(events))return false;
                }
                if(!eventListFits(album("Events supported")))return false;
                // A space called "Wedding lawn" can host every event the venue supports.
                if(album("Spaces").contains(id))return true;
            }
            case "CAKES" -> {
                if(!cakeFits(id))return false;
                for(String design:album(id+"/Cake designs"))
                    if(!cakeFits(design))return false;
            }
            case "TRANSPORTATION" -> {
                if(!occasion.equals("wedding") && (!album(id+"/Wedding extras").isEmpty()
                        || album(id+"/Services").stream().anyMatch(name->!titleFits(name))))return false;
            }
            case "DECORATORS" -> {
                if(!eventListFits(album("Event type")))return false;
            }
            case "PHOTOGRAPHER","MAKEUP_ARTIST","FLORISTS","DJ","TENT" -> {
                if(!eventListFits(album("Events")))return false;
            }
        }
        return titleFits(text(id+"/Name"));
    }

    private void packages(String group){
        for(String id:album(group)){
            if(!eligible(id) || count(id+"/Days")>1)continue;
            BigDecimal amount=number(id+"/Price");
            if(amount.signum()<=0)continue;
            if(service.equals("PHOTOGRAPHER"))amount=amount.subtract(number(id+"/Discount"));
            if(service.equals("DECORATORS") && group.equals("Packages"))amount=amount.add(number(id+"/Extra"));
            if(service.equals("TENT") && !fits(id+"/",request.guests(),"Min guests","Max guests"))continue;
            if(service.equals("DJ")){
                if(!text(id+"/Guests").isEmpty() && count(id+"/Guests")<request.guests())continue;
                int requested=count(request,"dj.hours",0);
                int extra=requested-count(id+"/Hours");
                if(extra>0){
                    if(count(id+"/Hours")==0 || number(id+"/Overtime").signum()<=0)continue;
                    amount=amount.add(number(id+"/Overtime").multiply(valueOf(extra)));
                }
            }
            if(service.equals("DJ") && count(id+"/Hours")>0){
                int hours=Math.max(count(id+"/Hours"),count(request,"dj.hours",0));
                add(group,id,"",text(id+"/Name")+" · "+hours+" h",1,"package",amount);
            }else fixed(group,id,amount);
        }
    }
}
