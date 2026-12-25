package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.serviceimpl.DashboardService;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderService;
import com.janmeterai.service.mangalora_services.serviceimpl.ProviderService.Link;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class ProviderReviewTests {
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired UserRepository users;
    @Autowired DashboardService dashboard;
    @Autowired ProviderService providers;
    @Autowired ObjectMapper json;
    private MockMvc api;
    private UserEntity first,second;
    private Link cake,other;
    private String reviews;

    private UserEntity account(int number, UserRole role) {
        String name="reviewuser"+number;
        return users.saveAndFlush(new UserEntity(name,name,name+"@example.invalid","00000480%02d".formatted(number),
                "unused",role));
    }

    private RequestPostProcessor viewer(UserEntity client) {
        return authentication(UsernamePasswordAuthenticationToken.authenticated(client,null,
                List.of(new SimpleGrantedAuthority("ROLE_"+client.getRole()))));
    }

    @BeforeEach void setup() {
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        first=account(1,UserRole.APP_USER);
        second=account(2,UserRole.APP_USER);
        UserEntity vendor=account(3,UserRole.SERVICE_PROVIDER);
        for (var row:providers.directory("CAKES").subList(0,2))
            providers.assign(new ProviderService.Assignment("CAKES",row.profileId(),vendor.getId(),false));
        var links=providers.mine(vendor.getId());
        cake=links.get(0);
        other=links.get(1);
        reviews=profile(cake)+"/reviews";
    }

    private String profile(Link business) {
        return "/api/explore/"+business.service()+"/"+business.profileId();
    }

    private UUID book(UserEntity client, String status) {
        var day=LocalDate.now(ZoneId.of("Asia/Kolkata"));
        return dashboard.create(new DashboardService.Booking(UUID.randomUUID(),client.getUsername(),
                "Reception",cake.service(),day,status,cake.id(),null,client.getId())).id();
    }

    private UUID complete(UserEntity client) {
        UUID id=book(client,"CONFIRMED");
        dashboard.change(id,new DashboardService.Change("CONFIRMED","COMPLETED"));
        return id;
    }

    private ResultActions detail(UserEntity client, Link link) throws Exception {
        return api.perform(get(profile(link)).with(viewer(client)).param("city","Omerga")).andExpect(status().isOk());
    }

    private ResultActions submit(UserEntity client, int rating, String comment) throws Exception {
        return api.perform(post(reviews).with(viewer(client)).contentType("application/json")
                .content(json.writeValueAsString(Map.of("rating",rating,"comment",comment))));
    }

    @Test void cartAndConfirmationDoNotQualifyAndCompletionIsScopedToClientAndProfile() throws Exception {
        api.perform(put("/api/cart/CAKES/"+cake.profileId()).with(viewer(first))
                .param("group","Packages").param("itemId","p0")).andExpect(status().isNoContent());
        detail(first,cake).andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviewCount").value(0)).andExpect(jsonPath("$.rating").value(0.0));
        submit(first,4,"Cart").andExpect(status().isForbidden());
        UUID id=book(first,"PENDING");
        submit(first,4,"Pending").andExpect(status().isForbidden());
        dashboard.change(id,new DashboardService.Change("PENDING","CONFIRMED"));
        detail(first,cake).andExpect(jsonPath("$.contactVisible").value(true))
                .andExpect(jsonPath("$.canReview").value(false));
        submit(first,4,"Confirmed").andExpect(status().isForbidden());
        dashboard.change(id,new DashboardService.Change("CONFIRMED","COMPLETED"));
        detail(first,cake).andExpect(jsonPath("$.canReview").value(true)).andExpect(jsonPath("$.reviewed").value(false));
        api.perform(get(reviews).with(viewer(first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(true)).andExpect(jsonPath("$.reviews").isEmpty());
        detail(first,other).andExpect(jsonPath("$.canReview").value(false));
        api.perform(post(profile(other)+"/reviews").with(viewer(first)).contentType("application/json")
                .content("{\"rating\":5}")).andExpect(status().isForbidden());
        detail(second,cake).andExpect(jsonPath("$.canReview").value(false));
        api.perform(post(reviews).with(viewer(second)).param("clientId",first.getId().toString())
                .param("bookingId",id.toString()).param("canReview","true")
                .contentType("application/json").content("{\"rating\":5}")).andExpect(status().isForbidden());
    }

    @Test void declinedCancelledAndIncompleteLegacyLinksCannotUnlockReviews() throws Exception {
        dashboard.change(book(first,"PENDING"),new DashboardService.Change("PENDING","DECLINED"));
        dashboard.change(book(first,"CONFIRMED"),new DashboardService.Change("CONFIRMED","CANCELLED"));
        db.update("UPDATE dashboard_bookings SET client_id=NULL WHERE id=?",complete(first));
        db.update("UPDATE dashboard_bookings SET link_id=NULL WHERE id=?",complete(first));
        db.update("UPDATE dashboard_bookings SET service='HALL' WHERE id=?",complete(first));
        detail(first,cake).andExpect(jsonPath("$.canReview").value(false));
        submit(first,5,"No matching booking").andExpect(status().isForbidden());
    }

    @Test void publicReviewsAreAnonymousAndOnlyOneReviewPerCustomerIsAccepted() throws Exception {
        complete(first);
        submit(first,5,"Lovely cake, call 9876543210").andExpect(status().isCreated())
                .andExpect(jsonPath("$.rating").value(5.0)).andExpect(jsonPath("$.reviewCount").value(1))
                .andExpect(jsonPath("$.canReview").value(false)).andExpect(jsonPath("$.reviewed").value(true))
                .andExpect(jsonPath("$.reviews[0].mine").value(true));
        complete(first);
        submit(first,1,"Duplicate").andExpect(status().isConflict());
        detail(first,cake).andExpect(jsonPath("$.canReview").value(false)).andExpect(jsonPath("$.reviewed").value(true));
        var page=api.perform(get(reviews).with(viewer(second))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.reviewed").value(false)).andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviews",hasSize(1))).andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.reviews[0].mine").value(false)).andExpect(jsonPath("$.reviews[0].rating").value(5))
                .andExpect(jsonPath("$.reviews[0].createdAt").exists())
                .andReturn().getResponse().getContentAsString();
        assertTrue(page.contains("Lovely cake"));
        for(String sensitive:List.of("9876543210",first.getId().toString(),first.getUsername(),
                first.getMobile(),first.getEmail(),cake.id().toString()))
            assertFalse(page.contains(sensitive));
    }

    private String feed(String service,String previous,double rating,int count) throws Exception {
        var request=get("/api/explore").param("city","Omerga").with(viewer(second));
        if(service!=null)request.param("service",service);
        if(previous!=null)request.header("If-None-Match",previous);
        var response=api.perform(request).andExpect(status().isOk()).andReturn().getResponse();
        String tag=response.getHeader("ETag");
        assertNotNull(tag);
        assertNotEquals(previous,tag);
        int matched=0;
        for(var row:json.readTree(response.getContentAsByteArray())) {
            if(!row.get("service").asString().equals("CAKES"))continue;
            String id=row.get("id").asString();
            boolean selected=id.equals(cake.profileId().toString());
            if(!selected && !id.equals(other.profileId().toString()))continue;
            assertEquals(selected?rating:0.0,row.get("rating").asDouble(),0.001);
            assertEquals(selected?count:0,row.get("reviewCount").asInt());
            for(String key:List.of("reviews","canReview","reviewed","comment","clientId"))assertFalse(row.has(key));
            matched++;
        }
        assertEquals(2,matched);
        return tag;
    }

    @Test void postingUpdatesBothFeedValidatorsAndDetailAverageWithoutLeakingViewerState() throws Exception {
        complete(first);
        complete(second);
        String mixed=feed(null,null,0,0);
        String category=feed("CAKES",null,0,0);
        submit(first,5,"Great").andExpect(status().isCreated());
        mixed=feed(null,mixed,5,1);
        category=feed("CAKES",category,5,1);
        detail(second,cake).andExpect(jsonPath("$.canReview").value(true)).andExpect(jsonPath("$.reviewCount").value(1));
        api.perform(post(reviews).with(viewer(second)).contentType("application/json").content("{\"rating\":4}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.rating").value(4.5));
        feed(null,mixed,4.5,2);
        feed("CAKES",category,4.5,2);
        detail(first,cake).andExpect(jsonPath("$.rating").value(4.5)).andExpect(jsonPath("$.reviewCount").value(2));
    }

    @Test void onlyAppUsersCanReadAndPostAndHiddenProfilesCannotReceiveReviews() throws Exception {
        api.perform(get(reviews)).andExpect(status().isUnauthorized());
        api.perform(post(reviews).contentType("application/json").content("{\"rating\":5}")).andExpect(status().isUnauthorized());
        for (String role:List.of("SUPER_ADMIN","ADMIN","SERVICE_PROVIDER","EVENT_MANAGER")) {
            var actor=user("staff").roles(role);
            api.perform(get(reviews).with(actor)).andExpect(status().isForbidden());
            api.perform(post(reviews).with(actor).contentType("application/json")
                    .content("{\"rating\":5}")).andExpect(status().isForbidden());
        }
        complete(first);
        db.update("UPDATE cake_profiles SET profile_data=? WHERE id=?",json.writeValueAsString(Map.of(
                "fields",Map.of("City / village","Omerga","Business name","Unavailable","Active","false"),
                "albums",Map.of(),"images",List.of(),"services",List.of())),cake.profileId());
        api.perform(get(reviews).with(viewer(first))).andExpect(status().isNotFound());
        submit(first,5,"Hidden").andExpect(status().isNotFound());
    }

    @Test void invalidInputsAreRejectedWithoutUsingUpTheCustomersReview() throws Exception {
        complete(first);
        for(String invalid:List.of("{}","{\"rating\":null}","{\"rating\":4.5}","{\"rating\":\"4\"}",
                "{\"rating\":0}","{\"rating\":6}","{\"rating\":true}","{\"rating\":5,\"comment\":{}}"))
            api.perform(post(reviews).with(viewer(first)).contentType("application/json")
                    .content(invalid)).andExpect(status().isBadRequest());
        submit(first,5,"x".repeat(1001)).andExpect(status().isBadRequest());
        submit(first,1,"x".repeat(1000)).andExpect(status().isCreated());
        api.perform(get(reviews).with(viewer(first)).param("offset","-1")).andExpect(status().isBadRequest());
    }

    @Test void pagingCapsResultsButSummaryCoversAllReviews() throws Exception {
        for(int n=4;n<=14;n++) {
            UserEntity customer=account(n,UserRole.APP_USER);
            complete(customer);
            submit(customer,n==14?1:5,"Cake "+n).andExpect(status().isCreated());
        }
        api.perform(get(reviews).with(viewer(first))).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews",hasSize(10))).andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.reviewCount").value(11)).andExpect(jsonPath("$.rating").value(4.6));
        api.perform(get(reviews).with(viewer(first)).param("offset","10")).andExpect(status().isOk())
                .andExpect(jsonPath("$.reviews",hasSize(1))).andExpect(jsonPath("$.hasMore").value(false))
                .andExpect(jsonPath("$.reviewCount").value(11)).andExpect(jsonPath("$.rating").value(4.6));
    }
}
