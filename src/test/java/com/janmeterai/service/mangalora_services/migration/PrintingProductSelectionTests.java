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
class PrintingProductSelectionTests {
    @Autowired Questionnaires forms;

    private static final String CUSTOM="""
        {"id":"printing_services","kind":"SERVICE","name":"Stationery","services":["PRINTING_SERVICES"],
         "version":8,"active":false,"questions":[
          {"key":"style","type":"SINGLE","label":"Choose a style","options":["Modern","Classic"]},
          {"key":"quantity","type":"NUMBER","label":"Number of copies","required":true,"priced":true},
          {"key":"product","type":"SINGLE","label":"What shall we print?","required":false,
           "options":["Digital Invitations","Invitation Cards","Banners"],"priced":true}]}
        """;

    @Test void freshDatabaseOffersMultipleProductsAndKeepsOptionalQuantities(){
        var form=forms.list(true).stream().filter(f->f.id().equals("printing_services")).findFirst().orElseThrow();
        var product=form.questions().get(0);
        assertEquals("product",product.key());
        assertEquals("MULTI",product.type());
        assertTrue(product.required());
        assertTrue(product.priced());
        assertEquals(List.of("Invitation Cards","Digital Invitations","Function Posters","Welcome Boards","Banners"),
                product.options());
        var quantity=form.questions().get(1);
        assertEquals("quantity",quantity.key());
        assertFalse(quantity.required());
        assertTrue(quantity.priced());
        assertEquals(3,form.version());
        assertEquals(4,forms.update(form.id(),form).version());
    }

    @Test void upgradesOnlyThePricedProductTypeAndVersionOnce(){
        var json=JsonMapper.shared();
        String result=PrintingProductSelection.upgrade(CUSTOM,8);
        String expected=CUSTOM.replace("\"version\":8","\"version\":9")
                .replace("\"product\",\"type\":\"SINGLE\"","\"product\",\"type\":\"MULTI\"");
        assertEquals(json.readTree(expected),json.readTree(result));
        assertNull(PrintingProductSelection.upgrade(result,9));
    }

    @Test void leavesReplacementFormsAndUnpricedQuestionsAlone(){
        assertNull(PrintingProductSelection.upgrade(CUSTOM.replace("PRINTING_SERVICES","FURNITURE"),8));
        assertNull(PrintingProductSelection.upgrade(CUSTOM.replace("\"product\"","\"other\""),8));
        assertNull(PrintingProductSelection.upgrade(CUSTOM.replace("\"priced\":true","\"priced\":false"),8));
    }
}
