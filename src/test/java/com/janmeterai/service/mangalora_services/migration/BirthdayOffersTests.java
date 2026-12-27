package com.janmeterai.service.mangalora_services.migration;

import com.janmeterai.service.mangalora_services.serviceimpl.EventPlans;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.Request;
import com.janmeterai.service.mangalora_services.serviceimpl.Questionnaires;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class BirthdayOffersTests {
    @Autowired EventPlans plans;
    @Autowired Questionnaires forms;
    @Autowired JdbcTemplate db;

    @Test void defaultBirthdayCanIncludeCakeDecorAndTwoVegetarianMeals(){
        var birthday=forms.list(true).stream().filter(f->f.id().equals("birthday")).findFirst().orElseThrow();
        var request=new Request(birthday.id(),"Birthday","Omerga","MH",LocalDate.of(2038,6,20),
                100,new BigDecimal("100000"),birthday.services(),Map.of("cakes.weight",List.of("1"),
                "caterers.food",List.of("Vegetarian"),"caterers.meals",List.of("Lunch","Dinner")),"");
        var result=plans.generate(request);
        assertFalse(result.options().isEmpty(),result.message());
        for(var option:result.options()){
            var lines=option.items();
            assertEquals(4,lines.size());
            assertTrue(lines.stream().anyMatch(l->l.service().equals("CAKES")));
            assertTrue(lines.stream().anyMatch(l->l.service().equals("DECORATORS") && l.itemId().equals("partyBackdrop")));
            assertTrue(lines.stream().anyMatch(l->l.label().startsWith("Lunch")));
            assertTrue(lines.stream().anyMatch(l->l.itemId().equals("partyDinner")
                    && l.amount().compareTo(new BigDecimal("38500"))==0));
            assertTrue(lines.stream().noneMatch(l->l.label().matches("(?i).*(wedding|reception|sangeet).*")));
            assertTrue(option.total().compareTo(request.budget())<=0);
        }
    }

    @Test void onlyOneSeedStudioAndKitchenGetTheAdditionalOffers(){
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM decorator_profiles WHERE profile_data LIKE '%partyBackdrop/Name%'",Integer.class));
        assertEquals(1,db.queryForObject("SELECT COUNT(*) FROM caterer_profiles WHERE profile_data LIKE '%partyDinner/Name%'",Integer.class));
        assertEquals(1,db.queryForObject("""
                SELECT COUNT(*) FROM decorator_option_links
                WHERE decorator_id=UUID '606af6f9-4858-5bf2-96c0-037b68738448'
                  AND option_group='Event type' AND option_key='birthday'
                """,Integer.class));
    }
}
