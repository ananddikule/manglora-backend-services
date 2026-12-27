package com.janmeterai.service.mangalora_services.migration;

import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class SimplePlannerQuestionsTests {
    @Autowired Questionnaires forms;

    @Test void onlyTheThreeStockEstimatesBecomeOptionalAndStayPriced(){
        Map<String,Questionnaires.Question> questions=new HashMap<>();
        for(var form:forms.list(true)){
            for(var question:form.questions())questions.put(form.id()+"."+question.key(),question);
        }
        Map.of("cakes.weight","kg","transportation.km","km","printing_services.quantity","copies")
                .forEach((key,unit)->{
                    var q=questions.get(key);
                    assertEquals("NUMBER",q.type(),key);
                    assertFalse(q.required(),key);
                    assertTrue(q.priced(),key);
                    assertTrue(q.label().contains(unit),key);
                });
        for(String key:new String[]{"transportation.passengers","accommodation.guests","accommodation.nights",
                "printing_services.product","caterers.food","caterers.meals","event_anchors.event"})
            assertTrue(questions.get(key).required(),key);
        assertTrue(questions.get("caterers.diet").label().contains("allergies"));
        assertTrue(questions.get("firecracker_services.venue").label().contains("approved"));
        assertTrue(questions.get("firecracker_services.restrictions").label().contains("rules"));
        var cake=forms.list(true).stream().filter(f->f.id().equals("cakes")).findFirst().orElseThrow();
        assertEquals(2,cake.version());
        assertEquals(3,forms.update(cake.id(),cake).version());
    }

    @Test void onlyUpdatesMatchingStockWordingOnceAndPreservesAdminChoices(){
        String original="""
                {"id":"transportation","name":"My buses","active":false,"version":7,"questions":[
                  {"key":"km","type":"NUMBER","required":true,"priced":true,"label":"Bus distance in km?"},
                  {"key":"passengers","type":"NUMBER","required":true,"priced":true,"label":"How many passengers will travel together?"},
                  {"key":"custom","type":"MULTI","options":["Bus","Car"],"label":"How many passengers will travel together?"}]}
                """;
        String expected=original.replace("\"version\":7","\"version\":8").replaceFirst(
                "How many passengers will travel together","About how many people will travel together");
        String result=SimplePlannerQuestions.upgrade("transportation",original,7);
        var json=JsonMapper.shared();
        assertEquals(json.readTree(expected),json.readTree(result));
        assertNull(SimplePlannerQuestions.upgrade("transportation",result,8));
        assertNull(SimplePlannerQuestions.upgrade("my_form",original.replace("transportation","my_form"),7));
        assertNull(SimplePlannerQuestions.upgrade("transportation",original.replace("NUMBER","TEXT"),7));
    }
}
