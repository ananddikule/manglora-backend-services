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
class ManagerTests {
    @Autowired UserRepository users;
    @Autowired WebApplicationContext context;
    final String password = java.util.UUID.randomUUID().toString();
    MockMvc api;
    @BeforeEach void setup() {
        api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }
    String login(String name, int status) throws Exception {
        var result=api.perform(post("/api/auth/login").contentType("application/json")
                .content("{\"username\":\""+name+"\",\"password\":\""+password+"\"}"))
                .andExpect(status().is(status)).andReturn();
        assertNull(result.getRequest().getSession(false));
        return status==200?"Bearer "+JsonPath.read(result.getResponse().getContentAsString(),"$.accessToken"):"";
    }
    @Test @org.springframework.transaction.annotation.Transactional
    void assignedOnlyAndPasswordOnly()throws Exception{
        var manager=users.saveAndFlush(new UserEntity("Manager","eventstaff","eventstaff@example.org","0000004312",
            new BCryptPasswordEncoder(4).encode(password),UserRole.EVENT_MANAGER));
        String bearer=login("eventstaff",200);
        var owner=org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user("owner").roles("SUPER_ADMIN");
        String id=java.util.UUID.randomUUID().toString();
        String path="/api/dashboard/bookings",assign=path+"/"+id+"/manager",calendar="/api/manager/calendar";
        String body="""
            {"client":"Example","event":"Wedding","service":"HALL","day":"2099-01-01","status":"PENDING","id":"%s"}
            """;
        for(String key:java.util.List.of(id,java.util.UUID.randomUUID().toString()))
            api.perform(post(path).with(owner).contentType("application/json").content(body.formatted(key))).andExpect(status().isCreated());
        api.perform(get(calendar).header("Authorization",bearer)).andExpect(jsonPath("$").isEmpty());
        api.perform(put(assign).header("Authorization",bearer).param("managerId",manager.getId().toString())).andExpect(status().isForbidden());
        api.perform(put(assign).with(owner).param("managerId",manager.getId().toString())).andExpect(status().isOk());
        api.perform(get(calendar).header("Authorization",bearer)).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].event").value("Wedding"));
        api.perform(get(path).header("Authorization",bearer)).andExpect(status().isForbidden());
        String update="/api/manager/password";
        String change="{\"currentPassword\":\""+password+"\",\"newPassword\":\""+password+"x\"}";
        for(String key:java.util.List.of("mobile","username","email","fullName"))
            api.perform(post(update).header("Authorization",bearer).contentType("application/json")
                .content(change.replace("}",",\""+key+"\":\"changed\"}"))).andExpect(status().isBadRequest());
        api.perform(post("/api/auth/account").header("Authorization",bearer).contentType("application/json").content(change))
            .andExpect(status().isForbidden());
        api.perform(post(update).header("Authorization",bearer).contentType("application/json").content(change))
            .andExpect(status().isOk()).andExpect(jsonPath("$.user.username").value("eventstaff"))
            .andExpect(jsonPath("$.user.mobile").value("0000004312"));
        api.perform(get(calendar).header("Authorization",bearer)).andExpect(status().isUnauthorized());
        login("eventstaff",401);
    }
}
