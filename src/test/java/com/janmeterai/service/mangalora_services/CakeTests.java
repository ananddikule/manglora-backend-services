package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.CakeProfile;
import com.janmeterai.service.mangalora_services.service.CakeService;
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
class CakeTests {
    @Autowired CakeService service;
    @Autowired ObjectMapper json;
    @Autowired WebApplicationContext context;

    @Test void seedHasFiveCompletePlansForEveryStudio() {
        var studios = service.list().stream().filter(CakeProfile::demo).toList();
        assertEquals(10, studios.size());
        for (var row : studios) {
            var data = row.data();
            assertEquals("Omerga", data.fields().get("City / village"));
            assertTrue(data.fields().get("Google Maps location").startsWith("https://www.google.com/maps/"));
            var packages = data.albums().get("Packages");
            assertEquals(5, packages.size());
            assertEquals(6,data.albums().get("Cake designs").size());
            assertEquals("500 g",data.fields().get("w00/Name"));
            for(String pack:packages)assertFalse(data.albums().get(pack+"/Cake designs").isEmpty());
        }
    }

    @Test void rejectsMissingServiceReferences() {
        var data = service.list().get(0).data();
        data.albums().get(data.albums().get("Packages").get(0)+"/Cake designs").add("missing");
        var error = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                () -> service.create(new CakeProfile(UUID.randomUUID(),null,false,data)));
        assertEquals(400,error.getStatusCode().value());
    }

    @Test void incrementalDirectory() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var url = "/api/cakes/sync";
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
        System.out.println("Cake JSON bytes full=" + json.writeValueAsBytes(service.list()).length
                + " first=" + json.writeValueAsBytes(first).length + " unchanged=" + json.writeValueAsBytes(empty).length);
    }

    @Test void rolesAndConcurrentChanges() throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var admin = user("admin").roles("ADMIN");
        var owner = user("owner").roles("SUPER_ADMIN");
        String list = "/api/cakes";
        UUID id = UUID.randomUUID();
        String path = list+"/"+id;
        var data = service.list().get(0).data();
        var draft = new CakeProfile(id,null,false,data);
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
        String change = json.writeValueAsString(new CakeProfile(id,0L,false,data));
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
        String path="/api/cakes/options";
        var admin=user("admin").roles("ADMIN");
        assertEquals(10,db.queryForObject("select count(distinct cake_id) from cake_option_links",Integer.class));
        api.perform(get(path).with(admin)).andExpect(status().isOk()).andExpect(jsonPath("$['Classic flavours'][0]").value("Vanilla"));
        for(String label:List.of("  Dark   cocoa ","DARK COCOA")){
            var body=json.writeValueAsString(Map.of("group","Classic flavours","label",label));
            api.perform(post(path).with(admin).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.label").value("Dark cocoa"));
            api.perform(post(path).with(user("client").roles("APP_USER")).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isForbidden());
        }
        var data=service.list().get(0).data();
        data.albums().get("d0/Flavours").add("dark cocoa");
        data.fields().put("d0/fee/dark cocoa","150");
        data.albums().put("custom/Categories/0",List.of("Graduation"));
        data.albums().get("Categories").add("Graduation");
        var id=UUID.randomUUID();
        var saved=service.create(new CakeProfile(id,null,false,data));
        assertTrue(saved.data().albums().get("d0/Flavours").contains("Dark cocoa"));
        assertEquals(1,db.queryForObject("select count(*) from cake_option_links where cake_id=? and option_key='graduation'",Integer.class,id));
        assertEquals("150",saved.data().fields().get("d0/fee/Dark cocoa"));
        service.delete(id,saved.version());
        assertEquals(0,db.queryForObject("select count(*) from cake_option_links where cake_id=?",Integer.class,id));
        assertEquals(1,db.queryForObject("select count(*) from cake_options where option_key='dark cocoa'",Integer.class));
    }

    @Test void rejectsInvalidPricingAndDuplicateSizes(){
        for(String field:List.of("w00/Price","a0/Price","p0/Discount","w01/Name")){
            var data=service.list().get(0).data();
            data.fields().put(field,field.endsWith("Name")?"500 G":field.endsWith("Discount")?"999999":"-1");
            var error=assertThrows(org.springframework.web.server.ResponseStatusException.class,
                ()->service.create(new CakeProfile(UUID.randomUUID(),null,false,data)));
            assertEquals(400,error.getStatusCode().value());
        }
    }
    @Test @org.springframework.transaction.annotation.Transactional
    void permitsPriceOnRequest(){
        var data=service.list().get(0).data();
        data.fields().remove("w00/Price");
        var saved=service.create(new CakeProfile(UUID.randomUUID(),null,false,data));
        assertFalse(saved.data().fields().containsKey("w00/Price"));
    }
}
