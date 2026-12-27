package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VenuePlanDetailsTests {
    private final Map<String,String> fields=new HashMap<>();
    private final Map<String,List<String>> albums=new HashMap<>();

    private Map<String,String> details(String service,String group,String id,String variant){
        var data=new Data(fields,albums,List.of(),List.of());
        var request=new Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),
                50,BigDecimal.valueOf(100000),List.of("HALL","CATERERS", "ACCOMMODATION","TRANSPORTATION"),Map.of(),"");
        var item=new Line(service,UUID.randomUUID(),"Provider",group,id,variant,"Offer",
                BigDecimal.ONE,"package",BigDecimal.TEN,null);
        return PlanDetails.describe(request,data,item);
    }

    @Test void venueResolvesOnlySelectedResourcesAndSeparatesExtrasFromTheQuote(){
        albums.put("Spaces",List.of("hall","lawn","studio"));
        albums.put("pack/Spaces",List.of("hall","lawn"));
        albums.put("Furniture",List.of("chairs"));
        albums.put("pack/Furniture",List.of("chairs"));
        albums.put("pack/Functions",List.of("f"));
        albums.put("pack/f/Areas",List.of("hall","lawn"));
        albums.put("Charges",List.of("clean","ref"));
        fields.put("hall/Name","Royal banquet");
        fields.put("hall/Seats","500");
        fields.put("lawn/Name","Lawn");
        fields.put("studio/Name","Unrelated room");
        fields.put("pack/lawn/Extra charge","true");
        fields.put("pack/lawn/Additional fee (₹)","8000");
        fields.put("chairs/Name","VIP chairs");
        fields.put("pack/chairs/Quantity","50");
        fields.put("pack/f/Name","Wedding");
        fields.put("pack/f/Timing","10 AM");
        fields.put("pack/Exclusions","Food");
        fields.put("clean/Name","Cleaning");
        fields.put("clean/Mandatory","true");
        fields.put("clean/Price","1200");
        fields.put("ref/Name","Refundable fee");
        fields.put("ref/Mandatory","true");
        fields.put("ref/Refundable","true");
        fields.put("ref/Price","500");
        fields.put("Caterers/Entry fee (₹)","900");
        fields.put("Florists/Entry fee (₹)","999");
        var details=details("HALL","Packages","pack","");
        assertEquals("Royal banquet (500 seats)",details.get("Spaces"));
        assertEquals("50 × VIP chairs",details.get("Furniture"));
        assertEquals("Wedding, 10 AM, Royal banquet",details.get("Schedule"));
        assertEquals("Lawn, ₹8000",details.get("Billed separately"));
        assertEquals("Caterers entry ₹900 · Cleaning, ₹1200",details.get("Included fees"));
        assertEquals("Food",details.get("Exclusions"));
        assertFalse(details.toString().contains("Unrelated"));
        var hall=details("HALL","Spaces","hall","");
        assertEquals("500 seats",hall.get("Space"));
        assertFalse(hall.containsKey("Furniture"));
    }

    @Test void aMenuListsSelectedDishesAndCountersWithCustomChoiceRulesOnlyWhenApplicable(){
        albums.put("Food menu",List.of("j","k","other"));
        albums.put("Live counters",List.of("c"));
        albums.put("m/Items",List.of("j","k","c"));
        albums.put("c/Counter dishes",List.of("Bhel"));
        albums.put("m/Included",List.of("Serving staff"));
        albums.put("Diet",List.of("Jain"));
        fields.put("j/Name","Jalebi");
        fields.put("j/Category","Sweets");
        fields.put("k/Name","Kheer");
        fields.put("k/Category","Sweets");
        fields.put("other/Name","Gulab jamun");
        fields.put("c/Name","Chaat");
        fields.put("m/j/Required","true");
        fields.put("m/k/Upgrade","25");
        fields.put("m/rules/Sweets/Max","1");
        fields.put("m/Mode","Customisable");
        var menu=details("CATERERS","Plate packages","m","");
        assertEquals("Jalebi (required) · Kheer (+₹25/plate)",menu.get("Menu choices"));
        assertEquals("Chaat (Bhel)",menu.get("Counter choices"));
        assertEquals("Sweets (max 1)",menu.get("Choice limits"));
        assertEquals("Serving staff",menu.get("Included"));
        assertFalse(menu.containsKey("Diet"));
        fields.put("m/Mode","Fixed");
        var fixed=details("CATERERS","Plate packages","m","");
        assertFalse(fixed.containsKey("Choice limits"));
        assertEquals("Jalebi · Kheer",fixed.get("Dishes"));
    }

    @Test void fleetAllowanceAndVehicleSpecificRateStaySeparate(){
        albums.put("Vehicle models",List.of("sedan"));
        albums.put("p/Vehicle models",List.of("sedan"));
        albums.put("sedan/Vehicles",List.of("cab"));
        albums.put("p/Included",List.of("Fuel"));
        fields.put("sedan/Name","Sedan");
        fields.put("sedan/Seats","4");
        fields.put("sedan/Rate","16");
        fields.put("cab/Rate","18");
        fields.put("cab/Registration","private");
        fields.put("p/sedan/Qty","2");
        fields.put("p/sedan/Km","300");
        fields.put("p/sedan/Extra","22");
        var fleet=details("TRANSPORTATION","Packages","p","");
        assertEquals("2 × Sedan (4 seats, 300 km each, ₹22/extra km)",fleet.get("Vehicles"));
        assertEquals("Fuel",fleet.get("Included"));
        var cab=details("TRANSPORTATION","Vehicles","sedan","cab");
        assertEquals("₹18",cab.get("Rate per km"));
        assertFalse(cab.containsKey("Included"));
        assertFalse(cab.toString().contains("private"));
    }

    @Test void roomIncludesOnlyItsOwnBreakfastAndValidTimes(){
        fields.put("r/Breakfast","false");
        fields.put("r/Guests","4");
        fields.put("Check-in","840");
        fields.put("Checkout","1440");
        albums.put("Food options",List.of("Lunch"));
        var room=details("ACCOMMODATION","Rooms","r","");
        assertEquals(Map.of("Guests per room","4","Breakfast included","No","Check-in","2:00 PM"),room);
    }
}
