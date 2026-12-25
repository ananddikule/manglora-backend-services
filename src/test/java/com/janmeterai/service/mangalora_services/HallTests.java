package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.HallProfile;
import com.janmeterai.service.mangalora_services.service.HallService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class HallTests {
    @Autowired HallService service;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;

    @Test void seedHasFiveCompletePlansForEveryVenue() {
        var venues = service.list().stream().filter(HallProfile::demo).toList();
        assertEquals(10, venues.size());
        for (var row : venues) {
            var data = row.data();
            assertEquals("Omerga", data.fields().get("City / village"));
            assertTrue(data.fields().get("Google Maps location").startsWith("https://www.google.com/maps/"));
            var packages = data.albums().get("Packages");
            assertEquals(5, packages.size());
            Set<String> types = new HashSet<>();
            for (var pack : packages) {
                types.add(data.fields().get(pack+"/Type"));
                assertTrue(Integer.parseInt(data.fields().get(pack+"/Price")) > Integer.parseInt(data.fields().get(pack+"/Discount")));
                assertFalse(data.albums().get(pack+"/Functions").isEmpty());
                for (var group : List.of("Spaces","Rooms","Furniture","Parking areas","Dining areas","Kitchens","Stages","Technical facilities")) {
                    var included = data.albums().get(pack+"/"+group);
                    assertFalse(included.isEmpty());
                    assertTrue(data.albums().get(group).containsAll(included));
                }
            }
            assertEquals(Set.of("Indoor only","Outdoor only","Indoor + outdoor","Entire venue","Custom combination"), types);
        }
    }

    @Test void incrementalDirectory() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var url = "/api/halls/sync";
        api.perform(post(url).with(user("customer").roles("APP_USER"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        api.perform(post(url).with(user("admin").roles("ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.changed.length()").value(6)).andExpect(jsonPath("$.more").value(true));
        Map<UUID,Long> known = new HashMap<>();
        var first = service.sync(known);
        first.changed().forEach(p -> known.put(p.id(),p.version()));
        var second = service.sync(known);
        assertFalse(second.more());
        second.changed().forEach(p -> known.put(p.id(),p.version()));
        assertEquals(10,known.size());
        var empty = service.sync(known);
        assertTrue(empty.changed().isEmpty());
        assertTrue(empty.removed().isEmpty());
        assertFalse(empty.more());
        UUID stale = first.changed().get(0).id(), deleted = UUID.randomUUID();
        known.put(stale,-1L);
        known.put(deleted,1L);
        api.perform(post(url).with(user("owner").roles("SUPER_ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(known)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.changed.length()").value(1))
                .andExpect(jsonPath("$.changed[0].id").value(stale.toString()))
                .andExpect(jsonPath("$.removed[0]").value(deleted.toString()));
        System.out.println("Hall JSON bytes full=" + json.writeValueAsBytes(service.list()).length
                + " first=" + json.writeValueAsBytes(first).length + " unchanged=" + json.writeValueAsBytes(empty).length);
    }

    @Test void rolesAndConcurrentChanges() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("admin").roles("ADMIN");
        var owner = user("owner").roles("SUPER_ADMIN");
        String list = "/api/halls";
        UUID id = UUID.randomUUID();
        String path = list+"/"+id;
        var data = service.list().get(0).data();
        var draft = new HallProfile(id,null,false,data);
        String body = json.writeValueAsString(draft);
        api.perform(get(list)).andExpect(status().isUnauthorized());
        api.perform(get(list).with(user("app").roles("APP_USER"))).andExpect(status().isForbidden());
        api.perform(get(list).with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].data.fields").exists());
        api.perform(post(list).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        api.perform(post(list).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        api.perform(get(path).with(admin)).andExpect(status().isOk());
        api.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        api.perform(delete(path+"?version=0").with(admin)).andExpect(status().isForbidden());
        data.fields().put("Business name","Updated");
        String change = json.writeValueAsString(new HallProfile(id,0L,false,data));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=0").with(owner)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=1").with(owner)).andExpect(status().isNoContent());
        api.perform(get(path).with(owner)).andExpect(status().isNotFound());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test @org.springframework.transaction.annotation.Transactional
    void optionsAreSharedAndLinked() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin=user("admin").roles("ADMIN");
        String path="/api/halls/options";
        assertEquals(10,db.queryForObject("select count(distinct hall_id) from hall_option_links",Integer.class));
        api.perform(get(path).with(admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$['Venue types'][0]").value("Marriage hall"));
        for(String label:List.of("  Lake   house ","LAKE HOUSE")){
            String body=json.writeValueAsString(Map.of("group","Venue types","label",label));
            api.perform(post(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Lake house"));
            api.perform(post(path).with(user("app").roles("APP_USER")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        api.perform(post(path).with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("group","Status","label","Other")))).andExpect(status().isBadRequest());
        var data=service.list().get(0).data();
        data.albums().put("Venue types",List.of("Lake HOUSE","lake  house"));
        data.albums().put("Custom Comfort",List.of("Child care"));
        data.fields().put("guest/Category","Garden suite");
        var id=UUID.randomUUID();
        var saved=service.create(new HallProfile(id,null,false,data));
        assertEquals(List.of("Lake house"),saved.data().services());
        assertEquals(1,db.queryForObject("select count(*) from hall_option_links where hall_id=? and option_key='garden suite'",Integer.class,id));
        assertEquals(1,db.queryForObject("select count(*) from hall_options where option_key='child care'",Integer.class));
        service.delete(id,saved.version());
        assertEquals(0,db.queryForObject("select count(*) from hall_option_links where hall_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("select count(*) from hall_options where option_key='lake house'",Integer.class));
    }
}
