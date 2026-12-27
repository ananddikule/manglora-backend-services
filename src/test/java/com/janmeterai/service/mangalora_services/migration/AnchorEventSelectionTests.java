package com.janmeterai.service.mangalora_services.migration;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import static org.junit.jupiter.api.Assertions.*;

class AnchorEventSelectionTests {
    private static final String CUSTOMIZED="""
        {"id":"event_anchors","kind":"SERVICE","services":["EVENT_ANCHORS"],"version":8,"active":false,
         "name":"Stage host","questions":[
          {"key":"style","type":"SINGLE","label":"Style","options":["Formal","Casual"]},
          {"key":"hours","type":"NUMBER","label":"Hours per function","priced":true},
          {"key":"event","type":"SINGLE","priced":true,"label":"Hosting schedule",
           "options":["Birthday Party","Annual day","Other"],"required":true}]}
        """;

    @Test void preservesCustomizedQuestionnaireAndUpgradesOnlyOnce(){
        String result=AnchorEventSelection.upgrade(CUSTOMIZED,8);
        var json=JsonMapper.shared();
        String expected=CUSTOMIZED.replace("\"version\":8","\"version\":9")
                .replace("\"event\",\"type\":\"SINGLE\"","\"event\",\"type\":\"MULTI\"");
        assertEquals(json.readTree(expected),json.readTree(result));
        assertNull(AnchorEventSelection.upgrade(result,9));
    }

    @Test void leavesReplacementQuestionnairesWithoutTheOriginalPriceKeyAlone(){
        assertNull(AnchorEventSelection.upgrade(CUSTOMIZED.replace("\"event\"","\"other\""),8));
        assertNull(AnchorEventSelection.upgrade(CUSTOMIZED.replace("\"priced\":true","\"priced\":false"),8));
    }
}
