package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.serviceimpl.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import static org.junit.jupiter.api.Assertions.*;

/** Run on demand with RUN_PLANNER_OLLAMA=true against local weights and a synthetic H2 city. */
@EnabledIfEnvironmentVariable(named="RUN_PLANNER_OLLAMA",matches="true")
@SpringBootTest(properties="manglora.planner.ollama.enabled=true")
class PlannerOllamaTests {
    @Autowired PlannerAi ai;
    @Autowired Questionnaires forms;
    @Autowired EventPlans planner;

    @Test void birthdayMenusCanIncludeSnacksAndDinner(){
        var event=new PlanOptimizer.Request("birthday","Birthday","Omerga","MH",LocalDate.of(2038,6,20),
                100,BigDecimal.valueOf(50000),List.of("CATERERS"),
                Map.of("caterers.food",List.of("Vegetarian"),"caterers.meals",List.of("Snacks","Dinner")),
                "Serve snacks before dinner",null,null,5);
        var result=planner.generate(event);
        assertTrue(result.aiUsed(),result.message());
        assertEquals(5,result.options().size());
        for(var option:result.options()){
            assertEquals(2,option.items().size());
            assertTrue(option.items().get(0).label().startsWith("Snacks · "));
            assertTrue(option.items().get(1).label().startsWith("Dinner · "));
            assertTrue(option.total().compareTo(event.budget())<=0);
        }
    }

    @Test void modelInterpretsThenBuildsPricedCombinationsFromTheCityCatalogue(){
        var text="Wedding for 200 guests, budget 2 lakh rupees. I need an indoor hall, vegetarian lunch and a photographer.";
        var hints=ai.interpret(new PlannerAi.Brief("wedding",text),forms.list(true));
        assertEquals(200,hints.guests(),hints.toString());
        assertEquals(0,hints.budget().compareTo(new BigDecimal("200000")),hints.toString());
        assertEquals(Set.of("HALL","CATERERS","PHOTOGRAPHER"),new HashSet<>(hints.services()),hints.toString());
        assertEquals(List.of("Vegetarian"),hints.answers().get("caterers.food"),hints.toString());
        assertEquals(List.of("Lunch"),hints.answers().get("caterers.meals"),hints.toString());
        var event=new PlanOptimizer.Request("wedding","Wedding","Omerga","MH",LocalDate.of(2038,6,20),
                hints.guests(),hints.budget(),hints.services(),hints.answers(),text);
        var result=planner.generate(event);
        assertTrue(result.aiUsed(),result.message());
        assertTrue(result.aiCount()>0 && result.aiCount()<=10);
        assertFalse(result.explanation().isBlank());
        assertEquals(10,result.options().size(),result.message());
        assertEquals(10,result.options().stream().map(PlanOptimizer.Option::items).distinct().count());
        for(var item:result.options())assertTrue(item.total().compareTo(hints.budget())<=0);
    }
}
