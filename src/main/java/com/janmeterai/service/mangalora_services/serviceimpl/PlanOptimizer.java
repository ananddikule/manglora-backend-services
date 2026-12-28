package com.janmeterai.service.mangalora_services.serviceimpl;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Key;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.annotation.JsonDeserialize;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;

/** One required choice per service, meal, printed product or hosted function, using current public rates. */
@Service
public class PlanOptimizer {
    public record EventPin(Double latitude,Double longitude,String address) {
        static boolean validCoordinates(Double lat,Double lon){
            return lat!=null && lon!=null && Math.abs(lat)<=90 && Math.abs(lon)<=180;
        }

        // Great-circle estimate, rounded to the same metre unit used in Explore.
        Integer metresTo(Double lat,Double lon){
            if(!validCoordinates(lat,lon))return null;
            double dLat=Math.sin(Math.toRadians(lat-latitude)/2);
            double dLon=Math.sin(Math.toRadians(lon-longitude)/2);
            double h=dLat*dLat+Math.cos(Math.toRadians(latitude))*Math.cos(Math.toRadians(lat))*dLon*dLon;
            return (int)Math.round(2*6_371_000*Math.asin(Math.sqrt(Math.min(1,h))));
        }
    }

    public record Request(String questionnaireId,String name,String city,String state,LocalDate date,
                          int guests,BigDecimal budget,List<String> services,Map<String,List<String>> answers,String description,
                          @JsonInclude(JsonInclude.Include.NON_NULL) EventPin eventPin,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String eventName,
                          @JsonDeserialize(using=CountReader.class) Integer planCount,
                          @JsonInclude(JsonInclude.Include.NON_NULL) @JsonDeserialize(using=CountReader.class) Integer pageSize,
                          @JsonInclude(JsonInclude.Include.NON_NULL) String cursor) {
        public static final int DEFAULT_COUNT=10, MAX_COUNT=50;
        public Request{
            if(planCount==null)planCount=DEFAULT_COUNT;
            // Older drafts may contain an item count that no longer describes the selected offer.
            if(answers!=null && answers.containsKey("florists.quantity") && services!=null && services.contains("FLORISTS")){
                answers=new LinkedHashMap<>(answers);
                answers.remove("florists.quantity");
            }
        }
        public Request(String questionnaireId,String name,String city,String state,LocalDate date,int guests,
                       BigDecimal budget,List<String> services,Map<String,List<String>> answers,String description,
                       EventPin eventPin,String eventName,Integer planCount){
            this(questionnaireId,name,city,state,date,guests,budget,services,answers,description,eventPin,eventName,planCount,null,null);
        }
        // Page navigation belongs to a comparison, never to a saved event or cart entry.
        Request event(){
            return pageSize==null && cursor==null ? this : new Request(questionnaireId,name,city,state,date,guests,
                    budget,services,answers,description,eventPin,eventName,pageSize);
        }
        public Request(String questionnaireId,String name,String city,String state,LocalDate date,
                       int guests,BigDecimal budget,List<String> services,Map<String,List<String>> answers,
                       String description,EventPin eventPin,String eventName){
            this(questionnaireId,name,city,state,date,guests,budget,services,answers,description,eventPin,eventName,null);
        }
        // Old custom plans used the plan title as the occasion. New plans can be renamed independently.
        String occasionName(){return eventName==null?name:eventName;}
        public Request(String questionnaireId,String name,String city,String state,LocalDate date,
                       int guests,BigDecimal budget,List<String> services,Map<String,List<String>> answers,String description,EventPin eventPin){
            this(questionnaireId,name,city,state,date,guests,budget,services,answers,description,eventPin,null);
        }
        public Request(String questionnaireId,String name,String city,String state,LocalDate date,
                       int guests,BigDecimal budget,List<String> services,Map<String,List<String>> answers,String description){
            this(questionnaireId,name,city,state,date,guests,budget,services,answers,description,null);
        }
    }
    // Jackson normally coerces e.g. 2.8 to 2. Require an integer when the customer sets a count.
    public static final class CountReader extends ValueDeserializer<Integer>{
        @Override public Integer deserialize(JsonParser parser,DeserializationContext context){
            if(!parser.hasToken(JsonToken.VALUE_NUMBER_INT))
                return context.reportInputMismatch(Integer.class,"Expected a whole number of plans");
            return parser.getIntValue();
        }
    }
    public record Line(String service,UUID id,String provider,String group,String itemId,String variantId,
                       String label,BigDecimal quantity,String unit,BigDecimal amount,
                       @JsonInclude(JsonInclude.Include.NON_NULL) Integer distanceMetres,
                       @JsonInclude(JsonInclude.Include.NON_EMPTY) Map<String,String> details) {
        public Line {
            details=details==null?Map.of():Collections.unmodifiableMap(new LinkedHashMap<>(details));
        }
        public Line(String service,UUID id,String provider,String group,String itemId,String variantId,
                    String label,BigDecimal quantity,String unit,BigDecimal amount,Integer distanceMetres){
            this(service,id,provider,group,itemId,variantId,label,quantity,unit,amount,distanceMetres,null);
        }
        Line withDetails(Map<String,String> contents){
            return new Line(service,id,provider,group,itemId,variantId,label,quantity,unit,amount,distanceMetres,contents);
        }
    }
    public record Option(String title,BigDecimal total,List<Line> items) {}
    public record Issue(String code,String service,String part,String editKey,String message) {}
    public record Result(List<Option> options,String message,List<Issue> issues) {
        Result(List<Option> options,String message){this(options,message,List.of());}
        static Result unavailable(Issue issue){return new Result(List.of(),issue.message(),List.of(issue));}
    }

