package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.shared.*;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@org.springframework.transaction.annotation.Transactional
class ProviderTests {
    @Autowired UserRepository users;
    @Autowired WebApplicationContext context;
    @Autowired tools.jackson.databind.ObjectMapper json;
    @Autowired com.janmeterai.service.mangalora_services.serviceimpl.ProviderService service;
    final String password = java.util.UUID.randomUUID().toString();
    MockMvc api;
    @BeforeEach void setup() {
        api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    String token(String name)throws Exception{
        var response=api.perform(post("/api/auth/login").contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("username",name,"password",password))))
            .andExpect(status().isOk()).andReturn();
        return "Bearer "+JsonPath.read(response.getResponse().getContentAsString(),"$.accessToken");
    }
    @Test void assignedProfilesCalendarAndPrivacy()throws Exception{
        String hash=new BCryptPasswordEncoder(4).encode(password);
        var provider=users.saveAndFlush(new UserEntity("First","portalfirst","portalfirst@example.org","0000007211",hash,UserRole.SERVICE_PROVIDER));
        users.saveAndFlush(new UserEntity("Other","portalother","portalother@example.org","0000007212",hash,UserRole.SERVICE_PROVIDER));
        String first=token("portalfirst"),other=token("portalother");
        var owner=org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("owner").roles("SUPER_ADMIN");
        String mine="/api/provider/profiles";
        api.perform(get(mine).header("Authorization",first)).andExpect(jsonPath("$").isEmpty());
        for(String name:"HALL PHOTOGRAPHER MEHENDI DECORATORS CATERERS MAKEUP_ARTIST BRIDAL_SERVICES DJ FLORISTS TENT FURNITURE TRANSPORTATION ACCOMMODATION CAKES DESSERTS EVENT_ANCHORS PRINTING_SERVICES FIRECRACKER_SERVICES".split(" ")){
            var profile=service.directory(name).get(0);
            String body=json.writeValueAsString(java.util.Map.of("service",name,"profileId",profile.profileId(),"userId",provider.getId(),"remove",false));
            api.perform(put("/api/provider-links").with(owner).contentType("application/json").content(body)).andExpect(status().isNoContent());
            api.perform(put("/api/provider-links").header("Authorization",other).contentType("application/json").content(body)).andExpect(status().isForbidden());
        }
        var links=service.mine(provider.getId());
        assertEquals(18,links.size());
        for(var link:links){
            api.perform(get(mine+"/"+link.id()).header("Authorization",first)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fields['Internal remarks']").doesNotExist()).andExpect(jsonPath("$.bookings").isEmpty());
        }
        var link=links.get(0);
        String path=mine+"/"+link.id();
        String date=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Kolkata")).plusDays(3).toString();
        String block=path+"/blocks/"+date;
        api.perform(get(path).header("Authorization",other)).andExpect(status().isNotFound());
        api.perform(put(block).param("blocked","true").header("Authorization",other)).andExpect(status().isNotFound());
        api.perform(put("/api/halls/"+link.profileId()).header("Authorization",first).contentType("application/json").content("{}")).andExpect(status().isForbidden());
        String booking=json.writeValueAsString(java.util.Map.of("id",java.util.UUID.randomUUID(),"client","Client","event","Wedding","service",link.service(),"day",date,"status","CONFIRMED","linkId",link.id()));
        api.perform(post("/api/dashboard/bookings").with(owner).contentType("application/json").content(booking)).andExpect(status().isCreated());
        api.perform(put(block).param("blocked","true").header("Authorization",first)).andExpect(status().isNoContent());
        api.perform(get(path).header("Authorization",first)).andExpect(jsonPath("$.blocked[0]").value(date)).andExpect(jsonPath("$.bookings[0].event").value("Wedding"));
        String second=booking.replace(JsonPath.<String>read(booking,"$.id"),java.util.UUID.randomUUID().toString());
        api.perform(post("/api/dashboard/bookings").with(owner).contentType("application/json").content(second)).andExpect(status().is(422));
        api.perform(put(block).param("blocked","false").header("Authorization",first)).andExpect(status().isNoContent());
        api.perform(post("/api/dashboard/bookings").with(owner).contentType("application/json").content(second)).andExpect(status().isCreated());
        var unassigned=java.util.UUID.randomUUID();
        var request=json.writeValueAsString(java.util.Map.of("id",unassigned,"client","Other client","event","Wedding",
            "service",link.service(),"day",date,"status","PENDING"));
        api.perform(post("/api/dashboard/bookings").with(owner).contentType("application/json").content(request)).andExpect(status().isCreated());
        String assign="/api/dashboard/bookings/"+unassigned+"/provider";
        api.perform(put(assign).with(owner).param("linkId",link.id().toString())).andExpect(status().isOk());
        api.perform(put(assign).with(owner).param("linkId",link.id().toString())).andExpect(status().isConflict());
        api.perform(get(path).header("Authorization",first)).andExpect(jsonPath("$.bookings.length()").value(3));
        api.perform(post("/api/provider/account").header("Authorization",first).contentType("application/json")
            .content(json.writeValueAsString(java.util.Map.of("currentPassword",password,"email","portalupdated@example.org","mobile","0000007213"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value("portalupdated@example.org"));
        api.perform(get(path).header("Authorization",first)).andExpect(status().isUnauthorized());
    }
}
