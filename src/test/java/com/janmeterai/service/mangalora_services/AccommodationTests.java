package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.AccommodationProfile;
import com.janmeterai.service.mangalora_services.service.AccommodationService;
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
class AccommodationTests {
    @Autowired AccommodationService service;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;

    @Test void seedHasFiveCompletePlansForEveryStudio() {
        var studios = service.list().stream().filter(AccommodationProfile::demo).toList();
        assertEquals(10, studios.size());
        for (var row : studios) {
            var data = row.data();
            assertEquals("Omerga", data.fields().get("City / village"));
            assertTrue(data.fields().get("Google Maps location").startsWith("https://www.google.com/maps/"));
            var packages = data.albums().get("Packages");
            assertEquals(5, packages.size());
            assertEquals(5,data.albums().get("Rooms").size());
            assertEquals("4",data.fields().get("p0/Count"));
            for(String pack:packages)assertFalse(data.albums().get(pack+"/Rooms").isEmpty());
        }
    }

    @Test void rejectsMissingServiceReferences() {
        var data = service.list().get(0).data();
        data.albums().get(data.albums().get("Packages").get(0)+"/Rooms").add("missing");
        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.create(new AccommodationProfile(UUID.randomUUID(),null,false,data)));
        assertEquals(400,error.getStatusCode().value());
    }

    @Test void incrementalDirectory() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var url = "/api/accommodation/sync";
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
        System.out.println("Accommodation JSON bytes full=" + json.writeValueAsBytes(service.list()).length
                + " first=" + json.writeValueAsBytes(first).length + " unchanged=" + json.writeValueAsBytes(empty).length);
    }

    @Test void rolesAndConcurrentChanges() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("admin").roles("ADMIN");
        var owner = user("owner").roles("SUPER_ADMIN");
        String list = "/api/accommodation";
        UUID id = UUID.randomUUID();
        String path = list+"/"+id;
        var data = service.list().get(0).data();
        var draft = new AccommodationProfile(id,null,false,data);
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
        String change = json.writeValueAsString(new AccommodationProfile(id,0L,false,data));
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
        String path="/api/accommodation/options";
        var admin=user("admin").roles("ADMIN");
        assertEquals(10,db.queryForObject("select count(distinct accommodation_id) from accommodation_option_links",Integer.class));
        api.perform(get(path).with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$['Event facilities'][0]").value("Bridal room"));
        for(String label:List.of("  Bridal   lounge ","BRIDAL LOUNGE")){
            var body=json.writeValueAsString(Map.of("group","Event facilities","label",label));
            api.perform(post(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Bridal lounge"));
            api.perform(post(path).with(user("client").roles("APP_USER")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        var data=service.list().get(0).data();
        data.albums().get("Event facilities").add("bridal lounge");
        data.albums().put("custom/Property amenities",List.of("Guest shuttle"));
        data.albums().get("Property amenities").add("Guest shuttle");
        var id=UUID.randomUUID();
        var saved=service.create(new AccommodationProfile(id,null,false,data));
        assertTrue(saved.data().albums().get("Event facilities").contains("Bridal lounge"));
        assertEquals(1,db.queryForObject("select count(*) from accommodation_option_links where accommodation_id=? and option_key='guest shuttle'",Integer.class,id));
        service.delete(id,saved.version());
        assertEquals(0,db.queryForObject("select count(*) from accommodation_option_links where accommodation_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("select count(*) from accommodation_options where option_key='bridal lounge'",Integer.class));
    }

    @Test void rejectsInvalidPricingAndPackageCounts(){
        for(String field:List.of("p0/Price","r0/Price","r0/Guests","r0/Count","p0/Count","p0/Guests")){
            var data=service.list().get(0).data();
            data.fields().put(field,"0");
            var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    ()->service.create(new AccommodationProfile(UUID.randomUUID(),null,false,data)));
            assertEquals(400,error.getStatusCode().value());
        }
    }

    @Test void rejectsExcessCapacityAndInvalidTimes(){
        for(String field:List.of("p0/Count","p0/Guests","Checkout","Star rating")){
            var data=service.list().get(0).data();
            data.fields().put(field,"9999");
            var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->service.create(new AccommodationProfile(UUID.randomUUID(),null,false,data)));
            assertEquals(400,error.getStatusCode().value());
        }
    }
    @Test @org.springframework.transaction.annotation.Transactional
    void permitsPriceOnRequestAndExcludesHiddenRooms(){
        var data=service.list().get(0).data();
        data.fields().remove("r0/Price");
        data.fields().put("r0/Hidden","true");
        var saved=service.create(new AccommodationProfile(UUID.randomUUID(),null,false,data));
        assertFalse(saved.data().services().contains(data.fields().get("r0/Name")));
    }
}
