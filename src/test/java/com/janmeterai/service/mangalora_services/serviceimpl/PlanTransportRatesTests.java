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

class PlanTransportRatesTests {
    private final Map<String,String> fields=new HashMap<>();
    private final Map<String,List<String>> albums=new HashMap<>();

    PlanTransportRatesTests(){
        fields.put("City / village","Omerga");
        fields.put("Business name","Test transport");
        albums.put("Vehicle models",List.of("car","van"));
        fields.put("car/Name","Sedan");
        fields.put("car/Seats","4");
        fields.put("car/Rate","12");
        fields.put("car/Minimum km","100");
        albums.put("car/Vehicles",List.of("taxi"));
        fields.put("taxi/Name","Taxi");
        fields.put("van/Name","Van");
        fields.put("van/Seats","7");
        fields.put("van/Rate","20");
        albums.put("van/Vehicles",List.of("a","b"));
        fields.put("a/Name","Van A");
        fields.put("b/Name","Van B");
        albums.put("Packages",List.of("fleet"));
        fields.put("fleet/Name","Family transfer");
        fields.put("fleet/Price","14000");
        fields.put("fleet/Discount","12000");
        albums.put("fleet/Vehicle models",List.of("car","van"));
        fields.put("fleet/car/Qty","1");
        fields.put("fleet/car/Km","180");
        fields.put("fleet/car/Extra","14");
        fields.put("fleet/van/Qty","2");
        fields.put("fleet/van/Km","120");
        fields.put("fleet/van/Extra","22");
    }

    private List<Line> quote(int passengers,String km){
        String service="TRANSPORTATION";
        var answers=new HashMap<String,List<String>>();
        answers.put("transportation.passengers",List.of(String.valueOf(passengers)));
        if(km!=null)answers.put("transportation.km",List.of(km));
        var request=new Request("wedding","Wedding","Omerga","Maharashtra",LocalDate.of(2038,6,20),
                100,BigDecimal.valueOf(50000),List.of(service),answers,"");
        var data=new Data(fields,albums,List.of(),List.of());
        var profile=new Profile(UUID.randomUUID(),service,true,data,false,0,0,false,false);
        List<Line> lines=new ArrayList<>();
        new PlanRates(request,profile,null).collect(Map.of(service,lines),Set.of());
        return lines;
    }

    @Test void unknownDistanceShowsOnlyTheFixedOfferWithItsSeparateAllowances(){
        var lines=quote(3,null);
        assertEquals(1,lines.size());
        Line line=lines.get(0);
        assertEquals("Packages",line.group());
        assertEquals("fleet",line.itemId());
        assertEquals(BigDecimal.ONE,line.quantity());
        assertEquals(new BigDecimal("12000.00"),line.amount());
        assertEquals("Family transfer · Includes 1 × Sedan (180 km), 2 × Van (120 km each)",line.label());
        assertFalse(quote(18,null).isEmpty());
        assertTrue(quote(19,null).isEmpty());
    }

    @Test void unknownDistanceNeverFallsBackToMinimumFareOrUnavailableVehicles(){
        fields.put("b/Hidden","true");
        assertTrue(quote(3,null).isEmpty());
        fields.remove("b/Hidden");
        fields.remove("fleet/car/Km");
        assertTrue(quote(3,null).isEmpty());
        albums.remove("Packages");
        assertTrue(quote(3,null).isEmpty());
    }

    @Test void knownDistanceStillPricesIndividualVehiclesAndExcessPerVehicle(){
        var lines=quote(3,"200");
        Line taxi=lines.stream().filter(l->l.variantId().equals("taxi")).findFirst().orElseThrow();
        assertEquals(new BigDecimal("2400.00"),taxi.amount());
        Line fleet=lines.stream().filter(l->l.itemId().equals("fleet")).findFirst().orElseThrow();
        assertEquals("Family transfer · 200 km per vehicle",fleet.label());
        assertEquals(new BigDecimal("15800.00"),fleet.amount());
        fields.remove("fleet/van/Extra");
        assertTrue(quote(18,"200").isEmpty());
        assertTrue(quote(3,"0").isEmpty());
    }
}
