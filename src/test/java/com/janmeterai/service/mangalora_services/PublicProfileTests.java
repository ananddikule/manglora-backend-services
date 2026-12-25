package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class PublicProfileTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ExploreService explore;
    @Autowired PublicProfileService profiles;
    @Autowired ObjectMapper json;

    @Test void allEighteenDemoCategoriesReturnTheSelectedPublicProfile() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var seen=new HashSet<String>();
        for(var card:explore.inCity("Omerga","MH")) {
            if (!card.demo() || !seen.add(card.service())) continue;
            var response=api.perform(get("/api/explore/{service}/{id}",card.service(),card.id())
                    .param("city","Umarga").param("state","महाराष्ट्र").with(user("client").roles("APP_USER")))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.fields").isMap())
                    .andExpect(jsonPath("$.data.images").isArray())
                    .andExpect(jsonPath("$.data.services").isArray()).andReturn().getResponse();
            var detail=json.readValue(response.getContentAsByteArray(),PublicProfileService.Profile.class);
            assertEquals(card.service(),detail.service());
            assertEquals(card.id(),detail.id());
            assertTrue(detail.demo());
            Data data=detail.data();
            assertFalse(detail.contactVisible(),card.service());
            for (String field:List.of("Mobile number","WhatsApp number"))
                assertTrue(data.fields().get(field).matches("[0-9]{2}[*]{6}[0-9]{2}"),card.service()+" "+field);
            assertFalse(data.albums().getOrDefault("Cover image",List.of()).isEmpty(),card.service());
            assertTrue(data.fields().keySet().stream().anyMatch(k->k.matches("(?i).*/(price|rate)")),card.service());
            assertFalse(data.fields().containsKey("Private address"));
            assertFalse(data.fields().containsKey("Internal remarks"));
            if (!Set.of("EVENT_ANCHORS","PRINTING_SERVICES","FIRECRACKER_SERVICES").contains(card.service())) {
                assertTrue(data.albums().entrySet().stream().anyMatch(e ->
                        e.getKey().toLowerCase(Locale.ROOT).endsWith("packages") && e.getValue().size()>=5),card.service());
            }
        }
        assertEquals(18,seen.size());
    }

    @Test void detailRequiresAnActiveMatchingProfileAndReadOnlyCustomerAccess() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("guest").roles("APP_USER");
        UUID id=insert("hall",Map.of(),Map.of());
        String url="/api/explore/HALL/"+id;
        api.perform(get(url).param("city","Testville")).andExpect(status().isUnauthorized());
        api.perform(get(url).param("city","Testville").with(user("staff").roles("ADMIN")))
                .andExpect(status().isForbidden());
        api.perform(put(url).with(client)).andExpect(status().isForbidden());
        api.perform(get(url).with(client)).andExpect(status().isBadRequest());
        api.perform(get("/api/explore/UNKNOWN/"+id).param("city","Testville").with(client))
                .andExpect(status().isBadRequest());
        api.perform(get("/api/explore/CAKES/"+id).param("city","Testville").with(client))
                .andExpect(status().isNotFound());
        api.perform(get(url).param("city","Other").with(client)).andExpect(status().isNotFound());
        api.perform(get(url).param("city","Testville").param("state","Other").with(client))
                .andExpect(status().isNotFound());
        api.perform(get(url).param("city","Testville").with(client)).andExpect(status().isOk());
        UUID inactive=insert("hall",Map.of("Active","false"),Map.of());
        api.perform(get("/api/explore/HALL/"+inactive).param("city","Testville").with(client))
                .andExpect(status().isNotFound());
        db.update("DELETE FROM hall_profiles WHERE id=?",id);
        api.perform(get(url).param("city","Testville").with(client)).andExpect(status().isNotFound());
    }

    @Test void hiddenItemsDependentPackagesPrivateDocumentsAndLocalFilesAreRemoved() {
        String token="photo:"+UUID.randomUUID();
        String document="photo:"+UUID.randomUUID();
        UUID id=insert("photographer",Map.of(
                "hide/Hidden","true","hide/Name","secret","bad/Price","secret","ok/Price","12000",
                "camera/Name","secret","Internal remarks","secret","GST number","secret",
                "Featured video","https://example.org/secret"),
                Map.of("Shoot services",List.of("hide","show"),"Packages",List.of("bad","ok"),
                    "bad/Shoot services",List.of("hide"),"ok/Shoot services",List.of("show"),
                    "Equipment",List.of("camera"),"ok/Equipment",List.of("camera"),
                    "Video/hide",List.of("https://example.org/secret"),
                    "Business registration documents",List.of(document,"https://example.org/secret"),
                    "show",List.of(token,document,"photo:secret","file:///secret","content://secret","https://example.org/photo")));
        Data data=profiles.profile("PHOTOGRAPHER",id).data();
        assertEquals(List.of("ok"),data.albums().get("Packages"));
        assertEquals(List.of("show"),data.albums().get("Shoot services"));
        assertEquals(List.of(token,"https://example.org/photo"),data.albums().get("show"));
        assertEquals("12000",data.fields().get("ok/Price"));
        assertEquals(List.of("demo:royal"),data.images());
        String text=json.writeValueAsString(data);
        for(String key:List.of("secret","camera","hide","bad/","content:","file:"))assertFalse(text.contains(key),key);
    }

    @Test void personalLocationsRegistrationsAndUnapprovedProductsStayPrivate() {
        UUID anchor=insert("anchor",Map.of("Stage name","Host","Private address","secret","Address","secret",
                "Google Maps location","secret","Latitude","17","Longitude","76"),Map.of());
        Data host=profiles.profile("EVENT_ANCHORS",anchor).data();
        assertFalse(json.writeValueAsString(host).contains("secret"));
        assertFalse(host.fields().containsKey("Latitude"));
        UUID vehicle=insert("transport",Map.of("unit/Registration","secret","unit/Rate","20"),
                Map.of("unit/doc/Permit",List.of("https://example.org/secret")));
        Data fleet=profiles.profile("TRANSPORTATION",vehicle).data();
        assertEquals("20",fleet.fields().get("unit/Rate"));
        assertFalse(json.writeValueAsString(fleet).contains("secret"));
        UUID fireworks=insert("firecracker",Map.of("c/Active","true","x/Active","true","x/Visible","true",
                "x/Category","c","x/Name","secret","y/Active","true","y/Visible","true","y/Approved","true",
                "y/Category","c","y/Name","Public"),Map.of("Categories",List.of("c"),"Products",List.of("x","y")));
        Data published=profiles.profile("FIRECRACKER_SERVICES",fireworks).data();
        assertEquals(List.of("y"),published.albums().get("Products"));
        assertFalse(json.writeValueAsString(published).contains("secret"));
    }

    @Test void hallLinksResolveOnlyPublicBusinessesAndKeepPhysicalFurniture() {
        UUID visible=insert("caterer",Map.of("Business name","Dinner"),Map.of());
        UUID hidden=insert("caterer",Map.of("Active","false"),Map.of());
        UUID id=insert("hall",Map.of("chair/Name","Chair"),Map.of("Furniture",List.of("chair"),
                "Caterers",List.of(visible.toString(),hidden.toString(),UUID.randomUUID().toString())));
        Data data=profiles.profile("HALL",id).data();
        assertEquals(List.of("Dinner"),data.albums().get("Caterers"));
        assertEquals(List.of("chair"),data.albums().get("Furniture"));
    }

    private UUID insert(String table,Map<String,String> props,Map<String,List<String>> albums) {
        UUID id=UUID.randomUUID();
        Map<String,String> fields=new LinkedHashMap<>(Map.of(
                "Business name","Test name","State","Maharashtra","City / village","Testville","Active","true"));
        fields.putAll(props);
        Data data=new Data(fields,albums,List.of("Wedding"),List.of("demo:royal","content://secret"));
        db.update("INSERT INTO "+table+"_profiles(id,version,demo,profile_data) VALUES(?,0,FALSE,?)",
                id,json.writeValueAsString(data));
        return id;
    }
}
