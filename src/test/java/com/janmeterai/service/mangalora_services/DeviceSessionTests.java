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
        return pair(path,json,status,name);
    }
    Tokens pair(String path,String json,int status,String installation)throws Exception{
        var reply=api.perform(post("/api/auth/"+path).contentType("application/json").content(json)
                .header("X-Device-Name","Test phone").header("X-Installation-Id",installation)).andExpect(status().is(status)).andReturn();
        if(status!=200)return null;
        String body=reply.getResponse().getContentAsString();
        return new Tokens("Bearer "+JsonPath.read(body,"$.accessToken"),JsonPath.read(body,"$.refreshToken"),
                ((Number)JsonPath.read(body,"$.expiresAt")).longValue(),((Number)JsonPath.read(body,"$.refreshExpiresAt")).longValue());
    }
    Tokens login()throws Exception{
        return login(name);
    }
    Tokens login(String installation)throws Exception{
        return pair("login","{\"username\":\""+name+"\",\"password\":\""+password+"\"}",200,installation);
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
        String tabletInstallation=UUID.randomUUID().toString();
        Tokens phone=login(),secondPhoneSession=login(),firstTabletSession=login(tabletInstallation),tablet=login(tabletInstallation);
        Instant seen=Instant.now().plusSeconds(2).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        db.update("update login_history set last_seen_at=? where id=?",java.sql.Timestamp.from(seen),firstTabletSession.id());
        api.perform(get("/api/auth/sessions").header("Authorization",phone.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(phone.id().toString()))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].sessionCount").value(2))
                .andExpect(jsonPath("$[1].id").value(tablet.id().toString()))
                .andExpect(jsonPath("$[1].current").value(false))
                .andExpect(jsonPath("$[1].sessionCount").value(2))
                .andExpect(jsonPath("$[1].lastUsedAt").value(seen.toString()))
                .andExpect(jsonPath("$[1].installation").doesNotExist())
                .andExpect(jsonPath("$[0].currentHash").doesNotExist());
        api.perform(delete("/api/auth/sessions/"+tablet.id()).header("Authorization",phone.access())
                        .header("X-Installation-Id",name))
                .andExpect(status().isNoContent());
        me(tablet,401);rotate(tablet,401);me(firstTabletSession,401);rotate(firstTabletSession,401);
        me(phone,200);me(secondPhoneSession,200);
        api.perform(post("/api/auth/logout").header("Authorization",secondPhoneSession.access())).andExpect(status().isNoContent());
        rotate(phone,401);me(phone,401);me(secondPhoneSession,401);
        for(Tokens token:new Tokens[]{phone,secondPhoneSession,firstTabletSession,tablet}){
            assertEquals(token==phone||token==secondPhoneSession?"LOGOUT":"REMOTE_LOGOUT",
                    db.queryForObject("select end_reason from login_history where id=? and ended_at is not null",String.class,token.id()));
        }
    }
    @Test void explicitLogoutOfCurrentDeviceIncludesEvenANewerSession()throws Exception{
        Tokens current=login(),newer=login(),other=login(UUID.randomUUID().toString());
        api.perform(delete("/api/auth/sessions/"+current.id()).header("Authorization",current.access()))
                .andExpect(status().isNoContent());
        me(current,401);me(newer,401);rotate(newer,401);me(other,200);
        for(Tokens token:new Tokens[]{current,newer})
            assertEquals("LOGOUT",db.queryForObject("select end_reason from login_history where id=?",String.class,token.id()));
    }
    @Test void legacySessionsAreIndependentOfLabelsAndInstallationCollisions()throws Exception{
        Tokens legacy=login("unknown"),another=login("unknown"),known=login(legacy.id().toString());
        db.update("delete from login_history where id=?",another.id());
        api.perform(get("/api/auth/sessions").header("Authorization",known.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3));
        api.perform(delete("/api/auth/sessions/"+legacy.id()).header("Authorization",known.access()))
                .andExpect(status().isNoContent());
        me(legacy,401);me(another,200);me(known,200);
        api.perform(post("/api/auth/logout").header("Authorization",another.access())).andExpect(status().isNoContent());
        me(another,401);me(known,200);
    }
    @Test void foreignAndStaleDeviceIdsCannotRevokeActiveSessions()throws Exception{
        String other=UUID.randomUUID().toString();
        users.saveAndFlush(new UserEntity("Other",other,other+"@example.org",other.substring(0,12),
                new BCryptPasswordEncoder(4).encode(password),UserRole.APP_USER));
        Tokens foreign=pair("login","{\"username\":\""+other+"\",\"password\":\""+password+"\"}",200);
        Tokens stale=login(),phone=login(),tablet=login(UUID.randomUUID().toString());
        db.update("update device_sessions set expires_at=? where id=?",java.sql.Timestamp.from(Instant.EPOCH),stale.id());
        api.perform(get("/api/auth/sessions").header("Authorization",phone.access()))
                .andExpect(jsonPath("$[0].sessionCount").value(1));
        for(Tokens invalid:new Tokens[]{foreign,stale}){
            api.perform(delete("/api/auth/sessions/"+invalid.id()).header("Authorization",tablet.access()))
                    .andExpect(status().isNoContent());
            me(phone,200);me(foreign,200);
        }
        api.perform(delete("/api/auth/sessions/"+phone.id()).header("Authorization",tablet.access()))
                .andExpect(status().isNoContent());
        me(phone,401);me(foreign,200);me(tablet,200);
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
        // A delayed logout from this installation must not sign out a subsequent login.
        Tokens previous=login(),phone=login();
        pair("login","{\"username\":\""+name+"\",\"password\":\"incorrect\"}",401);
        api.perform(post("/api/auth/logout").header("Authorization",previous.access())).andExpect(status().isNoContent());
        me(previous,401);
        var result=api.perform(get("/api/auth/history").header("Authorization",phone.access()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[1].status").value("ACTIVE"))
                .andExpect(jsonPath("$[1].current").value(true))
                .andExpect(jsonPath("$[1].durationSeconds").isNumber())
                .andExpect(jsonPath("$[1].newDevice").value(false))
                .andExpect(jsonPath("$[2].status").value("LOGOUT"))
                .andExpect(jsonPath("$[2].ended").isNotEmpty())
                .andExpect(jsonPath("$[2].newDevice").value(true))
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
