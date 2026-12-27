package com.janmeterai.service.mangalora_services.serviceimpl;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class PlannerInventoryTests {
    private static final LocalDate DAY=LocalDate.of(2038,6,20);
    @Autowired PlannerInventory inventory;
    @Autowired PlanOptimizer optimizer;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;

    @Test void birthdayUsesRatesForTheOccasionRatherThanEveryProviderInTheCity(){
        var choices=inventory.available("birthday"," Umarga ","MH",DAY,100);
        assertEquals(choices,inventory.available("birthday","उमरगा","महाराष्ट्र",DAY,100));
        assertTrue(choices.containsAll(List.of("CAKES","DECORATORS","CATERERS","EVENT_ANCHORS")));
        assertTrue(Collections.disjoint(choices,List.of("MEHENDI","BRIDAL_SERVICES","HALL","PHOTOGRAPHER","DJ","TENT")));
        assertTrue(inventory.available("birthday","Another town","MH",DAY,100).isEmpty());
        assertTrue(inventory.available("birthday","Omerga","Karnataka",DAY,100).isEmpty());
    }

    @Test void onlyKnownGuestCountsConstrainInventory(){
        assertTrue(inventory.available("caterers","Omerga","MH",DAY,49).isEmpty());
        assertEquals(List.of("CATERERS"),inventory.available("caterers","Omerga","MH",DAY,50));
        // Neither the overnight group size nor passengers per vehicle is known yet.
        var wedding=inventory.available("wedding","Omerga","",DAY,5000);
        assertTrue(wedding.containsAll(List.of("ACCOMMODATION","TRANSPORTATION","PRINTING_SERVICES")));
        assertFalse(wedding.contains("CATERERS"));
    }

    @Test void blockedDemoProvidersDoNotRemoveOtherDatesOrOtherChoices(){
        UUID link=UUID.randomUUID();
        UUID studio=UUID.fromString("606af6f9-4858-5bf2-96c0-037b68738448");
        db.update("INSERT INTO provider_links(id,service,profile_id) VALUES(?,?,?)",link,"DECORATORS",studio);
        db.update("INSERT INTO provider_blocks(link_id,blocked_day) VALUES(?,?)",link,DAY);
        assertFalse(inventory.available("birthday","Omerga","MH",DAY,100).contains("DECORATORS"));
        assertTrue(inventory.available("wedding","Omerga","MH",DAY,100).contains("DECORATORS"));
        assertTrue(inventory.available("birthday","Omerga","MH",DAY.plusDays(1),100).contains("DECORATORS"));
    }

    @Test void printingNeedsAnyPricedProductForDiscoveryAndEveryChosenProductForComparison(){
        for(UUID id:db.queryForList("SELECT id FROM printing_profiles WHERE demo=TRUE",UUID.class)){
            String raw=db.queryForObject("SELECT profile_data FROM printing_profiles WHERE id=?",String.class,id);
            if(!json.readValue(raw,Data.class).services().contains("Invitation Cards"))continue;
            UUID link=UUID.randomUUID();
            db.update("INSERT INTO provider_links(id,service,profile_id) VALUES(?,?,?)",link,"PRINTING_SERVICES",id);
            db.update("INSERT INTO provider_blocks(link_id,blocked_day) VALUES(?,?)",link,DAY);
        }
        // Shops selling only other products must stay discoverable.
        assertEquals(List.of("PRINTING_SERVICES"),inventory.available("printing_services","Omerga","MH",DAY,100));
        var input=new PlanOptimizer.Request("printing_services","Prints","Omerga","MH",DAY,100,
                BigDecimal.valueOf(10000),List.of("PRINTING_SERVICES"),
                Map.of("printing_services.product",List.of("Banners","Invitation Cards")),"");
        var result=optimizer.generate(input);
        assertTrue(result.options().isEmpty());
        assertEquals(1,result.issues().size());
        assertEquals("UNAVAILABLE",result.issues().get(0).code());
        assertEquals("Invitation Cards",result.issues().get(0).part());
    }

    @Test void venueCalendarBlocksAreAppliedBeforePresentingHall(){
        for(UUID id:db.queryForList("SELECT id FROM hall_profiles WHERE demo=TRUE",UUID.class)){
            String raw=db.queryForObject("SELECT profile_data FROM hall_profiles WHERE id=?",String.class,id);
            var data=json.readValue(raw,Data.class);
            data.albums().put("Availability",List.of("repairs"));
            data.fields().put("repairs/From",DAY.toString());
            data.fields().put("repairs/Status","Maintenance");
            data.fields().put("repairs/Whole venue","true");
            db.update("UPDATE hall_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),id);
        }
        assertTrue(inventory.available("hall","Omerga",null,DAY,200).isEmpty());
        assertEquals(List.of("HALL"),inventory.available("hall","Omerga",null,DAY.plusDays(1),200));
    }

    @Test void invalidRequestsAndInactiveEventsAreNotReportedAsEmptyCities(){
        assertThrows(ResponseStatusException.class,()->inventory.available("wedding"," ","MH",DAY,100));
        assertThrows(ResponseStatusException.class,()->inventory.available("wedding","Omerga","MH",DAY,0));
        assertThrows(ResponseStatusException.class,()->inventory.available("wedding","Omerga","MH",DAY,100001));
        assertThrows(ResponseStatusException.class,()->inventory.available("wedding","Omerga","MH",DAY.minusYears(100),100));
        db.update("UPDATE planner_questionnaires SET definition=REPLACE(definition,'\"active\":true','\"active\":false') WHERE id='birthday'");
        assertThrows(ResponseStatusException.class,()->inventory.available("birthday","Omerga","MH",DAY,100));
    }
}
