package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.auth.JwtAccess;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.shared.UserEntity;
import com.janmeterai.service.shared.UserRole;
import com.jayway.jsonpath.JsonPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@Transactional
class DeviceHistoryTests {
    private static final String HISTORY="/api/auth/history";
    @Autowired UserRepository users;
    @Autowired WebApplicationContext context;
    @Autowired JdbcTemplate db;
    @Autowired JwtAccess tokens;
    @Autowired DeviceSessions sessions;
    MockMvc api;
    UserEntity user;
    String bearer;
    final UUID phone=UUID.randomUUID();
    final Instant past=Instant.now().minusSeconds(3600);

    @BeforeEach void setup() throws Exception {
        api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String name=UUID.randomUUID().toString(),password=UUID.randomUUID().toString();
        user=users.saveAndFlush(new UserEntity("Test",name,name+"@example.org",name.substring(0,12),
                new BCryptPasswordEncoder(4).encode(password),UserRole.APP_USER));
        var response=api.perform(post("/api/auth/login").contentType("application/json")
                .header("X-Installation-Id",phone).header("X-Device-Name","Same model")
                .content("{\"username\":\""+name+"\",\"password\":\""+password+"\"}"))
                .andExpect(status().isOk()).andReturn().getResponse();
        bearer="Bearer "+JsonPath.read(response.getContentAsString(),"$.accessToken");
    }

    private UUID attempt(UUID owner, UUID installation, Instant at) {
        UUID id=UUID.randomUUID();
        db.update("""
                insert into login_history(id,user_id,device_name,installation,event_type,new_device,signed_in_at)
                values (?,?,'Same model',?,'FAILED',false,?)
                """,id,owner,installation,Timestamp.from(at));
        return id;
    }

    @Test void summaryGroupsBeforePagingAndKeepsPriorWarnings() throws Exception {
        UUID old=attempt(user.getId(),phone,past);
        db.update("""
                update login_history set event_type='LOGIN',expires_at=?,ended_at=?,end_reason='TOKEN_REUSE',
                    reported_at=? where id=?
                """,Timestamp.from(past.plusSeconds(30)),Timestamp.from(past.plusSeconds(10)),
                Timestamp.from(past.plusSeconds(15)),old);
        for(int i=1;i<=26;i++)attempt(user.getId(),phone,past.plusSeconds(i));
        UUID expired=attempt(user.getId(),UUID.randomUUID(),past);
        db.update("update login_history set event_type='LOGIN',expires_at=? where id=?",
                Timestamp.from(past.plusSeconds(45)),expired);
        UUID latest=attempt(user.getId(),phone,Instant.now().plusSeconds(1));
        var result=api.perform(get(HISTORY+"?grouped=true").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].id").value(latest.toString()))
                .andExpect(jsonPath("$[0].started").isNotEmpty())
                .andExpect(jsonPath("$[0].status").value("FAILED"))
                .andExpect(jsonPath("$[0].current").value(true))
                .andExpect(jsonPath("$[0].activityCount").value(29))
                .andExpect(jsonPath("$[0].activeCount").value(1))
                .andExpect(jsonPath("$[0].failedCount").value(27))
                .andExpect(jsonPath("$[0].reportedCount").value(1))
                .andExpect(jsonPath("$[0].tokenReuseCount").value(1))
                .andExpect(jsonPath("$[1].current").value(false))
                .andExpect(jsonPath("$[1].activeCount").value(0))
                .andExpect(jsonPath("$[1].status").value("EXPIRED")).andReturn();
        assertFalse(result.getResponse().getContentAsString().contains(phone.toString()));
        String detail=HISTORY+"?device="+latest;
        api.perform(get(detail).header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(25))
                .andExpect(jsonPath("$[0].id").value(latest.toString()))
                .andExpect(jsonPath("$[1].current").value(true));
        attempt(user.getId(),phone,Instant.now().plusSeconds(60));
        api.perform(get(detail+"&page=1").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[3].id").value(old.toString()))
                .andExpect(jsonPath("$[3].reported").value(true))
                .andExpect(jsonPath("$[3].durationSeconds").value(10))
                .andExpect(jsonPath("$[3].status").value("TOKEN_REUSE"));
    }

    @Test void missingInstallationsStaySeparateEvenIfAnInstallationMatchesAnEventId() throws Exception {
        UUID legacy=attempt(user.getId(),null,past);
        attempt(user.getId(),null,past);
        attempt(user.getId(),legacy,past);
        api.perform(get(HISTORY+"?grouped=true").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(4));
        api.perform(get(HISTORY+"?device="+legacy).header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(legacy.toString()));
    }

    @Test void anotherAccountsDeviceCanOnlyBeInspectedByTheOwnerOrSuperAdmin() throws Exception {
        var owner=users.findByUsername("ananddikule").orElseThrow();
        UUID foreign=attempt(owner.getId(),phone,past),local=attempt(user.getId(),phone,past);
        String inspect="/api/users/"+user.getId()+"/history";
        for(String query:new String[]{"?grouped=true","?device="+local}){
            api.perform(get(HISTORY+query)).andExpect(status().isUnauthorized());
            api.perform(get(inspect+query).header("Authorization",bearer)).andExpect(status().isForbidden());
        }
        api.perform(get(HISTORY+"?device="+foreign).header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        String admin="Bearer "+tokens.issue(sessions.open(owner,"Test","LOGIN")).accessToken();
        api.perform(get(inspect+"?grouped=true").header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].activityCount").value(2))
                .andExpect(jsonPath("$[0].current").value(false));
        api.perform(get(inspect+"?device="+local).header("Authorization",admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(local.toString()));
    }

    @Test void devicePaginationAndRequestValidation() throws Exception {
        for(int i=0;i<25;i++)attempt(user.getId(),UUID.randomUUID(),past.plusSeconds(i));
        api.perform(get(HISTORY+"?grouped=true&page=0").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(25));
        api.perform(get(HISTORY+"?grouped=true&page=1").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        for(String query:new String[]{"grouped=true&page=-1","device="+phone+"&page=-1","grouped=true&device="+phone})
            api.perform(get(HISTORY+"?"+query).header("Authorization",bearer)).andExpect(status().isBadRequest());
    }
}
