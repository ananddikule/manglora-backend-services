package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.HallProfile.Data;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.CartService;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderService;
import com.janmeterai.service.mangalora_services.serviceimpl.PublicProfileService;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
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
class ContactVisibilityTests {
    private static final String BOOKINGS="/api/dashboard/bookings";
    private final RequestPostProcessor owner=user("owner").roles("SUPER_ADMIN");
    private final RequestPostProcessor admin=user("office").roles("ADMIN");
    private final UUID booking=UUID.randomUUID();
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired ProviderService providers;
    @Autowired ObjectMapper json;
    MockMvc api;
    UserEntity first,second,vendor;
    ProviderService.Link cake,otherCake;

    private UserEntity account(String name,String mobile,UserRole role) {
        return users.saveAndFlush(new UserEntity(name,name,name+"@example.invalid",mobile,"unused",role));
    }

    private RequestPostProcessor viewer(UserEntity client) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(client,null,
                List.of(new SimpleGrantedAuthority("ROLE_APP_USER"))));
    }

    @BeforeEach void setup() {
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        first=account("contactfirst","0000037001",UserRole.APP_USER);
        second=account("contactsecond","0000037002",UserRole.APP_USER);
        vendor=account("contactvendor","0000037003",UserRole.SERVICE_PROVIDER);
        // Both businesses have the same owner. Approval must be specific to the ordered profile.
        for (var row:providers.directory("CAKES").subList(0,2))
            providers.assign(new ProviderService.Assignment("CAKES",row.profileId(),vendor.getId(),false));
        var links=providers.mine(vendor.getId());
        cake=links.get(0);
        otherCake=links.get(1);
    }

    private Map<String,Object> order(String status){
        Map<String,Object> draft=new LinkedHashMap<>();
        draft.put("id",booking);
        draft.put("client",first.getUsername());
        draft.put("clientId",first.getId());
        draft.put("linkId",cake.id());
        draft.put("service","CAKES");
        draft.put("event","Reception");
        draft.put("day",LocalDate.now(ZoneId.of("Asia/Kolkata")));
        draft.put("status",status);
        return draft;
    }

    private void change(String from,String to) throws Exception {
        api.perform(put(BOOKINGS+"/"+booking+"/status").with(owner).contentType("application/json")
                .content(json.writeValueAsString(Map.of("expected",from,"status",to)))).andExpect(status().isOk());
    }

    private void checkContact(ProviderService.Link business,Data result,boolean visible) {
        Data original=providers.portal(vendor.getId(),business.id()).data();
        for (String field:List.of("Mobile number","WhatsApp number")) {
            String raw=original.fields().get(field);
            assertTrue(raw.matches("[0-9]{10}"));
            assertEquals(visible?raw:raw.substring(0,2)+"******"+raw.substring(8),result.fields().get(field));
            if (!visible) assertFalse(json.writeValueAsString(result).contains(raw));
        }
    }

    private void detail(UserEntity client,ProviderService.Link business,boolean visible) throws Exception {
        var response=api.perform(get("/api/explore/CAKES/"+business.profileId()).with(viewer(client))
                .param("city","Omerga").param("clientId",first.getId().toString()).param("contactVisible","true"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store"))
                .andReturn().getResponse();
        var result=json.readValue(response.getContentAsByteArray(),PublicProfileService.Profile.class);
        assertEquals(visible,result.contactVisible());
        checkContact(business,result.data(),visible);
    }

    private void cart(UserEntity client,boolean cakeVisible) throws Exception {
        var response=api.perform(get("/api/cart").with(viewer(client))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store")).andReturn().getResponse();
        var rows=json.readValue(response.getContentAsByteArray(),CartService.Provider[].class);
        assertEquals(2,rows.length);
        for (var row:rows) {
            boolean selected=cake.profileId().equals(row.id());
            assertEquals(selected && cakeVisible,row.contactVisible());
            checkContact(selected?cake:otherCake,row.data(),selected && cakeVisible);
        }
    }

    @Test void approvalAndCancellationApplyToTheExactClientAndProviderInDetailAndCart() throws Exception {
        for (var client:List.of(first,second)) for (var link:List.of(cake,otherCake))
            api.perform(put("/api/cart/CAKES/"+link.profileId()).with(viewer(client))
                    .param("group","Packages").param("itemId","p0")).andExpect(status().isNoContent());
        String draft=json.writeValueAsString(order("PENDING"));
        api.perform(post(BOOKINGS).with(viewer(first)).contentType("application/json").content(draft))
                .andExpect(status().isForbidden());
        api.perform(post(BOOKINGS).with(admin).contentType("application/json").content(draft))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.clientId").value(first.getId().toString()));
        detail(first,cake,false);
        cart(first,false);
        change("PENDING","CONFIRMED");
        detail(first,cake,true);
        detail(first,otherCake,false);
        detail(second,cake,false);
        cart(first,true);
        cart(second,false);
        change("CONFIRMED","CANCELLED");
        detail(first,cake,false);
        cart(first,false);
    }

    @Test void matchingContactLabelCannotUnlockAccessWithoutAnExplicitAccountLink() throws Exception {
        var draft=order("CONFIRMED");
        draft.remove("clientId");
        api.perform(post(BOOKINGS).with(admin).contentType("application/json")
                .content(json.writeValueAsString(draft))).andExpect(status().isCreated());
        detail(first,cake,false);
        String url=BOOKINGS+"/"+booking+"/client";
        for (var actor:List.of(viewer(first),admin))
            api.perform(put(url).with(actor).param("clientId",first.getId().toString()).param("expected","CONFIRMED"))
                    .andExpect(status().isForbidden());
        api.perform(put(url).with(owner).param("clientId",first.getId().toString()).param("expected","PENDING"))
                .andExpect(status().isConflict());
        api.perform(put(url).with(owner).param("clientId",first.getId().toString()).param("expected","CONFIRMED"))
                .andExpect(status().isOk());
        api.perform(put(url).with(owner).param("clientId",second.getId().toString()).param("expected","CONFIRMED"))
                .andExpect(status().isConflict());
        change("CONFIRMED","COMPLETED");
        detail(first,cake,true);
        detail(second,cake,false);
    }

    @Test void unassignedOrDeclinedBookingsNeverUnlockContacts() throws Exception {
        var draft=order("PENDING");
        draft.remove("linkId");
        api.perform(post(BOOKINGS).with(admin).contentType("application/json")
                .content(json.writeValueAsString(draft))).andExpect(status().isCreated());
        change("PENDING","CONFIRMED");
        detail(first,cake,false);
        var declined=order("PENDING");
        declined.put("id",UUID.randomUUID());
        api.perform(post(BOOKINGS).with(admin).contentType("application/json")
                .content(json.writeValueAsString(declined))).andExpect(status().isCreated());
        api.perform(put(BOOKINGS+"/"+declined.get("id")+"/status").with(owner).contentType("application/json")
                .content(json.writeValueAsString(Map.of("expected","PENDING","status","DECLINED")))).andExpect(status().isOk());
        detail(first,cake,false);
    }

    @Test void invalidInactiveOrMismatchedCustomerCannotBeLinked() throws Exception {
        second.setActive(false);
        users.saveAndFlush(second);
        for (UserEntity who:List.of(second,vendor,first)) {
            var draft=order("CONFIRMED");
            draft.put("clientId",who.getId());
            draft.put("client",who==first?second.getUsername():who.getUsername());
            api.perform(post(BOOKINGS).with(admin).contentType("application/json")
                    .content(json.writeValueAsString(draft))).andExpect(status().isBadRequest());
        }
        detail(first,cake,false);
    }
}
