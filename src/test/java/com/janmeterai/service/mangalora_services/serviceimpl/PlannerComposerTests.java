package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.Form;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService.Key;
import org.junit.jupiter.api.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class PlannerComposerTests {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final UUID PROVIDER=UUID.randomUUID();
    private static final List<String> SERVICES=List.of("HALL","CATERERS");
    private static final List<Form> FORMS=List.of(
            new Form("custom","FUNCTION","Other function",SERVICES,List.of(),true,1));
    private static final Request EVENT=new Request("custom","Private title","Private city","MH",
            LocalDate.of(2038,6,20),100,BigDecimal.valueOf(5000),SERVICES,Map.of("custom.priority",List.of("Food")),
            "Vegetarian lunch",new EventPin(17.818,76.642,"Private address"),"College Festival");

    private final AtomicInteger calls=new AtomicInteger();
    private HttpServer server;
    private PlannerAi ai;
    private volatile JsonNode sent;
    private volatile String prediction;

    @BeforeEach void start()throws IOException{
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/chat",exchange->{
            calls.incrementAndGet();
            sent=JSON.readTree(exchange.getRequestBody().readAllBytes());
            byte[] body=JSON.writeValueAsBytes(Map.of("message",Map.of("content",prediction)));
            exchange.sendResponseHeaders(200,body.length);
            try(var out=exchange.getResponseBody()){out.write(body);}
        });
        server.start();
        ai=new PlannerAi(JSON,"http://127.0.0.1:"+server.getAddress().getPort(),"test",true);
    }

    @AfterEach void stop(){server.stop(0);}

    private Market market(){
        var meals=new ArrayList<Line>();
        var sources=new ArrayList<Source>();
        var hall=new Line("HALL",PROVIDER,"Private provider","Spaces","Private SKU","",
                "Main hall",BigDecimal.ONE,"event",BigDecimal.valueOf(900),120);
        sources.add(new Source(new Key("HALL",PROVIDER),false,4.8,10,120,List.of("Hall, 200 seats")));
        for(int i=0;i<20;i++){
            UUID id=UUID.randomUUID();
            meals.add(new Line("CATERERS",id,"Private caterer","Menus","Private menu "+i,"",
                    "Lunch "+i,BigDecimal.valueOf(100),"plates",BigDecimal.valueOf(i==19?4999:100+i),null));
            sources.add(new Source(new Key("CATERERS",id),false,4,15,null,List.of("Lunch "+i)));
        }
        sources.add(new Source(new Key("HALL",UUID.randomUUID()),true,4.5,11,null,List.of("Outdoor lawn on request")));
        return new Market(List.of("HALL","CATERERS · Lunch"),List.of(List.of(hall),meals),sources,null);
    }

    @Test void sendsAllPublicChoicesAndAcceptsACombinationOutsideTheOldShortlist(){
        var data=market();
        prediction="""
                {"plans":[[0,15],[0,2],[0,19]]}
                """;
        var result=ai.compose(EVENT,FORMS,data);
        assertEquals(2,result.size());
        assertEquals("Lunch 15",result.get(0).get(1).label());
        assertEquals("Lunch 2",result.get(1).get(1).label());
        assertTrue(data.fallback(EVENT).options().stream().noneMatch(o->o.items().equals(result.get(0))));
        assertEquals(1,calls.get());
        var input=JSON.readTree(sent.path("messages").get(1).path("content").asString());
        assertEquals("College Festival",input.path("event").asString());
        assertEquals(10,input.path("planCount").intValue());
        assertTrue(input.path("options").isMissingNode());
        assertEquals(22,input.path("catalogue").size());
        assertTrue(input.path("catalogue").toString().contains("Outdoor lawn on request"));
        assertTrue(input.path("catalogue").toString().contains("blocked"));
        assertEquals(20,input.path("choices").get(1).size());
        for(String secret:List.of("Private",PROVIDER.toString(),"17.818","76.642"))
            assertFalse(sent.toString().contains(secret));
    }

    @Test void rejectsUnknownReferencesPartialOrOverBudgetPlansAndInjectedPrices(){
        var data=market();
        for(String invalid:List.of("[0,20]","[0,-1]","[0,1.5]","[0,true]","[0,19]","[1,0]","[0]","[0,1,2]","[0,\"1\"]")){
            prediction="{\"plans\":["+invalid+"]}";
            assertTrue(ai.compose(EVENT,FORMS,data).isEmpty(),invalid);
        }
        for(String invalid:List.of("{\"plans\":[[0,2]],\"price\":1}","{}","invalid")){
            prediction=invalid;
            assertTrue(ai.compose(EVENT,FORMS,data).isEmpty(),invalid);
        }
    }

    @Test void nextPageAsksForFiveMoreAndMapsOnlyAnonymousReferences(){
        var data=market();
        var event=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,EVENT.budget(),
                SERVICES,Map.of(),"",null,"Conference",5);
        prediction="{\"plans\":[[0,6],[0,4],[0,8],[0,0],[0,1]]}";
        var first=ai.compose(event,FORMS,data,List.of());
        prediction="{\"plans\":[[0,2],[0,3],[0,5],[0,7],[0,9]]}";
        var second=ai.compose(event,FORMS,data,first);
        assertEquals(5,first.size());
        assertEquals(5,second.size());
        assertTrue(Collections.disjoint(first,second));
        assertEquals(2,calls.get());
        var input=JSON.readTree(sent.path("messages").get(1).path("content").asString());
        assertEquals(5,input.path("planCount").intValue());
        assertEquals("[[0,6],[0,4],[0,8],[0,0],[0,1]]",input.path("prior").toString());
        assertFalse(input.toString().contains("Private"));
    }

    @Test void duplicateRepliesIncludingRepricedItemsAreExcludedDuringDiversification(){
        var data=market();
        var event=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,EVENT.budget(),
                SERVICES,Map.of(),"",null,"Conference",2);
        var old=data.groups().get(1).get(0);
        var repriced=new Line(old.service(),old.id(),old.provider(),old.group(),old.itemId(),old.variantId(),
                old.label(),old.quantity(),old.unit(),BigDecimal.TEN,old.distanceMetres());
        var first=List.of(List.of(data.groups().get(0).get(0),repriced));
        var composer=new PlannerComposer(JSON,(system,input,schema,tokens,timeout)->{
            var payload=JSON.valueToTree(input);
            if(payload.has("fixedChoices")){
                assertEquals("[2]",payload.path("fixedChoices").toString());
                return JSON.readTree("{\"plans\":[[0]]}");
            }
            assertEquals("[[0,0]]",payload.path("prior").toString());
            return JSON.readTree("{\"plans\":[[0,0],[0,1]]}");
        });
        var result=composer.compose(event,FORMS.get(0),data,first);
        assertEquals(List.of("Lunch 1","Lunch 2"),result.stream().map(row->row.get(1).label()).toList());
    }

    @Test void reviewsEveryPageBeforeComposingARequestedNumberOfPlans(){
        var data=market();
        var sources=new ArrayList<>(data.sources());
        for(int i=0;i<120;i++)sources.add(new Source(new Key("HALL",UUID.randomUUID()),true,
                4.0,2,null,List.of("Catalogue entry "+i+" "+"A".repeat(400))));
        var large=new Market(data.requirements(),data.groups(),sources,null);
        List<String> pages=new ArrayList<>();
        var composer=new PlannerComposer(JSON,(system,input,schema,tokens,timeout)->{
            var payload=JSON.valueToTree(input);
            if(payload.has("choices")){
                assertEquals(2,payload.get("planCount").intValue());
                return JSON.readTree("{\"plans\":[[0,0],[0,1]]}");
            }
            pages.add(payload.toString());
            return JSON.readTree("{\"vendors\":[0]}");
        });
        var event=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,EVENT.budget(),
                SERVICES,Map.of(),"",null,"Conference",2);
        assertEquals(2,composer.compose(event,FORMS.get(0),large).size());
        assertTrue(pages.size()>1);
        for(int i=0;i<120;i++)assertTrue(String.join("",pages).contains("Catalogue entry "+i+" "));
    }

    @Test void sharedTermsKeepDifferentPricesAlignedWithTheirVendors(){
        List<Source> entries=new ArrayList<>();
        for(int price:List.of(350,450,525)){
            entries.add(new Source(new Key("CATERERS",UUID.randomUUID()),false,4,7,200,
                    List.of("Services: Vegetarian","Lunch: ₹"+price+" /plate minGuests=50")));
        }
        var table=CatalogueTable.rows(entries);
        assertTrue(table.stream().anyMatch(row->row.text().equals("V0,1,2 Lunch: ₹[350,450,525] /plate minGuests=50")));
    }

    @Test void identicalPagesReuseOnlyCatalogueReviewsAndChangesTriggerNewReviews(){
        var data=market();
        var sources=new ArrayList<>(data.sources());
        for(int i=0;i<30;i++)sources.add(new Source(new Key("HALL",UUID.randomUUID()),false,
                4,5,120,List.of("Town venue "+i+" "+"x".repeat(320))));
        var large=new Market(data.requirements(),data.groups(),sources,null);
        var cache=new PlannerComposer.ReviewCache();
        var reviews=new AtomicInteger();
        var proposals=new AtomicInteger();
        PlannerComposer.Model model=(system,input,schema,tokens,timeout)->{
            var payload=JSON.valueToTree(input);
            if(payload.has("choices")){
                int choice=proposals.getAndIncrement();
                return JSON.readTree("{\"plans\":[[0,"+choice+"]]}");
            }
            reviews.incrementAndGet();
            int vendor=payload.path("vendorsByService").properties().iterator().next().getValue().get(0).intValue();
            return JSON.readTree("{\"vendors\":["+vendor+"]}");
        };
        var first=new PlannerComposer(JSON,model,cache).compose(EVENT,FORMS.get(0),large);
        int initial=reviews.get();
        assertTrue(initial>1);
        var second=new PlannerComposer(JSON,model,cache).compose(EVENT,FORMS.get(0),large,first);
        assertEquals(initial,reviews.get());
        assertEquals(2,proposals.get());
        assertTrue(Collections.disjoint(first,second));
        var changed=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,BigDecimal.valueOf(6000),
                SERVICES,Map.of(),"",null,"Conference",5);
        new PlannerComposer(JSON,model,cache).compose(changed,FORMS.get(0),large);
        assertEquals(initial*2,reviews.get());
    }

    @Test void partialTimeoutRetainsValidRowsAndNeverRepeatsAPlan(){
        var event=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,EVENT.budget(),
                SERVICES,Map.of(),"",null,"Conference",20);
        var composer=new PlannerComposer(JSON,(system,input,schema,tokens,timeout)->{
            var payload=JSON.valueToTree(input);
            if(payload.has("batch")){
                assertEquals(5,payload.path("planCount").intValue());
                assertEquals(2,payload.path("prior").size());
                throw new org.springframework.web.server.ResponseStatusException(
                        org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE);
            }
            assertEquals(15,payload.path("planCount").intValue());
            return JSON.readTree("{\"plans\":[[0,3],[0,5],[0,3]]}");
        });
        assertEquals(2,composer.compose(event,FORMS.get(0),market()).size());
    }

    @Test void modelCompletesRepeatedPlansAroundUnusedProvidersAndRechecksEveryReference(){
        var event=new Request("custom","Celebration","Omerga","MH",EVENT.date(),100,EVENT.budget(),
                SERVICES,Map.of(),"",null,"Conference",4);
        var composer=new PlannerComposer(JSON,(system,input,schema,tokens,timeout)->{
            var payload=JSON.valueToTree(input);
            if(!payload.has("fixedChoices"))return JSON.readTree("{\"plans\":[[0,0],[0,0],[0,0],[0,0]]}");
            assertEquals("CATERERS · Lunch",payload.path("fixedService").asString());
            assertEquals("[1,2,3]",payload.path("fixedChoices").toString());
            return JSON.readTree("{\"plans\":[[0],[0],[99]]}");
        });
        var result=composer.compose(event,FORMS.get(0),market());
        assertEquals(List.of("Lunch 0","Lunch 1","Lunch 2"),result.stream().map(row->row.get(1).label()).toList());
    }
}
