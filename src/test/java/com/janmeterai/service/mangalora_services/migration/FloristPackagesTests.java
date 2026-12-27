package com.janmeterai.service.mangalora_services.migration;

import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class FloristPackagesTests {
    @Autowired Questionnaires forms;

    private static final String COUNT="""
        {"key":"quantity","type":"NUMBER","label":"How many sets?","required":true,"priced":true,"options":[]}""";
    private static final String EXTRAS="""
        {"key":"extras","type":"SINGLE","required":false,"priced":true,
         "label":"Would you like extra flower sets or just the flowers included in the package?",
         "options":["Use package flowers","Add extra flower sets"]}""";
    private static final String CUSTOM="""
        {"id":"florists","kind":"SERVICE","name":"Bloom studio","services":["FLORISTS"],"version":8,"active":false,
         "questions":[{"key":"style","type":"SINGLE","label":"Theme","options":["Modern","Classic"]},
         %s,{"key":"flowers","type":"TEXT","label":"Preferred blooms","required":true,"options":[]}]}
        """.formatted(COUNT);

    @Test void freshDatabaseHasEditablePreferencesAndNoCount(){
        var form=forms.list(true).stream().filter(f->f.id().equals("florists")).findFirst().orElseThrow();
        assertEquals(2,form.questions().size());
        var extras=form.questions().get(0);
        assertEquals("extras",extras.key());
        assertEquals("SINGLE",extras.type());
        assertTrue(extras.priced());
        assertFalse(extras.required());
        assertEquals(List.of("Use package flowers","Add extra flower sets"),extras.options());
        assertEquals("flowers",form.questions().get(1).key());
        assertFalse(form.questions().get(1).required());
        assertEquals(2,form.version());
        assertEquals(3,forms.update(form.id(),form).version());
    }

    @Test void preservesCustomPromptsOrderAndSettingsAndAppliesOnlyOnce(){
        var json=JsonMapper.shared();
        String result=FloristPackages.upgrade(CUSTOM,8);
        String expected=CUSTOM.replace(COUNT,EXTRAS).replace("\"version\":8","\"version\":9");
        assertEquals(json.readTree(expected),json.readTree(result));
        assertNull(FloristPackages.upgrade(result,9));
        assertNull(FloristPackages.upgrade(CUSTOM.replace("FLORISTS","FURNITURE"),8));
        assertNull(FloristPackages.upgrade(CUSTOM.replace("\"priced\":true","\"priced\":false"),8));
        assertNull(FloristPackages.upgrade(CUSTOM.replace("\"style\"","\"extras\""),8));
    }

    @Test void quantityOnlyFormGetsOnlyOneOptionalChoice(){
        String single=CUSTOM.substring(0,CUSTOM.indexOf("\"questions\""))+"\"questions\":["+COUNT+"]}";
        var questions=JsonMapper.shared().readTree(FloristPackages.upgrade(single,8)).path("questions");
        assertEquals(1,questions.size());
        assertEquals(JsonMapper.shared().readTree(EXTRAS),questions.path(0));
    }
}
