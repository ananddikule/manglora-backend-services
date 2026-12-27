package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ArtistPlanDetailsTests {
    private Map<String,String> details(String service,String group,Map<String,String> fields,
                                       Map<String,List<String>> albums){
        var request=new Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),200,
                BigDecimal.valueOf(500000),List.of(service),Map.of("dj.hours",List.of("6")),"");
        var line=new Line(service,UUID.randomUUID(),"Studio",group,"p","",
                "Offer",BigDecimal.ONE,"package",BigDecimal.valueOf(15000),null);
        var data=new Data(fields,albums,List.of(),List.of());
        return PlanDetails.describe(request,data,line);
    }

    @Test void djUsesSelectedCountsAndOvertimeRatherThanStockOrAllFacilities(){
        var result=details("DJ","Packages",Map.of("p/Hours","4","p/Overtime","1000",
                "p/mic/Qty","5","mic/Stock","20","mic/Name","Wireless mic","p/sub/Qty","2",
                "sub/Name","Subwoofer","p/Setup included","true","p/Operator included","false"),
                Map.of("p/Items",List.of("sub","mic"),"Facilities",List.of("Backup generator")));
        assertEquals("2 × Subwoofer · 5 × Wireless mic",result.get("Artists & equipment"));
        assertEquals("Setup",result.get("Included"));
        assertEquals("2 h × ₹1000",result.get("Overtime in price"));
        assertFalse(result.toString().contains("generator"));
    }

    @Test void tentDistinguishesCountedMandapsFromFlooringByArea(){
        var result=details("TENT","Packages",Map.of("p/a/Qty","1","p/b/Qty","500",
                "a/Name","Mandap","b/Name","Carpet","a/Unit","Per sq. ft.","b/Unit","Per sq. ft.",
                "p/Installation included","true","p/Dismantling included","true"),
                Map.of("p/Items",List.of("a","b"),"Rental items",List.of("b")));
        assertEquals("1 × Mandap · Carpet (500 sq. ft.)",result.get("Tents & rental items"));
        assertEquals("Installation · Dismantling",result.get("Included"));
    }

    @Test void decoratorShowsOnlyRequiredItemsAndOnlyThePackageSurcharge(){
        var result=details("DECORATORS","Packages",Map.of("p/Extra","800","p/d/Qty","2",
                "d/Name","Flower arch","d/panel/Qty","3","panel/Name","White panel","p/d/Extra","100",
                "p/rose/Optional","true","p/rose/Qty","1","rose/Name","Bouquet"),
                Map.of("p/Items",List.of("d","rose"),"Designs",List.of("d"),"d/Items",List.of("panel")));
        assertEquals("2 × Flower arch",result.get("Decor"));
        assertEquals("3 × White panel",result.get("Per Flower arch"));
        assertEquals("₹800",result.get("Additional charge in price"));
        assertFalse(result.toString().contains("Bouquet"));
    }

    @Test void photographyShowsLinkedDeliverablesWithoutPublishingHiddenKitOrUnrelatedProducts(){
        var result=details("PHOTOGRAPHER","Packages",Map.of("p/book/Quantity","2","book/Name","Album",
                "secret/Name","Studio kit","p/Edited photos","150","p/Delivery days","14",
                "p/Online gallery","true","p/Reels","0","p/Wedding/Hours","8","unrelated/Name","Photo frame"),
                Map.of("p/Products",List.of("book"),"p/Equipment",List.of("secret"),"p/Events",List.of("Wedding"),
                        "Products",List.of("book","unrelated")));
        assertEquals("2 × Album",result.get("Products"));
        assertEquals("150",result.get("Edited photos"));
        assertEquals("14",result.get("Delivery days"));
        assertEquals("8 hours",result.get("Wedding coverage"));
        assertEquals("Online gallery",result.get("Included"));
        assertFalse(result.containsKey("Equipment"));
        assertFalse(result.containsKey("Reels"));
    }

    @Test void artistFactsStaySpecificToTheChosenService(){
        var fields=Map.of("p/Hairstyle","true","p/Draping","true","p/Trial available","true",
                "p/Hands","2","p/Duration","45 minutes","p/Description","Draping","p/Internal remarks","Private");
        var albums=Map.of("p/Technique",List.of("HD makeup"),"p/Style",List.of("Arabic"));
        assertEquals(Map.of("Description","Draping","Technique","HD makeup","Included","Hairstyle · Draping"),
                details("MAKEUP_ARTIST","Makeup looks",fields,albums));
        assertEquals(Map.of("Description","Draping","Style","Arabic","Hands per person","2","Duration","45 minutes"),
                details("MEHENDI","Group services",fields,albums));
        assertEquals(Map.of("Description","Draping","Duration","45 minutes"),
                details("BRIDAL_SERVICES","Styling services",fields,albums));
    }
}
