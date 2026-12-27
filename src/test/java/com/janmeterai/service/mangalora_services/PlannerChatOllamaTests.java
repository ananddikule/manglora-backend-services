package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.serviceimpl.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="RUN_PLANNER_OLLAMA",matches="true")
@SpringBootTest(properties="manglora.planner.ollama.enabled=true")
class PlannerChatOllamaTests {
    @Autowired PlannerAi ai;
    @Autowired Questionnaires forms;

    @Test void localModelReturnsOnlyTheSelectedOccasionsQuestion(){
        var active=forms.list(true);
        var step=new PlannerAi.Turn("birthday","event_anchors.hours",List.of("EVENT_ANCHORS"),100,null,"services");
        var reply=ai.chat(step,active);
        // A cold model can require longer than the interactive timeout to load the weights.
        for(int warm=0;warm<2 && !reply.aiUsed();warm++)reply=ai.chat(step,active);
        assertTrue(reply.aiUsed());
        assertTrue(reply.prompt().contains("birthday party"));
        assertTrue(reply.prompt().contains("hours"));
        assertEquals(1,reply.prompt().chars().filter(c->c=='?').count());
    }
}
