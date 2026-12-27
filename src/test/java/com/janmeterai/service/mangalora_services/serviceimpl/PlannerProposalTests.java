package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.PlanOptimizer.*;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.http.HttpStatus.CONFLICT;

@SpringBootTest
@Transactional
class PlannerProposalTests {
    @Autowired UserRepository users;
    @Autowired ObjectMapper json;
    @Autowired Questionnaires forms;
    @Autowired JdbcTemplate db;
    @Autowired PlanOptimizer optimizer;

    private Request anchor(String occasion){
        return new Request("custom","My plan","Omerga","MH",LocalDate.of(2038,6,20),100,
                new BigDecimal("50000"),List.of("EVENT_ANCHORS"),Map.of(
                        "event_anchors.event",List.of("Other Events"),"event_anchors.hours",List.of("2")),"",null,occasion,1);
    }

    @Test void saveAndCartRecheckTheProposedItemsWithoutRepeatingInference(){
        var user=users.saveAndFlush(new UserEntity("Planner AI","planneraicount","planneraicount@example.invalid",
                "0000030424","unused",UserRole.APP_USER)).getId();
        var model=new PlannerAi(json,"http://127.0.0.1","test",true){
            int calls;
            @Override List<List<Line>> compose(Request request,List<Questionnaires.Form> active,Market market){
                calls++;
                // Select the second real Omerga rate, outside the one-result price ranking.
                return List.of(List.of(market.groups().get(0).get(1)));
            }
        };
        var plans=new EventPlans(db,json,forms,optimizer,model);
        var request=anchor("College Festival");
        var result=plans.generate(request);
        assertEquals(1,result.aiCount());
        assertEquals(1,result.options().size());
        var option=result.options().get(0);
        var fallback=optimizer.generate(request).options();
        assertEquals(1,fallback.size());
        assertTrue(option.total().compareTo(fallback.get(0).total())>0);

        var wrongOccasion=new EventPlans.Selection(anchor("Family Gathering"),option,false);
        assertEquals(CONFLICT,assertThrows(ResponseStatusException.class,
                ()->plans.store(user,wrongOccasion)).getStatusCode());
        assertTrue(plans.list(user,false).isEmpty());

        var saved=plans.store(user,new EventPlans.Selection(request,option,false));
        assertEquals(option,saved.option());
        var add=new EventPlans.Flags(true,true);
        plans.change(user,saved.id(),add);
        assertEquals(List.of(option),plans.list(user,true).stream().map(EventPlans.Plan::option).toList());
        plans.change(user,saved.id(),new EventPlans.Flags(true,false));
        assertEquals(0,plans.cartCount(user));

        var id=option.items().get(0).id();
        var profile=json.readValue(db.queryForObject("SELECT profile_data FROM anchor_profiles WHERE id=?",
                String.class,id),Data.class);
        profile.fields().put("event/College Festival/Price","11111");
        assertEquals(1,db.update("UPDATE anchor_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(profile),id));
        assertEquals(CONFLICT,assertThrows(ResponseStatusException.class,
                ()->plans.change(user,saved.id(),add)).getStatusCode());
        assertEquals(0,plans.cartCount(user));
        assertEquals(1,model.calls);
    }
}
