package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Profile;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlanRateOccasionTests {
    private final Map<String,String> fields=new HashMap<>(Map.of(
            "City / village","Omerga","Business name","Test provider"));
    private final Map<String,List<String>> albums=new HashMap<>();

    private void item(String group,String id,String label){
        albums.computeIfAbsent(group,k->new ArrayList<>()).add(id);
        fields.put(id+"/Name",label);
        fields.put(id+"/Price","2500");
    }

    private List<String> offers(String occasion,String service){
        return offers(occasion,service,null);
    }

    private List<String> offers(String occasion,String service,String eventName){
        return offers(occasion,service,eventName,Map.of("transportation.km",List.of("20"),
                "transportation.passengers",List.of("2")));
    }

    private List<String> offers(String occasion,String service,String eventName,Map<String,List<String>> answers){
        var data=new Data(fields,albums,List.of(),List.of());
        var profile=new Profile(UUID.randomUUID(),service,true,data,false,0,0,false,false);
        var request=new Request(occasion,"My event","Omerga","Maharashtra",LocalDate.of(2038,6,20),100,
                BigDecimal.valueOf(100000),List.of(service),answers,"",null,eventName);
        List<Line> lines=new ArrayList<>();
        String key=service.equals("CATERERS")?"CATERERS · Lunch":service;
        new PlanRates(request,profile,null).collect(Map.of(key,lines),Set.of());
        return lines.stream().map(Line::itemId).toList();
    }

    @Test void customEventUsesTheTypedNameEvenAfterRenamingThePlan(){
        item("Designs","party","Student showcase");
        albums.put("party/Event type",List.of("Wedding","School Annual Day"));
        item("Designs","unrelated","Flowers");
        fields.put("unrelated/Event","College Festival");
        item("Designs","neutral","Stage");
        item("Designs","general","Backdrop");
        albums.put("general/Event type",List.of("All Events"));
        assertEquals(List.of("party","neutral","general"),offers("custom","DECORATORS","  SCHOOL-annual   day!"));
        fields.put("neutral/Event","My event");
        assertEquals(List.of("neutral","general"),offers("custom","DECORATORS"));
    }

    @Test void customProfileListsRespectUnlistedEventsAndUnrelatedRestrictions(){
        item("Spaces","hall","Main hall");
        fields.put("hall/Seats","200");
        albums.put("Events supported",List.of("Wedding","Housewarming"));
        assertEquals(List.of("hall"),offers("custom","HALL","House-warming"));
        albums.put("Events supported",List.of("College Festival"));
        assertTrue(offers("custom","HALL","Housewarming").isEmpty());
        item("Shoot services","shoot","Portraits");
        fields.put("shoot/Unit","Full day");
        fields.put("shoot/Category","Photography");
        albums.put("Events",List.of("Wedding","शाळेचा वार्षिक उत्सव"));
        assertEquals(List.of("shoot"),offers("custom","PHOTOGRAPHER","शाळेचा वार्षिक-उत्सव"));
        assertTrue(offers("custom","PHOTOGRAPHER","Housewarming").isEmpty());
    }

    @Test void customEventsAllowNeutralCakeStylesWithoutAllowingWeddingOnlyOffers(){
        item("Cake designs","plain","Flower design");
        item("plain/Weights","weight","1 kg");
        albums.put("plain/Categories",List.of("Single Tier","Theme Cake"));
        assertEquals(List.of("plain"),offers("custom","CAKES","Family Gathering"));
        albums.put("plain/Categories",List.of("Wedding","Single Tier"));
        assertTrue(offers("custom","CAKES","Family Gathering").isEmpty());
    }

    private void collectAnchor(String name,String rate,List<Line> rates){
        var data=new Data(Map.of("City / village","Omerga","Stage name","Host",
                "event/"+name+"/Price",rate,"event/"+name+"/Unit","Per hour"),Map.of(),List.of(name),List.of());
        var profile=new Profile(UUID.randomUUID(),"EVENT_ANCHORS",true,data,false,0,0,false,false);
        var request=new Request("custom","My plan","Omerga","MH",LocalDate.of(2038,6,20),100,
                BigDecimal.valueOf(100000),List.of("EVENT_ANCHORS"),Map.of("event_anchors.event",List.of("Other Events"),
                "event_anchors.hours",List.of("2")),"",null,"College-FESTIVAL!");
        new PlanRates(request,profile,null).collect(Map.of(PlanRates.anchorKey("Other Events"),rates),Set.of());
    }

    @Test void pricedMatchingAnchorReplacesGenericRatesRegardlessOfProviderOrder(){
        List<Line> rates=new ArrayList<>();
        collectAnchor("Other Events","500",rates);
        collectAnchor("Family Gathering","400",rates);
        collectAnchor("College Festival","",rates);
        assertEquals(List.of("Other Events"),rates.stream().map(Line::itemId).toList());
        collectAnchor("College Festival","900",rates);
        collectAnchor("Other Events","400",rates);
        assertEquals(List.of("College Festival"),rates.stream().map(Line::itemId).toList());
        assertEquals(new BigDecimal("1800.00"),rates.get(0).amount());
        collectAnchor("College Festival","800",rates);
        assertEquals(2,rates.size());
    }

    @Test void cakesAndTheirPackagesRespectEventCategoriesButNotDesignStyle(){
        item("Cake designs","rose","Rose garden");
        item("rose/Weights","roseKg","1 kg");
        albums.put("rose/Categories",List.of("Wedding","Double Tier"));
        item("Packages","box","Personalised box");
        fields.put("box/Weight","1 kg");
        albums.put("box/Cake designs",List.of("rose"));
        item("Cake designs","vanilla","Vanilla");
        item("vanilla/Weights","vanillaKg","1 kg");
        albums.put("vanilla/Categories",List.of("Single Tier"));
        item("Cake designs","party","Confetti");
        item("party/Weights","partyKg","1 kg");
        albums.put("party/Categories",List.of("Birthday Party","Theme Cake"));
        assertEquals(List.of("vanilla","party"),offers("birthday","CAKES"));
        assertEquals(List.of("rose","vanilla","box"),offers("wedding","CAKES"));
        assertEquals(List.of("rose","vanilla","party","box"),offers("cakes","CAKES"));
    }

    @Test void decoratorsAndMakeupUseTheSelectedOccasionIncludingAliases(){
        item("Designs","party","Confetti");
        albums.put("party/Event type",List.of("Birthday Party"));
        item("Designs","wedding","Floral arch");
        albums.put("wedding/Event type",List.of("Wedding"));
        assertEquals(List.of("party"),offers("birthday","DECORATORS"));
        item("Makeup looks","look","Evening look");
        fields.put("look/Unit","Per look");
        albums.put("look/Events",List.of("Wedding","Wedding Reception"));
        assertTrue(offers("anniversary","MAKEUP_ARTIST").isEmpty());
        assertEquals(List.of("look"),offers("reception","MAKEUP_ARTIST"));
    }

    @Test void aMixedMenuRequiresEveryDietOnTheSamePlatePackage(){
        item("Food menu","rice","Rice");
        for(String id:List.of("veg","both","custom","unknown")){
            item("Plate packages",id,id);
            fields.put(id+"/Meal","Lunch");
            albums.put(id+"/Items",List.of("rice"));
        }
        albums.put("Diet",List.of("Both","Jain Food"));
        albums.put("veg/Diet",List.of("Pure Vegetarian"));
        albums.put("both/Diet",List.of("Both"));
        albums.put("custom/Diet",List.of("Veg","Non-Veg","Jain Food"));
        assertEquals(List.of("veg","custom"),offers("wedding","CATERERS",null,
                Map.of("caterers.food",List.of("Vegetarian"))));
        assertEquals(List.of("both","custom"),offers("wedding","CATERERS",null,
                Map.of("caterers.food",List.of("Non-vegetarian","Vegetarian"))));
        assertEquals(List.of("custom"),offers("wedding","CATERERS",null,
                Map.of("caterers.food",List.of("Vegetarian","Jain"))));
    }

    @Test void combinedVenueCanBeCustomButCannotCountASeparateRentalAsIncluded(){
        item("Spaces","hall","Main hall");
        item("Spaces","lawn","Lawn");
        fields.put("hall/Seats","200");
        fields.put("lawn/Seats","300");
        fields.put("hall/Setting","Indoor");
        fields.put("lawn/Setting","Outdoor");
        item("Packages","pack","Party package");
        fields.put("pack/Type","Custom combination");
        albums.put("pack/Spaces",List.of("hall","lawn"));
        var answers=Map.of("hall.setting",List.of("Indoor","Outdoor"));
        assertEquals(List.of("pack"),offers("wedding","HALL",null,answers));
        fields.put("pack/lawn/Extra charge","true");
        assertTrue(offers("wedding","HALL",null,answers).isEmpty());
    }

    @Test void neutralMenusStayEligibleAndNamedMenusDoNotCrossOccasions(){
        item("Food menu","rice","Rice");
        item("Plate packages","general","House thali");
        item("Plate packages","special","Wedding thali");
        item("Plate packages","year","Wedding anniversary buffet");
        for(String id:albums.get("Plate packages")){
            fields.put(id+"/Meal","Lunch");
            albums.put(id+"/Items",List.of("rice"));
        }
        assertEquals(List.of("general"),offers("birthday","CATERERS"));
        assertEquals(List.of("general","year"),offers("anniversary","CATERERS"));
        assertEquals(List.of("general","special"),offers("wedding","CATERERS"));
    }

    @Test void venueScheduleAndPhotographerEventListsAreRespected(){
        item("Spaces","hall","Grand Hall");
        fields.put("hall/Seats","200");
        item("Packages","pack","Two spaces");
        fields.put("pack/Maximum guests","200");
        albums.put("pack/Functions",List.of("event0","event1"));
        fields.put("pack/event0/Name","Wedding");
        fields.put("pack/event1/Name","Dining");
        albums.put("Events supported",List.of("Wedding","Birthday"));
        assertEquals(List.of("hall"),offers("birthday","HALL"));
        assertEquals(List.of("hall","pack"),offers("wedding","HALL"));
        assertTrue(offers("corporate","HALL").isEmpty());
        item("Shoot services","shoot","Portraits");
        fields.put("shoot/Unit","Full day");
        fields.put("shoot/Category","Photography");
        albums.put("Events",List.of("Wedding"));
        assertTrue(offers("birthday","PHOTOGRAPHER").isEmpty());
        assertTrue(offers("wedding","PHOTOGRAPHER").contains("shoot"));
    }

    @Test void floristChecksTheEventDateAndExactQuantitiesOfPackageContents(){
        item("Packages","roses","Rose welcome");
        item("Loose flowers","pink","Pink roses");
        albums.put("roses/Items",List.of("pink"));
        fields.put("pink/Unit","kg");
        fields.put("pink/From","2038-06-20");
        fields.put("pink/Until","2038-06-20");
        fields.put("roses/pink/Qty","0.5");
        fields.put("pink/Stock","0.5");
        assertEquals(List.of("roses"),offers("wedding","FLORISTS"));
        fields.put("pink/Stock","0.49");
        assertTrue(offers("wedding","FLORISTS").isEmpty());
        fields.put("pink/Stock","2");
        fields.put("pink/Until","2038-06-19");
        assertTrue(offers("wedding","FLORISTS").isEmpty());
        fields.put("pink/Until","2038-06-21");
        fields.put("pink/Status","Out of stock");
        assertTrue(offers("wedding","FLORISTS").isEmpty());
    }

    @Test void floristUsesReadySetsThatMeetShopMinimumsAndExcludesPersonalAccessories(){
        item("Floral products","entrance","Entrance decoration");
        item("Floral products","necklace","Floral jewellery");
        item("Floral products","garland","Jasmine garland");
        fields.put("entrance/Unit","Set");
        fields.put("necklace/Unit","set");
        fields.put("garland/Unit","piece");
        fields.put("entrance/Minimum","2");
        fields.put("entrance/Stock","1");
        assertTrue(offers("birthday","FLORISTS").isEmpty());
        fields.put("entrance/Stock","2");
        assertEquals(List.of("entrance"),offers("birthday","FLORISTS"));
    }

    @Test void weddingFleetIsExcludedWithoutRemovingOrdinaryTransport(){
        item("Vehicle models","car","Car");
        fields.put("car/Seats","4");
        fields.put("car/Rate","15");
        item("car/Vehicles","taxi","Taxi");
        item("Packages","fleet","Decorated fleet");
        albums.put("fleet/Vehicle models",List.of("car"));
        albums.put("fleet/Wedding extras",List.of("Bridal car"));
        fields.put("fleet/car/Qty","1");
        fields.put("fleet/car/Km","100");
        assertEquals(List.of("car"),offers("corporate","TRANSPORTATION"));
        assertEquals(List.of("car","fleet"),offers("wedding","TRANSPORTATION"));
    }
}
