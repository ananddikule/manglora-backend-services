package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ExploreTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ExploreService service;

    @Test void onlyAppUsersCanReadThePublicCityFeed() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("client").roles("APP_USER");
        api.perform(get("/api/explore").param("city","Omerga")).andExpect(status().isUnauthorized());
        api.perform(get("/api/explore").param("city","Omerga").with(user("admin").roles("ADMIN")))
            .andExpect(status().isForbidden());
        api.perform(get("/api/halls").with(client)).andExpect(status().isForbidden());
        api.perform(get("/api/explore").param("city"," ").with(client)).andExpect(status().isBadRequest());
        api.perform(get("/api/explore").param("city","UnknownCity").with(client))
            .andExpect(status().isOk()).andExpect(content().string("[]"));
        api.perform(get("/api/explore").param("city","OMERGA").with(client))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].name").isNotEmpty())
            .andExpect(jsonPath("$[0].id").exists()).andExpect(jsonPath("$[0].fields").doesNotExist())
            .andExpect(jsonPath("$[0].rating").isNumber()).andExpect(jsonPath("$[0].reviewCount").isNumber())
            .andExpect(jsonPath("$[0].reviews").doesNotExist()).andExpect(jsonPath("$[0].canReview").doesNotExist());
    }

    @Test void gzipAndRevalidationAvoidDuplicateDownloads() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("client").roles("APP_USER");
        var plain=api.perform(get("/api/explore").param("city","Omerga").with(client)
                .header("Accept-Encoding","br, gzip;q=0"))
            .andExpect(status().isOk()).andExpect(header().doesNotExist("Content-Encoding"))
            .andReturn().getResponse();
        String tag=plain.getHeader("ETag");
        assertNotNull(tag);
        assertTrue(tag.startsWith("W/"));
        assertTrue(plain.getHeader("Cache-Control").contains("private"));
        var zipped=api.perform(get("/api/explore").param("city","Umarga").with(client)
                .header("Accept-Encoding","gzip, deflate"))
            .andExpect(status().isOk()).andExpect(header().string("Content-Encoding","gzip"))
            .andExpect(header().string("ETag",tag)).andReturn().getResponse().getContentAsByteArray();
        byte[] bytes=plain.getContentAsByteArray();
        assertTrue(zipped.length < bytes.length);
        try (var stream=new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(zipped))) {
            assertArrayEquals(bytes,stream.readAllBytes());
        }
        api.perform(get("/api/explore").param("city","Omerga").with(client)
                .header("Accept-Encoding","gzip").header("If-None-Match",tag))
            .andExpect(status().isNotModified()).andExpect(header().string("ETag",tag))
            .andExpect(header().doesNotExist("Content-Encoding"))
            .andExpect(content().bytes(new byte[0]));
        api.perform(get("/api/explore").param("city","Omerga").header("If-None-Match",tag))
            .andExpect(status().isUnauthorized());
        insert("hall",Map.of("Business name","New venue","City / village","Omerga"));
        var changed=api.perform(get("/api/explore").param("city","Omerga")
                .with(client).header("If-None-Match",tag))
            .andExpect(status().isOk()).andReturn().getResponse();
        assertNotEquals(tag,changed.getHeader("ETag"));
    }

    @Test void eachServiceMenuReturnsOnlyItsOwnTenLocalDemoProfiles() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("client").roles("APP_USER");
        var categories=List.of("HALL","PHOTOGRAPHER","MEHENDI","DECORATORS","CATERERS","MAKEUP_ARTIST",
            "BRIDAL_SERVICES","DJ","FLORISTS","TENT","FURNITURE","TRANSPORTATION","ACCOMMODATION",
            "CAKES","DESSERTS","EVENT_ANCHORS","PRINTING_SERVICES","FIRECRACKER_SERVICES");
        for (String category:categories) {
            var reply=api.perform(get("/api/explore").param("city"," Umarga ").param("state","MH")
                    .param("service",category).with(client)).andExpect(status().isOk()).andReturn().getResponse();
            var cards=json.readValue(reply.getContentAsByteArray(),ExploreService.Listing[].class);
            assertEquals(10,cards.length,category);
            for (var card:cards) {
                assertEquals(category,card.service());
                assertTrue(card.demo());
                assertEquals("Omerga",card.city());
                assertNotNull(card.latitude());
                assertNotNull(card.longitude());
                int expectedPackages=switch (category) {
                    case "EVENT_ANCHORS","PRINTING_SERVICES","FIRECRACKER_SERVICES" -> 0;
                    case "DECORATORS" -> 7;
                    case "CATERERS" -> switch (card.name()) {
                        case "Sahyadri Kitchen · Demo" -> 10;
                        case "Annapurna Thali · Demo","Deccan Spice · Demo","Swaraj Rasoi · Demo" -> 9;
                        default -> 8;
                    };
                    default -> 5;
                };
                assertEquals(expectedPackages,card.packageCount(),category);
                assertFalse(card.cover().isBlank(),category);
                assertFalse(card.avatar().isBlank(),category);
                assertFalse(card.offerings().isEmpty(),category);
                assertTrue(card.offerings().size()<=12,category);
                assertEquals(card.offerings().size(),new HashSet<>(card.offerings()).size());
            }
        }
    }

    @Test void serviceIsOptionalButMustBeValidAndAuthorized() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("client").roles("APP_USER");
        api.perform(get("/api/explore").param("city","Omerga").param("service","HALL"))
            .andExpect(status().isUnauthorized());
        api.perform(get("/api/explore").param("city","Omerga").param("service","HALL")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isForbidden());
        for (String invalid:List.of(""," ","DASHBOARD","USERS","HALL,DJ","UNKNOWN")) {
            api.perform(get("/api/explore").param("city","Omerga").param("service",invalid).with(client))
                .andExpect(status().isBadRequest());
        }
        insert("hall",Map.of("Business name","Local Hall"));
        insert("cake",Map.of("Business name","Closed bakery","Active","false"));
        insert("cake",Map.of("Business name","Elsewhere","State","Other"));
        api.perform(get("/api/explore").param("city","Testville").param("state","MH").with(client))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].service").value("HALL"));
        api.perform(get("/api/explore").param("city","Testville").param("state","MH")
                .param("service","CAKES").with(client))
            .andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    @Test void serviceTagsRevalidateOnlyTheMatchingResponse() throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        var client=user("client").roles("APP_USER");
        String tag=api.perform(get("/api/explore").param("city","Omerga").param("service"," hall ")
                .header("Accept-Encoding","gzip").with(client))
            .andExpect(status().isOk()).andExpect(header().string("Content-Encoding","gzip"))
            .andReturn().getResponse().getHeader("ETag");
        assertNotNull(tag);
        api.perform(get("/api/explore").param("city","उमरगा").param("service","HALL")
                .header("If-None-Match",tag).with(client))
            .andExpect(status().isNotModified()).andExpect(content().bytes(new byte[0]));
        api.perform(get("/api/explore").param("city","Omerga").param("service","DJ")
                .header("If-None-Match",tag).with(client))
            .andExpect(status().isOk()).andExpect(jsonPath("$[0].service").value("DJ"));
        api.perform(get("/api/explore").param("city","Omerga").header("If-None-Match",tag).with(client))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(180));
    }

    @Test void demoProfilesHavePublicPinsAndLocalSpellingVariantsMatch() {
        var rows=service.inCity(" Umarga ","MH").stream().filter(ExploreService.Listing::demo).toList();
        assertEquals(180,rows.size());
        assertEquals(18,rows.stream().map(ExploreService.Listing::service).distinct().count());
        assertEquals(180,rows.stream().map(r -> List.of(r.latitude(),r.longitude())).distinct().count());
        assertEquals(rows.size(),service.inCity("उमरगा","महाराष्ट्र").stream().filter(ExploreService.Listing::demo).count());
        assertTrue(service.inCity("Omerga","Karnataka").isEmpty());
    }

    @Test void publicCardsUseSafeMediaAndFallbackToVisibleLabelsOnBothFeeds() {
        UUID id=UUID.randomUUID();
        String logo="photo:"+UUID.randomUUID();
        String document="photo:"+UUID.randomUUID();
        Map<String,String> fields=new LinkedHashMap<>(Map.of("Business name","Studio","City / village","New Town",
                "open/Name","Candid","hidden/Name","Private shoot","hidden/Hidden","true","Internal remarks","secret"));
        Map<String,List<String>> albums=new LinkedHashMap<>(Map.of(
                "Cover image",List.of("content://secret","file:///secret","http://secret.test",
                    "https://user:secret@example.org/photo","https://example.org/secret",document,"https://example.org/studio"),
                "Business logo",List.of("demo:royal","photo:bad",logo),
                "Business registration",List.of(document),"hidden",List.of("https://example.org/secret"),
                "Shoot services",List.of("hidden","open")));
        albums.put("Packages",List.of("public","bundled","draft"));
        albums.put("bundled/Shoot services",List.of("hidden"));
        fields.put("public/Name","Wedding");
        fields.put("bundled/Name","Unavailable inclusion");
        fields.put("draft/Name","Unpublished");
        fields.put("draft/Hidden","true");
        var profile=Map.of("fields",fields,"albums",albums,"images",List.of(),"services",
                List.of(" ","Private shoot","file:///secret","photo:bad"));
        db.update("INSERT INTO photographer_profiles(id,version,demo,profile_data) VALUES(?,0,FALSE,?)",
                id,json.writeValueAsString(profile));

        var mixed=service.feed("New Town","");
        var single=service.feed("New Town","","PHOTOGRAPHER");
        assertArrayEquals(mixed.body(),single.body());
        var rows=json.readValue(single.body(),ExploreService.Listing[].class);
        assertEquals(1,rows.length);
        assertEquals(1,rows[0].packageCount());
        assertEquals(logo,rows[0].avatar());
        assertEquals("https://example.org/studio",rows[0].cover());
        assertEquals(List.of("Candid"),rows[0].offerings());
        assertFalse(json.writeValueAsString(rows).contains("secret"));

        fields.put("Internal remarks","changed");
        db.update("UPDATE photographer_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(profile),id);
        assertEquals(single.etag(),service.feed("New Town","","PHOTOGRAPHER").etag());
        albums.put("Cover image",List.of("https://example.org/updated"));
        db.update("UPDATE photographer_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(profile),id);
        assertNotEquals(single.etag(),service.feed("New Town","","PHOTOGRAPHER").etag());
        assertNotEquals(mixed.etag(),service.feed("New Town","").etag());
    }

    @Test void chipsKeepOriginalOrderWithNoDuplicatesOrDevicePaths() {
        var fields=Map.of("Venue name","Lawn","City / village","New Town");
        var tags=List.of(" "," Lawn ","Lawn","content://local","file:///local","https://example.org/secret",
                "Banquet","Terrace","1","2","3","4","5","6","7","8","9","10","11");
        String profile=json.writeValueAsString(Map.of("fields",fields,"albums",Map.of("Venue types",tags),
                "services",List.of(),"images",List.of()));
        db.update("INSERT INTO hall_profiles(id,version,demo,profile_data) VALUES(?,0,FALSE,?)",UUID.randomUUID(),profile);
        var card=service.inCity("New Town","").get(0);
        assertEquals(List.of("Lawn","Banquet","Terrace","1","2","3","4","5","6","7","8","9"),card.offerings());
        assertEquals("",card.cover());
        assertEquals("",card.avatar());
    }

    @Test void neverMixCitiesOrExposePrivateFields() {
        insert("hall",Map.of("Business name","Hall","Active","false"));
        insert("cake",Map.of("Business name","Outside","City / village","New Testville","Active","true"));
        insert("florist",Map.of("Business name","Other state","State","Karnataka","Active","true"));
        insert("anchor",Map.of("Stage name","MC","Private address","secret","Latitude","17","Longitude","76"));
        insert("cake",Map.of("Business name","Bakery","Latitude","NaN","Longitude","999"));
        insert("hall",Map.of("Business name","Venue","Google Maps location","https://maps.google.com/?q=17.3%2C75.4"));
        var rows=service.inCity("TESTVILLE","Maharashtra");
        assertEquals(3,rows.size());
        assertFalse(json.writeValueAsString(rows).contains("secret"));
        for(var r:rows) {
            if(r.name().equals("Venue")){
                assertEquals(17.3,r.latitude());
                assertEquals(75.4,r.longitude());
            } else assertNull(r.latitude());
        }
    }

    private void insert(String table,Map<String,String> fields) {
        var f=new HashMap<>(Map.of("State","Maharashtra","City / village","Testville","Internal remarks","secret"));
        f.putAll(fields);
        String data=json.writeValueAsString(Map.of("fields",f,"albums",Map.of(),"services",List.of("Wedding"),"images",List.of()));
        db.update("INSERT INTO "+table+"_profiles(id,version,demo,profile_data) VALUES(?,0,FALSE,?)",UUID.randomUUID(),data);
    }
}
