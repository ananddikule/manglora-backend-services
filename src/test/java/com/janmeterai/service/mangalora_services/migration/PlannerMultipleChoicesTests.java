package com.janmeterai.service.mangalora_services.migration;

import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class PlannerMultipleChoicesTests {
    @Autowired Questionnaires forms;

    @Test void upgradesAllCompatibleStockQuestionsAndKeepsExclusiveChoices(){
        var changed=Set.of("hall.setting","photographer.delivery","caterers.food","tent.type","makeup_artist.style",
                "wedding.style","anniversary.style","custom.style","corporate.event","naming_ceremony.ceremony",
                "reception.format");
        var questions=new HashMap<String,Questionnaires.Question>();
        for(var form:forms.list(true)){
            for(var q:form.questions()){
                String key=form.id()+"."+q.key();
                questions.put(key,q);
                if(changed.contains(key)){
                    assertEquals(3,form.version(),key);
                    assertEquals(4,forms.update(form.id(),form).version(),key);
                }
            }
        }
        for(String key:changed)assertEquals("MULTI",questions.get(key).type(),key);
        for(String key:List.of("firecracker_services.venue","florists.extras","birthday.age"))
            assertEquals("SINGLE",questions.get(key).type(),key);
        var hall=questions.get("hall.setting");
        assertTrue(hall.priced());
        assertFalse(hall.required());
        assertEquals("Which spaces would you like at the venue?",hall.label());
        assertEquals(List.of("Indoor","Outdoor","Indoor + outdoor","No preference"),hall.options());
        var food=questions.get("caterers.food");
        assertTrue(food.priced());
        assertTrue(food.required());
        assertEquals("Which food options should be available to your guests?",food.label());
        assertEquals(List.of("Vegetarian","Non-vegetarian","Jain","No preference"),food.options());
        var delivery=questions.get("photographer.delivery");
        assertEquals("What would you like to receive?",delivery.label());
        assertEquals(List.of("Digital gallery","Printed album","Both"),delivery.options());
    }

    private static final String CUSTOM="""
        {"id":"tent","kind":"SERVICE","name":"Covered areas","services":["TENT"],"active":false,"version":7,
        "questions":[{"key":"type","label":"Your shelters?","required":true,"type":"SINGLE",
        "options":["Covered dining","Tent","Sun shade"]},
        {"key":"other","label":"Another question","type":"SINGLE","options":["Yes","No"]}]}
        """;

    @Test void preservesCustomLabelsAndOptionsAndOnlyChangesOnce(){
        var json=JsonMapper.shared();
        String result=PlannerMultipleChoices.upgrade("tent",CUSTOM,7);
        String expected=CUSTOM.replace("\"version\":7","\"version\":8").replaceFirst("SINGLE","MULTI");
        assertEquals(json.readTree(expected),json.readTree(result));
        assertNull(PlannerMultipleChoices.upgrade("tent",result,8));
    }

    @Test void skipsUnrelatedAdminQuestionsEvenWhenAKeyIsReused(){
        assertNull(PlannerMultipleChoices.upgrade("tent",CUSTOM.replace("SERVICE","FUNCTION"),7));
        assertNull(PlannerMultipleChoices.upgrade("tent",CUSTOM.replace("TENT","CATERERS"),7));
        assertNull(PlannerMultipleChoices.upgrade("tent",CUSTOM.replace("Covered dining","Casual").replace("Tent","Formal"),7));
        assertNull(PlannerMultipleChoices.upgrade("party",CUSTOM.replace("\"tent\"","\"party\""),7));
    }
}
