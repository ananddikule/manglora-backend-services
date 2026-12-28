package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.serviceimpl.PlannerAi.*;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires.*;
import com.sun.net.httpserver.HttpServer;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class PlannerChatTests {
    private static final ObjectMapper JSON=new ObjectMapper();
    private static final List<String> ANCHORS=List.of("EVENT_ANCHORS");
    private static final List<Form> FORMS=List.of(
        new Form("birthday","FUNCTION","Birthday",ANCHORS,List.of(),true,1),
        new Form("wedding","FUNCTION","Wedding",ANCHORS,List.of(),true,1),
        new Form("event_anchors","SERVICE","Event anchors",ANCHORS,List.of(
            new Question("event","Which events need an anchor?","MULTI",true,List.of("Birthday Party","Wedding","Haldi"),true),
            new Question("hours","How many hours should the anchor host each event?","NUMBER",false,List.of(),true)),true,2),
        new Form("bridal","SERVICE","Bridal services",List.of("BRIDAL_SERVICES"),List.of(),true,1));

    private Turn birthday(String step){
        return new Turn("birthday",step,ANCHORS,1286,new BigDecimal("284650.50"),"guests");
    }

    @Test void chipsAndServiceFormFollowTheCurrentEventOnly(){
        var location=PlannerChatPrompt.forTurn(birthday("place"),FORMS);
        assertTrue(location.render("Where would you like to celebrate your birthday?",birthday("place")).contains("map"));
        var hours=PlannerChatPrompt.forTurn(birthday("event_anchors.hours"),FORMS);
        assertTrue(hours.render("How many hours should the anchor host your birthday party?",birthday("event_anchors.hours")).contains("hours"));
        assertEquals("",hours.render("How much time for your party?",birthday("event_anchors.hours")));
        var wedding=new Turn("wedding","event_anchors.event",ANCHORS,0,null,"services");
        var events=PlannerChatPrompt.forTurn(wedding,FORMS);
        assertEquals("Let’s talk about event anchors. Which events need an anchor? Select one or more.",
                events.render("Let’s talk about event anchors.",wedding));
        assertEquals("",events.render("We reserved event anchors.",wedding));
        var review=PlannerChatPrompt.forTurn(birthday("review"),FORMS);
        assertTrue(review.render("Shall I compare plans now?",birthday("review")).contains("1286 guests · ₹2,84,650.5"));
    }

    @Test void onlyAsksForTheTotalBudgetAndIntroducesEachServiceOnce(){
        var budget=PlannerChatPrompt.forTurn(birthday("budget"),FORMS);
        assertTrue(budget.render("What is your total budget?",birthday("budget")).contains("total budget"));
        assertEquals("",budget.render("What is your budget per guest?",birthday("budget")));
        var second=new Turn("wedding","event_anchors.hours",ANCHORS,50,null,"event_anchors.event");
        var ai=new PlannerAi(JSON,"http://127.0.0.1:1","test",false);
        assertEquals(new Reply("How many hours should the anchor host each event?",false),ai.chat(second,FORMS));
    }

    @Test void rejectsOtherOccasionsMultiplePromptsUnrelatedSubjectsAndPromises(){
        var guests=PlannerChatPrompt.forTurn(birthday("guests"),FORMS);
        for(String bad:List.of("How many guests are attending your wedding?","How many guests? Which date?",
                "What's your phone number for guests?","Which date would you like?",
                "Are you happy with the guaranteed seating for all guests?",
                "Would you like me to book catering for fifty guests?",
                "Which guests paid the fee?","How many guests at ₹300 each?","Where are your guests going?",
                "Where should the guests meet and when?","How many guests?"+"x".repeat(180))){
            assertEquals("",guests.render(bad,birthday("guests")),bad);
        }
    }

    @Test void invalidOrOutOfScopeRequestsNeverRunInference(){
        var ai=new PlannerAi(JSON,"http://127.0.0.1:1","test",false);
        for(Turn invalid:List.of(
            birthday("invented.key"),
            new Turn("birthday","services",List.of("BRIDAL_SERVICES"),0,null,""),
            new Turn("birthday","event_anchors.hours",List.of(),0,null,""),
            new Turn("birthday","date",ANCHORS,100001,null,null),
            new Turn("birthday","review",ANCHORS,1,BigDecimal.valueOf(-1),null),
            new Turn("birthday","address text for model",ANCHORS,0,null,null))){
            assertThrows(ResponseStatusException.class,()->ai.chat(invalid,FORMS));
        }
        assertEquals(new Reply("",false),ai.chat(birthday("budget"),FORMS));
    }

    @Test void sendsApprovedContextToOllamaAndRejectsInjectedReplies()throws Exception{
        var request=new AtomicReference<String>();
        var injection=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/api/chat",exchange->{
            byte[] input=exchange.getRequestBody().readAllBytes();
            var data=JSON.readTree(input);
            request.set(JSON.readTree(data.path("messages").get(1).path("content").asString()).toString());
            String completion=injection.get();
            if(data.path("format").path("properties").path("question").has("enum"))completion="incorrect schema";
            byte[] bytes=JSON.writeValueAsBytes(Map.of("message",Map.of("content",completion)));
            exchange.sendResponseHeaders(200,bytes.length);
            try(var body=exchange.getResponseBody()){body.write(bytes);}
        });
        server.start();
        try{
            // This checks the request and reply contract, independent of CI scheduling delays.
            var stubTimeout=Duration.ofSeconds(30);
            var ai=new PlannerAi(JSON,"http://127.0.0.1:"+server.getAddress().getPort(),"test",true,
                    stubTimeout,stubTimeout);
            String novel="How many guests should we make room for at your birthday party?";
            injection.set(JSON.writeValueAsString(Map.of("question",novel)));
            assertEquals(new Reply(novel,true),ai.chat(birthday("guests"),FORMS));
            injection.set(JSON.writeValueAsString(Map.of("question","Would you like to compare birthday plans now?")));
            var review=ai.chat(birthday("review"),FORMS);
            assertTrue(review.aiUsed());
            assertTrue(review.prompt().contains("birthday"));
            assertTrue(request.get().contains("guests"));
            assertFalse(request.get().contains("1286"));
            assertFalse(request.get().contains("284650"));
            assertFalse(request.get().contains("Wedding"));
            assertFalse(request.get().contains("Bridal"));
            injection.set(JSON.writeValueAsString(Map.of("question","Which occasion can I help you plan today?")));
            var start=ai.chat(new Turn("","start",List.of(),0,null,"secret location"),FORMS);
            assertTrue(start.aiUsed());
            assertTrue(start.prompt().contains("Manglora"));
            assertFalse(request.get().contains("secret location"));
            injection.set("{\"question\":\"Your wedding is booked for ₹500!\"}");
            assertEquals(new Reply("",false),ai.chat(birthday("date"),FORMS));
            injection.set("invalid json");
            assertEquals(new Reply("",false),ai.chat(birthday("date"),FORMS));
        }finally{server.stop(0);}
    }
}
