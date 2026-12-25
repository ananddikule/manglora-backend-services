package com.janmeterai.service.mangalora_services;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ExploreSearchTests {
    private static final String PATH="/api/explore/search";
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    private MockMvc api;

    @BeforeEach void setup(){
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private MockHttpServletRequestBuilder search(String query){
        return get(PATH).with(user("customer").roles("APP_USER"))
                .param("city","Searchville").param("state","MH").param("q",query);
    }

    private UUID insert(String table,String name,Map<String,String> extra){
        var fields=new HashMap<>(Map.of("Business name",name,"City / village","Searchville",
                "State","Maharashtra","Internal remarks","confidentialneedle","Mobile number","9876543210"));
        fields.putAll(extra);
        var data=Map.of("fields",fields,"albums",Map.of("Cover image",List.of("https://example.org/banner"),
                "Business logo",List.of("https://example.org/logo")),"services",List.of("Wedding"),"images",List.of());
        UUID id=UUID.randomUUID();
        db.update("INSERT INTO "+table+"_profiles(id,version,demo,profile_data) VALUES (?,0,false,?)",
                id,json.writeValueAsString(data));
        return id;
    }

    private MockHttpServletRequestBuilder top(String city,String state){
        return get(PATH+"/top").with(user("customer").roles("APP_USER"))
                .param("city",city).param("state",state);
    }

    private MockHttpServletRequestBuilder select(String service){
        return post(PATH+"/selection").with(user("customer").roles("APP_USER"))
                .param("city"," Searchville ").param("state","MH").param("service",service);
    }

    @Test void topOnlyDisplaysRealLocalSearchesOnceTheyAreAvailable() throws Exception {
        insert("hall","Palace",Map.of());
        insert("hall","Meadow",Map.of());
        var music=insert("dj_sound","Music",Map.of());
        insert("cake","Bakery",Map.of("State","Karnataka"));
        // Typing and pagination alone must not count as selections.
        api.perform(search("hall")).andExpect(status().isOk());
        api.perform(top("Searchville","MH")).andExpect(status().isOk())
                .andExpect(jsonPath("$.popular").value(false))
                .andExpect(jsonPath("$.categories").value(contains("HALL","DJ")));
        api.perform(select("hall")).andExpect(status().isNoContent());
        api.perform(select("DJ")).andExpect(status().isNoContent());
        api.perform(select("DJ")).andExpect(status().isNoContent());
        api.perform(top("SEARCHVILLE","Maharashtra")).andExpect(status().isOk())
                .andExpect(jsonPath("$.popular").value(true))
                .andExpect(jsonPath("$.categories").value(contains("DJ","HALL")));
        api.perform(top("Searchville","Karnataka")).andExpect(jsonPath("$.popular").value(false))
                .andExpect(jsonPath("$.categories").value(contains("CAKES")));
        api.perform(top("Elsewhere","MH")).andExpect(jsonPath("$.categories").isEmpty());
        db.update("DELETE FROM dj_sound_profiles WHERE id=?",music);
        api.perform(top("Searchville","MH")).andExpect(jsonPath("$.categories").value(contains("HALL")));
    }

    @Test void popularCategoriesUseTheSameCityAliasesAndStayCompact() throws Exception {
        api.perform(top("Omerga","MH")).andExpect(jsonPath("$.categories.length()").value(6));
        api.perform(post(PATH+"/selection").with(user("customer").roles("APP_USER"))
                .param("city","उमरगा").param("state","MH").param("service","HALL"))
                .andExpect(status().isNoContent());
        api.perform(top("Umarga","महाराष्ट्र")).andExpect(jsonPath("$.popular").value(true))
                .andExpect(jsonPath("$.categories").value(contains("HALL")));
    }

    @Test void searchCountersRequireCustomersAndAvailableCategories() throws Exception {
        api.perform(get(PATH+"/top").param("city","Omerga")).andExpect(status().isUnauthorized());
        api.perform(post(PATH+"/selection")).andExpect(status().isUnauthorized());
        api.perform(top("Searchville","MH").with(user("staff").roles("ADMIN"))).andExpect(status().isForbidden());
        api.perform(select("HALL").with(user("staff").roles("SERVICE_PROVIDER"))).andExpect(status().isForbidden());
        insert("hall","Unpublished",Map.of("Active","false"));
        api.perform(select("HALL")).andExpect(status().isBadRequest());
        api.perform(select("UNKNOWN")).andExpect(status().isBadRequest());
        api.perform(top(" ","")).andExpect(status().isBadRequest());
    }

    @Test void searchIsReservedForAppUsers() throws Exception {
        api.perform(get(PATH).param("city","Omerga").param("q","hall")).andExpect(status().isUnauthorized());
        for(String role:List.of("ADMIN","SUPER_ADMIN","SERVICE_PROVIDER","EVENT_MANAGER")){
            api.perform(get(PATH).param("city","Omerga").param("q","hall").with(user("staff").roles(role)))
                    .andExpect(status().isForbidden());
        }
        api.perform(get(PATH).param("city"," उमरगा ").param("state","MH").param("service","HALL")
                .with(user("client").roles("APP_USER")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].city").value("Omerga"))
                .andExpect(jsonPath("$.items[0].service").value("HALL"));
    }

    @Test void searchMatchesSpellingVariantsWithinThePublishedCityAndState() throws Exception {
        UUID studio=insert("photographer","Parijat Studio",Map.of());
        insert("photographer","Parijat North",Map.of("City / village","North Searchville"));
        insert("photographer","Parijat West",Map.of("State","Karnataka"));
        insert("photographer","Parijat Hidden",Map.of("Active","false"));
        insert("hall","Sunrise Palace",Map.of());
        for(String typo:List.of("photografer","Parijta")){
            api.perform(search(typo)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.total").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(studio.toString()))
                    .andExpect(jsonPath("$.categories.PHOTOGRAPHER").value(1));
        }
    }

    @Test void repeatedFiltersNarrowTheResultsButRetainCountsAcrossCategories() throws Exception {
        insert("dj_sound","Parijat Music",Map.of());
        insert("hall","Parijat Palace",Map.of());
        insert("cake","Parijat Bakes",Map.of());
        insert("hall","Other Venue",Map.of());
        api.perform(search("parijat")).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3));
        api.perform(search("parijat").param("service","HALL","DJ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].service",containsInAnyOrder("HALL","DJ")))
                .andExpect(jsonPath("$.total").value(2)).andExpect(jsonPath("$.categories.CAKES").value(1))
                .andExpect(jsonPath("$.categories.HALL").value(1)).andExpect(jsonPath("$.categories.DJ").value(1));
        api.perform(search("").param("service","HALL")).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(2));
        api.perform(search("")).andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.total").value(0));
    }

    @Test void theSearchIndexUsesOnlyThePublicCardAndCarriesRealRatings() throws Exception {
        UUID id=insert("cake","Zinnia Bakes",Map.of("Address","Market 9876543210"));
        UUID link=UUID.randomUUID();
        db.update("INSERT INTO provider_links(id,profile_id,service) VALUES (?,?,'CAKES')",link,id);
        db.update("""
                INSERT INTO provider_reviews(link_id,client_id,rating,comment)
                SELECT ?,id,5,'privatecomment' FROM app_users WHERE username='demo.client'
                """,link);
        var body=api.perform(search("Zinnia")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].rating").value(5.0))
                .andExpect(jsonPath("$.items[0].reviewCount").value(1))
                .andExpect(jsonPath("$.items[0].address").value("Market 98******10"))
                .andExpect(jsonPath("$.items[0].cover").value("https://example.org/banner"))
                .andExpect(jsonPath("$.items[0].avatar").value("https://example.org/logo"))
                .andExpect(jsonPath("$.items[0].fields").doesNotExist())
                .andExpect(jsonPath("$.items[0].canReview").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        for(String hidden:List.of("confidentialneedle","9876543210","privatecomment")){
            assertFalse(body.contains(hidden));
            api.perform(search(hidden)).andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        }
    }

    @Test void paginationIsStableAndDoesNotReturnTheSameProviderTwice() throws Exception {
        for(String name:List.of("Arun","Jaya","Kiran"))insert("hall","Parijat "+name,Map.of());
        var all=api.perform(search("Parijat")).andExpect(status().isOk()).andReturn().getResponse();
        var cards=json.readTree(all.getContentAsByteArray()).get("items");
        assertEquals(3,cards.size());
        for(int offset=0;offset<3;offset++){
            api.perform(search("Parijat").param("limit","1").param("offset",String.valueOf(offset)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(3))
                    .andExpect(jsonPath("$.items.length()").value(1))
                    .andExpect(jsonPath("$.items[0].id").value(cards.get(offset).get("id").stringValue()))
                    .andExpect(jsonPath("$.hasMore").value(offset<2));
        }
        api.perform(search("Parijat").param("offset","3")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty()).andExpect(jsonPath("$.hasMore").value(false));
    }

    @Test void malformedSearchScopesAndUnboundedPagesAreRejected() throws Exception {
        api.perform(get(PATH).param("q","cakes").with(user("client").roles("APP_USER")))
                .andExpect(status().isBadRequest());
        api.perform(search("x".repeat(101))).andExpect(status().isBadRequest());
        api.perform(search("hall").param("service","HALL","USERS")).andExpect(status().isBadRequest());
        api.perform(search("hall").param("offset","-1")).andExpect(status().isBadRequest());
        for(String limit:List.of("0","51"))
            api.perform(search("hall").param("limit",limit)).andExpect(status().isBadRequest());
    }
}
