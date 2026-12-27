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

class PlanCakeRatesTests {
    private final Map<String,String> fields=new HashMap<>();
    private final Map<String,List<String>> albums=new HashMap<>();

    PlanCakeRatesTests(){
        fields.put("City / village","Omerga");
        fields.put("Business name","Test cakes");
        albums.put("Cake designs",List.of("confetti","bridal"));
        fields.put("confetti/Name","Confetti");
        albums.put("confetti/Categories",List.of("Birthday"));
        albums.put("confetti/Weights",List.of("small","large","special"));
        fields.put("small/Name","500 g");
        fields.put("small/Servings","5");
        fields.put("small/Price","450");
        fields.put("large/Name","2 kg");
        fields.put("large/Servings","18-20 guests");
        fields.put("large/Price","1800");
        fields.put("special/Name","Family size");
        fields.put("special/Price","1200");
        fields.put("bridal/Name","Rose");
        albums.put("bridal/Categories",List.of("Wedding"));
        albums.put("bridal/Weights",List.of("wedding"));
        fields.put("wedding/Name","3 kg");
        fields.put("wedding/Price","3100");
        albums.put("Packages",List.of("box"));
        albums.put("box/Cake designs",List.of("confetti"));
        fields.put("box/Name","Birthday box");
        fields.put("box/Weight","0.5 kg");
        fields.put("box/Price","800");
        fields.put("box/Discount","700");
    }

    private List<Line> quote(String kg){
        Map<String,List<String>> answers=kg==null?Map.of():Map.of("cakes.weight",List.of(kg));
        var request=new Request("birthday","Birthday","Omerga","Maharashtra",LocalDate.of(2038,6,20),
                18,BigDecimal.valueOf(5000),List.of("CAKES"),answers,"");
        var data=new Data(fields,albums,List.of(),List.of());
        var profile=new Profile(UUID.randomUUID(),"CAKES",true,data,false,0,0,false,false);
        List<Line> lines=new ArrayList<>();
        new PlanRates(request,profile,null).collect(Map.of("CAKES",lines),Set.of());
        return lines;
    }

    @Test void automaticShowsAllBirthdaySizesIncludingCuttingCakesAndVendorServings(){
        var lines=quote(null);
        assertEquals(List.of("Confetti · 500 g · serves about 5 · for cutting",
                "Confetti · 2 kg · serves about 18–20",
                "Confetti · Family size · servings not listed",
                "Birthday box · 0.5 kg · serves about 5 · for cutting"),
                lines.stream().map(Line::label).toList());
        assertEquals(new BigDecimal("700.00"),lines.get(3).amount());
        assertTrue(lines.stream().allMatch(line->line.quantity().equals(BigDecimal.ONE)));
    }

    @Test void packageDoesNotGuessServingsFromOtherSizesOrUnrelatedDesigns(){
        fields.put("box/Weight","1 kg");
        assertEquals("Birthday box · 1 kg · servings not listed",quote(null).get(3).label());
        fields.put("box/Servings","25");
        assertEquals("Birthday box · 1 kg · serves about 25",quote(null).get(3).label());
        albums.put("box/Cake designs",List.of("bridal"));
        assertEquals(3,quote(null).size());
    }

    @Test void specifiedWeightStillUsesNumericMinimumAndOriginalQuoteLabels(){
        assertEquals(List.of("Confetti · 2 kg"),quote("0.501").stream().map(Line::label).toList());
        assertEquals(List.of("Confetti · 500 g","Confetti · 2 kg","Birthday box · 0.5 kg"),
                quote("0.5").stream().map(Line::label).toList());
        assertTrue(quote("3").isEmpty());
        assertTrue(quote("unknown").isEmpty());
    }
}
