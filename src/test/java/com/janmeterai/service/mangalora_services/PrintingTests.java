package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.PrintingProfile;
import com.janmeterai.service.mangalora_services.service.PrintingService;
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
class PrintingTests {
    @Autowired PrintingService service;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;

    @Test void seedHasServiceRates() {
        var studios = service.list().stream().filter(PrintingProfile::demo).toList();
        assertEquals(10, studios.size());
        for (var row : studios) {
            var data = row.data();
            assertEquals("Omerga", data.fields().get("City / village"));
            assertTrue(data.fields().get("Google Maps location").startsWith("https://www.google.com/maps/"));
            assertEquals(6,data.services().size());
            for(String name:data.services())assertNotNull(data.fields().get("service/"+name+"/price"));
        }
    }

    @Test void rejectsNegativePrice() {
        var data = service.list().get(0).data();
        data.fields().put("service/"+data.services().get(0)+"/price","-1");
        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.create(new PrintingProfile(UUID.randomUUID(),null,false,data)));
        assertEquals(400,error.getStatusCode().value());
    }

    @Test void incrementalDirectory() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var url = "/api/printing-services/sync";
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
        System.out.println("Printing JSON bytes full=" + json.writeValueAsBytes(service.list()).length
                + " first=" + json.writeValueAsBytes(first).length + " unchanged=" + json.writeValueAsBytes(empty).length);
    }

    @Test void rolesAndConcurrentChanges() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("admin").roles("ADMIN");
        var owner = user("owner").roles("SUPER_ADMIN");
        String list = "/api/printing-services";
        UUID id = UUID.randomUUID();
        String path = list+"/"+id;
        var data = service.list().get(0).data();
        var draft = new PrintingProfile(id,null,false,data);
        String body = json.writeValueAsString(draft);
        api.perform(get(list)).andExpect(status().isUnauthorized());
        api.perform(get(list).with(user("app").roles("APP_USER"))).andExpect(status().isForbidden());
        api.perform(get(list).with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$[0].data.fields").exists());
        api.perform(post(list).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isCreated());
        api.perform(post(list).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());
        api.perform(get(list+"/options").with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$.Services").isArray());
        api.perform(post(list+"/options").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("group","Unit","label","Per card"))))
                .andExpect(status().is2xxSuccessful()).andExpect(jsonPath("$.label").value("Per card"));
        api.perform(post(list+"/options").with(admin).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("group","Services","label","Business logo"))))
                .andExpect(status().isBadRequest());
        api.perform(get(path).with(admin)).andExpect(status().isOk());
        api.perform(put(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        api.perform(delete(path+"?version=0").with(admin)).andExpect(status().isForbidden());
        data.fields().put("Business name","Updated");
        String change = json.writeValueAsString(new PrintingProfile(id,0L,false,data));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=0").with(owner)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=1").with(owner)).andExpect(status().isNoContent());
        api.perform(get(path).with(owner)).andExpect(status().isNotFound());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test @org.springframework.transaction.annotation.Transactional
    void customService() throws Exception {
        var data=service.list().get(0).data();
        data.services().add("  Foil Print ");
        data.fields().put("service/  Foil Print /price","2500");
        data.albums().put("  Foil Print ",List.of("demo:royal"));
        var saved=service.create(new PrintingProfile(UUID.randomUUID(),null,false,data));
        assertEquals(List.of("demo:royal"),saved.data().albums().get("Foil Print"));
        assertEquals("2500",saved.data().fields().get("service/Foil Print/price"));
        assertEquals(1,db.queryForObject("select count(*) from printing_option_links where printing_id=? and option_key='foil print'",Integer.class,saved.id()));
    }
}
