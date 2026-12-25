package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.shared.*;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import java.util.UUID;
import java.time.Instant;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class DeviceSessionTests {
    @Autowired UserRepository users;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    MockMvc api;
    final String name=UUID.randomUUID().toString();
    final String password=UUID.randomUUID().toString();
    UserEntity account;
    record Tokens(String access, String refresh, long expiry, long end) {
        UUID id(){return UUID.fromString(refresh.substring(0,36));}
    }
    @BeforeEach void setup(){
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        account=users.saveAndFlush(new UserEntity("Test",name,name+"@example.org",name.substring(0,12),
                new BCryptPasswordEncoder(4).encode(password),UserRole.APP_USER));
    }
    Tokens pair(String path,String json,int status)throws Exception{
        var reply=api.perform(post("/api/auth/"+path).contentType("application/json").content(json)
                .header("X-Device-Name","Test phone").header("X-Installation-Id",name)).andExpect(status().is(status)).andReturn();
        if(status!=200)return null;
        String body=reply.getResponse().getContentAsString();
        return new Tokens("Bearer "+JsonPath.read(body,"$.accessToken"),JsonPath.read(body,"$.refreshToken"),
                ((Number)JsonPath.read(body,"$.expiresAt")).longValue(),((Number)JsonPath.read(body,"$.refreshExpiresAt")).longValue());
    }
    Tokens login()throws Exception{
        return pair("login","{\"username\":\""+name+"\",\"password\":\""+password+"\"}",200);
    }
    Tokens rotate(Tokens p,int status)throws Exception{
        return pair("refresh","{\"refreshToken\":\""+p.refresh()+"\"}",status);
    }
    void me(Tokens p,int status)throws Exception{
        api.perform(get("/api/auth/me").header("Authorization",p.access())).andExpect(status().is(status));
    }
    @Test void rotationAndReuse()throws Exception{
        Tokens first=login(),other=login();
        long now=Instant.now().getEpochSecond();
        assertEquals(900,first.expiry()-now,3);
        assertEquals(2592000,first.end()-now,3);
        String digest=db.queryForObject("select current_hash from device_sessions where id=?",String.class,first.id());
        assertNotEquals(first.refresh(),digest);assertEquals(64,digest.length());
        Tokens second=rotate(first,200),third=rotate(second,200);
        assertNotEquals(first.refresh(),second.refresh());assertEquals(first.end(),third.end());
        me(third,200);
        rotate(first,401);me(third,401);rotate(third,401);me(other,200);
    }
    @Test void deviceIsolationAndLogout()throws Exception{
        Tokens phone=login(),tablet=login();
        api.perform(get("/api/auth/sessions").header("Authorization",phone.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].currentHash").doesNotExist());
        api.perform(delete("/api/auth/sessions/"+tablet.id()).header("Authorization",phone.access()))
                .andExpect(status().isNoContent());
        me(tablet,401);rotate(tablet,401);me(phone,200);
        api.perform(post("/api/auth/logout").header("Authorization",phone.access())).andExpect(status().isNoContent());
        rotate(phone,401);me(phone,401);
    }
    @Test void expiryAndDeactivation()throws Exception{
        Tokens old=login();
        db.update("update device_sessions set expires_at=? where id=?",java.sql.Timestamp.from(Instant.EPOCH),old.id());
        rotate(old,401);
        Tokens fresh=login();account.setActive(false);users.saveAndFlush(account);
        rotate(fresh,401);me(fresh,401);
    }
    @Test void credentialChange()throws Exception{
        Tokens old=login();account.changeLogin(name,account.getEmail(),new BCryptPasswordEncoder(4).encode("replacement"));
        users.saveAndFlush(account);me(old,401);rotate(old,401);
    }
    @Test void historyPersistsWithoutSecrets()throws Exception{
        Tokens phone=login(),tablet=login();
        pair("login","{\"username\":\""+name+"\",\"password\":\"incorrect\"}",401);
        api.perform(post("/api/auth/logout").header("Authorization",tablet.access())).andExpect(status().isNoContent());
        var result=api.perform(get("/api/auth/history").header("Authorization",phone.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[1].status").value("LOGOUT"))
                .andExpect(jsonPath("$[1].ended").isNotEmpty())
                .andExpect(jsonPath("$[1].durationSeconds").isNumber())
                .andExpect(jsonPath("$[1].newDevice").value(false))
                .andExpect(jsonPath("$[2].newDevice").value(true))
                .andExpect(jsonPath("$[2].current").value(true))
                .andExpect(jsonPath("$[2].ip").isNotEmpty()).andReturn();
        String body=result.getResponse().getContentAsString();
        assertFalse(body.contains(phone.refresh())||body.contains("currentHash")||body.contains(password));
        api.perform(get("/api/users/"+account.getId()+"/history").header("Authorization",phone.access()))
                .andExpect(status().isForbidden());
    }
    @Test void reportingIsScopedAndRevokesOtherDevice()throws Exception{
        Tokens phone=login(),other=login();
        api.perform(get("/api/auth/me").header("Authorization",phone.access()))
                .andExpect(header().string("X-Later-Login",other.id().toString()));
        api.perform(get("/api/auth/me").header("Authorization",other.access()))
                .andExpect(header().doesNotExist("X-Later-Login"));
        api.perform(post("/api/auth/history/"+UUID.randomUUID()+"/report").header("Authorization",phone.access()))
                .andExpect(status().isNotFound());
        api.perform(post("/api/auth/history/"+phone.id()+"/report").header("Authorization",phone.access()))
                .andExpect(status().isBadRequest());
        api.perform(post("/api/auth/history/"+other.id()+"/report").header("Authorization",phone.access()))
                .andExpect(status().isNoContent());
        me(other,401);rotate(other,401);
        api.perform(get("/api/auth/history").header("Authorization",phone.access()))
                .andExpect(jsonPath("$[0].reported").value(true)).andExpect(jsonPath("$[0].status").value("REPORTED"));
    }
}