    // These snapshots are internal. Only anonymous references go to the model.
    record Source(Key key,boolean blocked,double rating,int reviews,Integer metres,List<String> rows) {}
    record Market(List<String> requirements,List<List<Line>> groups,List<Source> sources,Result problem){
        static Market empty(Result problem){return new Market(List.of(),List.of(),List.of(),problem);}
        Result fallback(Request request){return problem!=null?problem:PlanCombinations.rank(groups,request);}
        boolean hasAffordablePlan(Request request){
            // Each group is already sorted by the full price for the requested quantity.
            return problem==null && groups.stream().map(group->group.get(0).amount())
                    .reduce(BigDecimal.ZERO,BigDecimal::add).compareTo(request.budget())<=0;
        }
    }

    private final ExploreService explore;
    private final PublicProfileService profiles;
    private final NamedParameterJdbcTemplate db;
    private final ObjectMapper json;

    public PlanOptimizer(ExploreService explore,PublicProfileService profiles,JdbcTemplate db,ObjectMapper json) {
        this.explore=explore;
        this.profiles=profiles;
        this.db=new NamedParameterJdbcTemplate(db);
        this.json=json;
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Result generate(Request request) {
        return market(request,false).fallback(request);
    }

    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Market market(Request request,boolean includeCatalogue) {
        Map<String,List<Line>> groups=new LinkedHashMap<>();
        for(String category:request.services()){
            if(category.equals("CATERERS")){
                for(String meal:PlanRates.meals(request))groups.put("CATERERS · "+meal,new ArrayList<>());
            }else if(category.equals("PRINTING_SERVICES")){
                PlanRates.printGroups(request,groups);
            }else if(category.equals("EVENT_ANCHORS")){
                var events=PlanRates.anchorEvents(request);
                if(events.isEmpty())return Market.empty(Result.unavailable(new Issue("NO_OFFER",category,"","event_anchors.event",
                        "Choose at least one function for the event anchor.")));
                for(String event:events)groups.put(PlanRates.anchorKey(event),new ArrayList<>());
            }else{
                groups.put(category,new ArrayList<>());
                if(category.equals("FLORISTS") && PlanRates.extraFlowers(request))
                    groups.put(PlanRates.EXTRA_FLOWERS,new ArrayList<>());
            }
        }
        var listings=explore.inCity(request.city(),request.state());
        if(listings.isEmpty())return Market.empty(Result.unavailable(new Issue("NO_CITY","","","place",
                "No services are available in "+request.city()+" yet. Choose another city on the map.")));
        List<Key> keys=new ArrayList<>();
        List<Source> sources=new ArrayList<>();
        Map<Key,ExploreService.Listing> cards=new HashMap<>();
        Map<Key,Integer> distances=new HashMap<>();
        Set<String> listed=new HashSet<>(),open=new HashSet<>();
        List<Key> conflicts=new ArrayList<>();
        for(var card:listings){
            if(!request.services().contains(card.service()))continue;
            listed.add(card.service());
            var key=new Key(card.service(),card.id());
            if(includeCatalogue)cards.put(key,card);
            keys.add(key);
            // Only the public listing may supply a location. A missing pin is unknown, never zero.
            if(request.eventPin()!=null)distances.put(key,request.eventPin().metresTo(card.latitude(),card.longitude()));
        }
        // Bound the number of profile payloads held at once. Never read a customer's
        // private order details or unmask contacts to produce a suggestion.
        for(int start=0;start<keys.size();start+=64){
            List<Key> candidates=keys.subList(start,Math.min(start+64,keys.size()));
            Set<Key> batch=new HashSet<>(candidates);
            // Read the whole public selection before checking dates or pricing individual choices.
            var providers=profiles.batch(batch,null);
            removeUnavailable(batch,request);
            var blockedAreas=hallCalendar(batch,request.date().toString());
            for(Key key:candidates){
                if(batch.contains(key))open.add(key.service());
                if(!batch.contains(key) || key.service().equals("HALL") && blockedAreas.containsKey(key.id()))
                    conflicts.add(key);
            }
            for(Key key:candidates){
                var p=providers.get(key);
                if(p==null)continue;
                if(includeCatalogue){
                    var card=cards.get(key);
                    sources.add(new Source(key,!batch.contains(key),card.rating(),card.reviewCount(),
                            distances.get(key),CityCatalogue.rows(p,keys.size()>16)));
                }
                if(!batch.contains(key))continue;
                var unavailable=p.service().equals("HALL")?blockedAreas.getOrDefault(p.id(),Set.of()):Set.<String>of();
                new PlanRates(request,p,distances.get(key)).collect(groups,unavailable);
            }
        }
        PlanRates.finishFlowers(groups);
        Set<String> missing=new LinkedHashSet<>();
        groups.forEach((key,lines)->{
            if(lines.isEmpty())missing.add(key);
        });
        if(!missing.isEmpty()){
            Set<String> blocked=blockedMatches(request,conflicts,missing,open,groups.keySet());
            List<Issue> issues=new ArrayList<>();
            Set<String> reported=new HashSet<>();
            for(String key:missing){
                String[] fields=key.split(" · ",2);
                String service=fields[0];
                String part=fields.length==2?fields[1]:"";
                if(service.equals("EVENT_ANCHORS") && request.questionnaireId().equals("custom"))
                    part=request.occasionName();
                if(!listed.contains(service)){
                    if(reported.add(service))issues.add(new Issue("NO_SERVICE",service,"",alternative(request,service),
                            "There are no listings for "+label(service)+" in "+request.city()+". Try another location."));
                }else if(!open.contains(service) || blocked.contains(key)){
                    if(!open.contains(service) && !reported.add(service))continue;
                    String subject=label(service)+(part.isEmpty() || !open.contains(service)?"":" for "+part);
                    String date=request.date().format(DateTimeFormatter.ofPattern("d MMM yyyy",Locale.ENGLISH));
                    String when=service.equals("ACCOMMODATION")?"for the stay starting "+date:"on "+date;
                    issues.add(new Issue("UNAVAILABLE",service,open.contains(service)?part:"","date",
                            "I couldn’t find available "+subject+" "+when+". Try a different date."));
                }else issues.add(noOffer(request,service,part));
            }
            String message=issues.get(0).message();
            if(issues.size()>1)message+=" "+(issues.size()-1)+" more "+(issues.size()==2?"choice needs":"choices need")+" review.";
            return Market.empty(new Result(List.of(),message,List.copyOf(issues)));
        }
        return new Market(List.copyOf(groups.keySet()),groups.values().stream().map(PlanCombinations::choices).toList(),
                List.copyOf(sources),null);
    }

    // A few providers being booked does not mean that the date caused a failed quote.
    // Only on failure, check whether a blocked provider or hall space could otherwise
    // supply a missing group. These trial rates never enter a recommendation.
    private Set<String> blockedMatches(Request request,List<Key> conflicts,Set<String> missing,
                                       Set<String> open,Set<String> groups){
        if(conflicts.isEmpty())return Set.of();
        Set<String> relevant=new HashSet<>();
        for(String group:missing)relevant.add(group.split(" · ",2)[0]);
        var keys=conflicts.stream().filter(k->open.contains(k.service()) && relevant.contains(k.service())).toList();
        Set<String> matches=new HashSet<>();
        for(int start=0;start<keys.size();start+=64){
            Map<String,List<Line>> trial=new HashMap<>();
            for(String key:groups)trial.put(key,new ArrayList<>());
            var batch=new HashSet<>(keys.subList(start,Math.min(start+64,keys.size())));
            for(var profile:profiles.batch(batch,null).values())
                new PlanRates(request,profile,null).collect(trial,Set.of());
            for(String key:missing)if(!trial.get(key).isEmpty())matches.add(key);
        }
        return matches;
    }

    private static String label(String service){
        return switch(service){
            case "HALL" -> "venues";
            case "PHOTOGRAPHER" -> "photography";
            case "CATERERS" -> "catering";
            case "DECORATORS" -> "decoration";
            case "MEHENDI" -> "mehendi artists";
            case "MAKEUP_ARTIST" -> "makeup artists";
            case "BRIDAL_SERVICES" -> "bride and groom styling";
            case "DJ" -> "DJ and sound services";
            case "TENT" -> "tent providers";
            default -> service.toLowerCase(Locale.ROOT).replace('_',' ');
        };
    }

    private static String alternative(Request request,String service){
        return service.equalsIgnoreCase(request.questionnaireId())?"place":"services";
    }

    private static Issue noOffer(Request r,String service,String part){
        String edit=switch(service){
            case "CATERERS" -> "caterers.meals";
            case "EVENT_ANCHORS" -> r.questionnaireId().equals("event_anchors")?"event_anchors.event":"event_anchors.hours";
            case "CAKES" -> "cakes.weight";
            case "HALL" -> "hall.setting";
            case "TENT" -> "guests";
            case "TRANSPORTATION" -> r.answers().containsKey("transportation.km")?"transportation.passengers":"transportation.km";
            case "ACCOMMODATION" -> "accommodation.guests";
            case "PRINTING_SERVICES" -> "printing_services.product";
            case "DJ" -> "dj.hours";
            case "FURNITURE" -> "furniture.quantity";
            case "FLORISTS" -> PlanRates.extraFlowers(r)?"florists.extras":alternative(r,service);
            case "MEHENDI","DESSERTS","MAKEUP_ARTIST","BRIDAL_SERVICES" -> service.toLowerCase(Locale.ROOT)+".guests";
            default -> alternative(r,service);
        };
        var diets=r.answers().getOrDefault("caterers.food",List.of());
        var settings=r.answers().getOrDefault("hall.setting",List.of());
        String need=switch(service){
            case "CATERERS" -> part+" catering for "+r.guests()+" guests"
                    +(diets.size()>1?" with all selected menus ("+String.join(", ",diets)+")":"");
            case "EVENT_ANCHORS" -> "an anchor for "+part;
            case "PRINTING_SERVICES" -> part;
            case "CAKES" -> r.answers().containsKey("cakes.weight")?"a "+PlanRates.answer(r,"cakes.weight","")+" kg cake":"a cake for this event";
            case "TRANSPORTATION" -> "transport for "+PlanRates.answer(r,"transportation.passengers","")+" passengers";
            case "HALL" -> (settings.size()>1 || settings.contains("Indoor + outdoor")
                    ?"a venue with indoor and outdoor spaces for ":"a venue for ")+r.guests()+" guests";
            case "FLORISTS" -> PlanRates.extraFlowers(r)?"an extra flower set":"a flower package or decoration set";
            default -> label(service);
        };
        String action=switch(edit){
            case "caterers.meals" -> "Check the meal, food preference or guest count.";
            case "event_anchors.event" -> "Review the functions or hosting hours.";
            case "event_anchors.hours" -> "Review the hosting hours or change the location.";
            case "printing_services.product" -> "Change the printed items or try a different location.";
            case "cakes.weight" -> "Try a different cake weight or location.";
            case "transportation.km" -> "Enter a rough round-trip distance to compare vehicles priced by distance.";
            case "hall.setting" -> "Review the venue type or guest count.";
            case "florists.extras" -> "Choose “Use package flowers” to compare without an extra set.";
            case "place" -> "Try a different location.";
            case "services" -> "Review your services or try another location.";
            default -> "Review the requirements or try another location.";
        };
        return new Issue("NO_OFFER",service,part,edit,
                "I couldn’t find a listed price for "+need+" that fits your choices in "+r.city()+". "+action);
    }

    // Hall calendars are deliberately omitted from public profiles. Read them in
    // one batch, retaining only conflicts. Without a requested time slot, any
    // reservation on that day rules out the corresponding space or package.
    Map<UUID,Set<String>> hallCalendar(Set<Key> batch,String date){
        List<UUID> ids=batch.stream().filter(key->key.service().equals("HALL")).map(Key::id).toList();
        if(ids.isEmpty())return Map.of();
        Map<UUID,Set<String>> blocked=new HashMap<>();
        db.query("SELECT id,profile_data FROM hall_profiles WHERE id IN (:ids) AND profile_data LIKE '%\"Availability\"%'",
            Map.of("ids",ids),(RowCallbackHandler)row->{
                UUID id=row.getObject(1,UUID.class);
                Data data=json.readValue(row.getString(2),Data.class);
                for(String entry:data.albums().getOrDefault("Availability",List.of())){
                    var fields=data.fields();
                    if("Available".equalsIgnoreCase(fields.get(entry+"/Status"))
                            || Boolean.parseBoolean(fields.get(entry+"/Hidden")))continue;
                    String from=fields.getOrDefault(entry+"/From","");
                    String until=fields.getOrDefault(entry+"/Until","");
                    if(from.isBlank() || from.compareTo(date)>0 || (until.isBlank()?from:until).compareTo(date)<0)continue;
                    if(Boolean.parseBoolean(fields.get(entry+"/Whole venue"))){
                        batch.remove(new Key("HALL",id));
                        break;
                    }
                    blocked.computeIfAbsent(id,key->new HashSet<>()).addAll(data.albums().getOrDefault(entry+"/Areas",List.of()));
                }
            });
        return blocked;
    }

    void removeUnavailable(Set<Key> keys,Request request){
        if(keys.isEmpty())return;
        int nights=request.services().contains("ACCOMMODATION")
                ?PlanRates.count(request,"accommodation.nights",1):1;
        var params=Map.of("ids",keys.stream().map(Key::id).distinct().toList(),
                "day",request.date(),"last",request.date().plusDays(Math.max(0,nights-1)));
        db.query("""
            SELECT p.service,p.profile_id FROM provider_links p
            WHERE p.profile_id IN (:ids) AND (
               EXISTS (SELECT 1 FROM provider_blocks a WHERE a.link_id=p.id
                   AND a.blocked_day BETWEEN :day AND CASE WHEN p.service='ACCOMMODATION' THEN :last ELSE :day END)
               OR EXISTS (SELECT 1 FROM dashboard_bookings b WHERE b.link_id=p.id
                   AND b.status IN ('PENDING','CONFIRMED','COMPLETED')
                   AND b.event_day BETWEEN :day AND CASE WHEN p.service='ACCOMMODATION' THEN :last ELSE :day END)
            )
            """,params,(RowCallbackHandler)r->keys.remove(new Key(r.getString(1),r.getObject(2,UUID.class))));
    }
}
