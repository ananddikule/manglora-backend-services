package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Line;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ProductPlanDetailsTests {
    private Map<String,String> details(String service,String group,String id,String variant,
                                       Map<String,String> fields,Map<String,List<String>> albums){
        var request=new Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),200,
                BigDecimal.valueOf(500000),List.of(service),Map.of("event_anchors.hours",List.of("6")),"");
        var line=new Line(service,UUID.randomUUID(),"Demo",group,id,variant,"Selected",
                BigDecimal.ONE,"event",BigDecimal.valueOf(5000),null);
        return PlanDetails.describe(request,new Data(fields,albums,List.of(),List.of()),line);
    }

    @Test void includesOnlyTheQuotedCakeWeightOrPackageAddOns(){
        var fields=Map.of("design/Name","Rose garden","design/fee/Chocolate","150",
                "half/Servings","5","full/Servings","10","topper/Name","Name topper","other/Name","Sparkler");
        var albums=Map.of("design/Weights",List.of("half","full"),"design/Flavours",List.of("Rose","Chocolate"),
                "pack/Cake designs",List.of("design"),"pack/Add-ons",List.of("topper","missing-id"),
                "pack/Services",List.of("Delivery"),"Add-ons",List.of("topper","other"));
        var cake=details("CAKES","Cake designs","design","full",fields,albums);
        assertEquals(Map.of("Servings","10","Flavour options","Rose · Chocolate (+₹150/kg)"),cake);
        assertEquals(Map.of("Cake designs","Rose garden","Add-ons","Name topper","Services","Delivery"),
                details("CAKES","Packages","pack","",fields,albums));
    }

    @Test void resolvesCustomDessertsVariantsAndLiveCountersInPackageOrder(){
        var rows=details("DESSERTS","Packages","p","",
                Map.of("item/Rose barfi","custom-id","v1/Name","Kesar","c1/Name","Chocolate fountain"),
                Map.of("p/Includes",List.of("dish/Kheer","v1","custom-id","live-Kulfi","c1","unknown-id"),
                        "Counters",List.of("c1"),"variants/dish/Rasmalai",List.of("v1")));
        assertEquals("Kheer · Rasmalai (Kesar) · Rose barfi",rows.get("Desserts"));
        assertEquals("Kulfi · Chocolate fountain",rows.get("Live counters"));
        assertEquals(2,rows.size());
    }

    @Test void resolvesFloristQuantitiesAndNamesWhileKeepingExtraSetsSeparate(){
        var fields=Map.of("p/v/Qty","1","p/s/Qty","0.5","r/Name","Varmala","v/Name","Ivory",
                "v/Unit","pair","s/Unit","kg","s/Name","Rose","extra/Description","One doorway");
        var albums=Map.of("p/Items",List.of("s","v"),"Floral products",List.of("r","extra"),
                "r/Variants",List.of("v"),"extra/Flowers",List.of("Jasmine"));
        assertEquals(Map.of("Flowers and arrangements","0.5 kg Rose · 1 pair Varmala (Ivory)"),
                details("FLORISTS","Packages","p","",fields,albums));
        assertEquals(Map.of("Description","One doorway","Flowers","Jasmine"),
                details("FLORISTS","Floral products","extra","",fields,albums));
    }

    @Test void furnitureUsesVariantAndInheritsOnlyApplicableParentProperties(){
        var rows=details("FURNITURE","Catalogue","bed","selected",
                Map.of("bed/Material","Oak","selected/Material","Teak","bed/Dimensions","78 × 60 in",
                        "other/Material","Pine","bed/Code","private-code","bed/Stock","50"),
                Map.of("Gifts",List.of("Gift wrapping")));
        assertEquals(Map.of("Material","Teak","Dimensions","78 × 60 in"),rows);
    }

    @Test void onlySelectedPrintingAndHostingRatesAreShown(){
        var rows=details("PRINTING_SERVICES","Printing services","Posters","",
                Map.of("service/Posters/time","1 day","service/Posters/minimum","5",
                        "service/Invitations/time","3 days","Home delivery","true"),Map.of());
        assertEquals(Map.of("Minimum order","5","Preparation time","1 day"),rows);
        var host=details("EVENT_ANCHORS","Event rates","Wedding","",
                Map.of("event/Wedding/Description","Scripted introductions","event/Wedding/Hours","4.0",
                        "event/Wedding/Extra","900","event/Reception/Description","Games"),Map.of());
        assertEquals(Map.of("Hosting","Scripted introductions","Base duration","4 h",
                "Extra time in quote","2 h × ₹900/h"),host);
    }

    @Test void fireServiceAvailabilityDoesNotPromiseUnquotedProductsOrExposeContacts(){
        var rows=details("FIRECRACKER_SERVICES","Services","s","",
                Map.of("s/Description","Subject to permissions","s/Team","true","s/Phone","hidden",
                        "p/Name","Unrelated product","s/Internal remarks","private"),
                Map.of("Products",List.of("p")));
        assertEquals(Map.of("Description","Subject to permissions","Professional team available","Yes"),rows);
    }
}
