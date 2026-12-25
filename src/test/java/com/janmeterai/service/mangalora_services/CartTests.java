package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.CartService.Item;
import com.janmeterai.service.mangalora_services.serviceimpl.CartService.Provider;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService;
import com.janmeterai.service.mangalora_services.serviceimpl.ExploreService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class CartTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @Autowired ExploreService explore;
    @Autowired PublicProfileService profiles;
    @Autowired UserRepository users;
    MockMvc api;
    RequestPostProcessor first, second;

    private RequestPostProcessor customer(String name,String mobile) {
        var account=users.saveAndFlush(new UserEntity(name,name,name+"@example.invalid",mobile,
                "disabled-for-test",UserRole.APP_USER));
        return authentication(UsernamePasswordAuthenticationToken.authenticated(account,null,
                List.of(new SimpleGrantedAuthority("ROLE_APP_USER"))));
    }

    @BeforeEach void setup() {
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        first=customer("cartfirst","0000007011");
        second=customer("cartsecond","0000007012");
    }

    @Test void onlyCustomersCanUseTheirCart() throws Exception {
        String item="/api/cart/HALL/"+UUID.randomUUID();
        api.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        api.perform(put(item)).andExpect(status().isUnauthorized());
        api.perform(delete(item)).andExpect(status().isUnauthorized());
        for(String role:List.of("ADMIN","SUPER_ADMIN","EVENT_MANAGER","SERVICE_PROVIDER")) {
            var other=user("staff").roles(role);
            api.perform(get("/api/cart").with(other)).andExpect(status().isForbidden());
            api.perform(put(item).with(other)).andExpect(status().isForbidden());
            api.perform(delete(item).with(other)).andExpect(status().isForbidden());
        }
    }

    private Map<String,ExploreService.Listing> examples() {
        return explore.inCity("Omerga","MH").stream().filter(ExploreService.Listing::demo)
                .collect(Collectors.toMap(ExploreService.Listing::service,c->c,(a,b)->a));
    }

    private Provider[] cart(RequestPostProcessor client) throws Exception {
        var response=api.perform(get("/api/cart").with(client)).andExpect(status().isOk())
                .andReturn().getResponse();
        return json.readValue(response.getContentAsByteArray(),Provider[].class);
    }

    private void add(String path, Item item, RequestPostProcessor client) throws Exception {
        api.perform(put(path).param("group",item.group()).param("itemId",item.itemId())
                .param("variantId",item.variantId()).with(client)).andExpect(status().isNoContent());
    }

    private void remove(String path,Item item,RequestPostProcessor client) throws Exception {
        api.perform(delete(path).param("group",item.group()).param("itemId",item.itemId())
                .param("variantId",item.variantId()).with(client)).andExpect(status().isNoContent());
    }

    @Test void cartBadgeListsOnlySelectionKeysForItsOwner() throws Exception {
        var id=examples().get("CAKES").id();
        String path="/api/cart/CAKES/"+id;
        add(path,new Item("Packages","p0",""),first);
        add(path,new Item("Cake designs","d0","w00"),first);
        api.perform(get("/api/cart").param("summary","true").with(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].items.length()").value(2))
                .andExpect(jsonPath("$[0].data").doesNotExist())
                .andExpect(jsonPath("$[0].address").doesNotExist());
        api.perform(get("/api/cart").param("summary","true").with(second))
                .andExpect(status().isOk()).andExpect(content().string("[]"));
    }

    @Test void allCategoriesReturnOnlySelectedPublicItems() throws Exception {
        var cards=examples();
        assertEquals(18,cards.size());
        for (var card:cards.values()) {
            String path="/api/cart/"+card.service()+"/"+card.id();
            Item item=switch(card.service()) {
                case "HALL" -> new Item("Packages","plan0","");
                case "CATERERS" -> new Item("Plate packages","p0","");
                case "FURNITURE" -> new Item("Wedding packages","p0","");
                case "PRINTING_SERVICES" -> new Item("Printing services",card.offerings().get(0),"");
                case "EVENT_ANCHORS" -> new Item("Event rates","Wedding","");
                case "FIRECRACKER_SERVICES" -> new Item("Services",profiles.profile(card.service(),card.id())
                        .data().albums().get("Services").get(0),"");
                default -> new Item("Packages","p0","");
            };
            add(path,item,first);
            add(path,item,first);
        }
        Provider[] result=cart(first);
        assertEquals(18,result.length);
        assertEquals(0,cart(second).length);
        for (var provider:result) {
            assertEquals(1,provider.items().size());
            assertFalse(provider.contactVisible());
            assertTrue(provider.data().fields().get("Mobile number").matches("[0-9]{2}[*]{6}[0-9]{2}"));
            assertEquals(cards.get(provider.service()).id(),provider.id());
            assertEquals(profiles.profile(provider.service(),provider.id()).data(),provider.data());
            assertFalse(provider.data().fields().containsKey("Private address"));
            assertFalse(provider.data().fields().containsKey("Internal remarks"));
        }
    }

    @Test void packagesAndVariantsHaveSeparateIdentitiesAndOwners() throws Exception {
        var id=examples().get("CAKES").id();
        String path="/api/cart/cakes/"+id;
        Item pack=new Item("Packages","p0","");
        Item small=new Item("Cake designs","d0","w00");
        Item large=new Item("Cake designs","d0","w01");
        api.perform(put(path).param("group","Packages").param("itemId","p0").with(first))
                .andExpect(status().isNoContent());
        add(path,pack,first);
        add(path,small,first);
        add(path,large,first);
        add(path,large,second);
        assertEquals(List.of(large),cart(second)[0].items());
        remove(path,large,second);
        remove(path,large,second);
        assertEquals(0,cart(second).length);
        Provider[] selected=cart(first);
        assertEquals(1,selected.length);
        assertEquals(Set.of(pack,small,large),Set.copyOf(selected[0].items()));
        assertEquals(3,selected[0].items().size());
        remove(path,small,first);
        assertEquals(Set.of(pack,large),Set.copyOf(cart(first)[0].items()));
    }

    @Test void missingSelectionsAndInvalidVariantsCannotBecomeCartEntries() throws Exception {
        var id=examples().get("CAKES").id();
        String path="/api/cart/CAKES/"+id;
        api.perform(put(path).with(first)).andExpect(status().isBadRequest());
        api.perform(delete(path).with(first)).andExpect(status().isBadRequest());
        api.perform(put(path).with(first).param("group"," ").param("itemId","p0")).andExpect(status().isBadRequest());
        api.perform(put("/api/cart/USERS/"+id).with(first).param("group","Packages").param("itemId","p0"))
                .andExpect(status().isBadRequest());
        for (var ref:List.of(new Item("Packages","unknown",""),new Item("Packages","p0","w01"),
                new Item("Internal documents","p0",""),new Item("Cake designs","d0","w10"))) {
            api.perform(put(path).with(first).param("group",ref.group()).param("itemId",ref.itemId())
                    .param("variantId",ref.variantId())).andExpect(status().isNotFound());
        }
        api.perform(put("/api/cart/HALL/"+id).with(first).param("group","Packages").param("itemId","p0"))
                .andExpect(status().isNotFound());
        assertEquals(0,cart(first).length);
    }

    @Test void livePricingHiddenPackagesAndRemovalOfStaleItems() throws Exception {
        var id=examples().get("CAKES").id();
        String path="/api/cart/CAKES/"+id;
        var selected=new Item("Packages","p0","");
        add(path,selected,first);
        var data=profiles.profile("CAKES",id).data();
        data.fields().put("p0/Price","9900");
        data.fields().put("Internal remarks","secret");
        db.update("UPDATE cake_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),id);
        var actual=cart(first)[0].data().fields();
        assertEquals("9900",actual.get("p0/Price"));
        assertFalse(actual.containsKey("Internal remarks"));
        data.fields().put("p0/Active","false");
        db.update("UPDATE cake_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),id);
        assertEquals(0,cart(first).length);
        api.perform(put(path).with(first).param("group","Packages").param("itemId","p0"))
                .andExpect(status().isNotFound());
        remove(path,selected,first);
        data.fields().put("p0/Active","true");
        db.update("UPDATE cake_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(data),id);
        assertEquals(0,cart(first).length);
        add(path,selected,first);
        db.update("DELETE FROM cake_profiles WHERE id=?",id);
        assertEquals(0,cart(first).length);
        remove(path,selected,first);
    }
}
