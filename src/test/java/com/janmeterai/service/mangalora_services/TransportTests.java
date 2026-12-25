package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.TransportProfile;
import com.janmeterai.service.mangalora_services.service.TransportService;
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
class TransportTests {
    @Autowired TransportService service;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;

    @Test void seedHasFiveCompletePlansForEveryStudio() {
        var studios = service.list().stream().filter(TransportProfile::demo).toList();
        assertEquals(10, studios.size());
        for (var row : studios) {
            var data = row.data();
            assertEquals("Omerga", data.fields().get("City / village"));
            assertTrue(data.fields().get("Google Maps location").startsWith("https://www.google.com/maps/"));
            var packages = data.albums().get("Packages");
            assertEquals(5, packages.size());
            assertEquals(5,data.albums().get("Vehicle models").size());
            assertEquals("300",data.fields().get("p0/m1/Km"));
            for(String pack:packages)assertFalse(data.albums().get(pack+"/Vehicle models").isEmpty());
        }
    }

    @Test void rejectsMissingServiceReferences() {
        var data = service.list().get(0).data();
        data.albums().get(data.albums().get("Packages").get(0)+"/Vehicle models").add("missing");
        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.create(new TransportProfile(UUID.randomUUID(),null,false,data)));
        assertEquals(400,error.getStatusCode().value());
    }

    @Test void incrementalDirectory() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var url = "/api/transportation/sync";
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
        System.out.println("Transport JSON bytes full=" + json.writeValueAsBytes(service.list()).length
                + " first=" + json.writeValueAsBytes(first).length + " unchanged=" + json.writeValueAsBytes(empty).length);
    }

    @Test void rolesAndConcurrentChanges() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("admin").roles("ADMIN");
        var owner = user("owner").roles("SUPER_ADMIN");
        String list = "/api/transportation";
        UUID id = UUID.randomUUID();
        String path = list+"/"+id;
        var data = service.list().get(0).data();
        var draft = new TransportProfile(id,null,false,data);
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
        String change = json.writeValueAsString(new TransportProfile(id,0L,false,data));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version").value(1));
        api.perform(put(path).with(owner).contentType(MediaType.APPLICATION_JSON).content(change)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=0").with(owner)).andExpect(status().isConflict());
        api.perform(delete(path+"?version=1").with(owner)).andExpect(status().isNoContent());
        api.perform(get(path).with(owner)).andExpect(status().isNotFound());
    }

    @Autowired org.springframework.jdbc.core.JdbcTemplate db;

    @Test @org.springframework.transaction.annotation.Transactional
    void catalogLinksServicesAndPackages() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String path="/api/transportation/options";
        var admin=user("admin").roles("ADMIN");
        assertEquals(10,db.queryForObject("select count(distinct transport_id) from transport_option_links",Integer.class));
        api.perform(get(path).with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$['Wedding extras'][0]").value("Bridal car"));
        for(String label:List.of("  Bridal   ribbon ","BRIDAL RIBBON")){
            var body=json.writeValueAsString(Map.of("group","Wedding extras","label",label));
            api.perform(post(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Bridal ribbon"));
            api.perform(post(path).with(user("client").roles("APP_USER")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        var data=service.list().get(0).data();
        data.albums().get("Wedding extras").add("bridal ribbon");
        data.albums().put("custom/Services",List.of("Guest shuttle"));
        data.albums().get("Services").add("Guest shuttle");
        var id=UUID.randomUUID();
        var saved=service.create(new TransportProfile(id,null,false,data));
        assertTrue(saved.data().albums().get("Wedding extras").contains("Bridal ribbon"));
        assertEquals(1,db.queryForObject("select count(*) from transport_option_links where transport_id=? and option_key='guest shuttle'",Integer.class,id));
        service.delete(id,saved.version());
        assertEquals(0,db.queryForObject("select count(*) from transport_option_links where transport_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("select count(*) from transport_options where option_key='bridal ribbon'",Integer.class));
    }

    @Test void rejectsInvalidPricingAndPackageCounts(){
        for(String field:List.of("p0/Price","m0/Rate","u0/Rate","p0/m1/Qty","m0/Seats","p0/m1/Km","p0/m1/Extra")){
            var data=service.list().get(0).data();
            data.fields().put(field,"0");
            var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    ()->service.create(new TransportProfile(UUID.randomUUID(),null,false,data)));
            assertEquals(400,error.getStatusCode().value());
        }
    }

    @Test void rejectsExcessQuantitiesAndInvalidRates(){
        for(String field:List.of("p0/m1/Qty","m0/Rate","p0/Discount")){
            var data=service.list().get(0).data();
            data.fields().put(field,field.endsWith("Qty")?"10000":"invalid");
            var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->service.create(new TransportProfile(UUID.randomUUID(),null,false,data)));
            assertEquals(400,error.getStatusCode().value());
        }
    }
}
