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
class LoginApiTests {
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
    @Test void seedAndUniqueOwner() {
        var owner = users.findByUsername("ananddikule").orElseThrow();
        assertEquals(UserRole.SUPER_ADMIN, owner.getRole());
        assertTrue(owner.isActive());
        assertTrue(owner.passwordHash().startsWith("$2"));
        assertThrows(DataIntegrityViolationException.class, () -> users.saveAndFlush(new UserEntity(
                "Other", "other", "other@example.org", "0000000000", owner.passwordHash(), UserRole.SUPER_ADMIN)));
    }
    @Test void jwtAccess() throws Exception {
        var user = users.saveAndFlush(new UserEntity("Sample", "sample", "sample@example.org",
                "0000000001", new BCryptPasswordEncoder().encode(password), UserRole.ADMIN));
        login("missing",401);
        api.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
        String token=login("SAMPLE@example.org",200);
        api.perform(get("/api/auth/me").header("Authorization",token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("ADMIN")).andExpect(jsonPath("$.passwordHash").doesNotExist());
        api.perform(get("/api/auth/me").header("Authorization",token+"bad")).andExpect(status().isUnauthorized());
        api.perform(get("/api/users").header("Authorization",token)).andExpect(status().isOk());
        for(String method:new String[]{"PUT","DELETE","POST"})
            api.perform(request(org.springframework.http.HttpMethod.valueOf(method),"/api/users/"+user.getId())
                    .header("Authorization",token)).andExpect(status().isForbidden());
        api.perform(post("/api/auth/logout").header("Authorization",token)).andExpect(status().isNoContent());
        api.perform(get("/api/auth/me").header("Authorization",token)).andExpect(status().isUnauthorized());
        token=login("sample",200);
        user=users.findByUsername("sample").orElseThrow();
        user.setActive(false); users.saveAndFlush(user);
        api.perform(get("/api/auth/me").header("Authorization",token)).andExpect(status().isUnauthorized());
        login("sample",401);
    }
    @Test void publicRegistrationCannotGrantPrivileges() throws Exception {
        var start=api.perform(post("/api/auth/register").contentType("application/json").content("""
                {"username":"client","password":"%s","email":"client@example.org","mobile":"0000000002",
                "fullName":"Client","role":"SUPER_ADMIN"}
                """.formatted(password))).andExpect(status().isAccepted()).andExpect(jsonPath("$.accessToken").doesNotExist()).andReturn();
        String id=JsonPath.read(start.getResponse().getContentAsString(),"$.challengeId");
        assertTrue(users.findByUsername("client").isEmpty());
        var uuid=java.util.UUID.fromString(id);
        String verify="/api/auth/register/verify";
        var mapper=context.getBean(tools.jackson.databind.ObjectMapper.class);
        api.perform(post(verify).contentType("application/json").content(mapper.writeValueAsString(java.util.Map.of(
            "challengeId",id,"otp","000000","emailOtp","000000")))).andExpect(status().is(422));
        api.perform(post("/api/auth/register/resend").contentType("application/json")
            .content(mapper.writeValueAsString(java.util.Map.of("challengeId",id)))).andExpect(status().isTooManyRequests());
        String key=context.getEnvironment().getRequiredProperty("manglora.otp.key");
        String body=mapper.writeValueAsString(java.util.Map.of("challengeId",id,
            "otp",RegistrationOtp.code(key,uuid,1,RegistrationOtp.Channel.WHATSAPP),
            "emailOtp",RegistrationOtp.code(key,uuid,1,RegistrationOtp.Channel.EMAIL)));
        api.perform(post(verify).contentType("application/json").content(body)).andExpect(status().isOk())
            .andExpect(jsonPath("$.user.role").value("APP_USER")).andExpect(jsonPath("$.refreshToken").exists());
        api.perform(post(verify).contentType("application/json").content(body)).andExpect(status().isGone());
    }
    @Test void serviceProviderCannotAccessUsers() throws Exception {
        users.saveAndFlush(new UserEntity("Vendor","provider","vendor@example.org","0000000003",
                new BCryptPasswordEncoder().encode(password),UserRole.SERVICE_PROVIDER));
        api.perform(get("/api/users").header("Authorization",login("provider",200))).andExpect(status().isForbidden());
    }
    @Test @org.springframework.transaction.annotation.Transactional
    void ownerCanCreateAndDeactivateProvider() throws Exception {
        var owner=users.findByUsername("ananddikule").orElseThrow();
        owner.changeLogin(owner.getUsername(),owner.getEmail(),new BCryptPasswordEncoder().encode(password));
        users.saveAndFlush(owner);
        String bearer=login(owner.getUsername(),200);
        String body="""
                {"fullName":"Vendor Two","username":"vendor2","mobile":"0000000004","email":"v2@example.org",
                 "role":"SERVICE_PROVIDER","password":"%s","active":true}
                """.formatted(password);
        var response=api.perform(post("/api/users").header("Authorization",bearer)
                .contentType("application/json").content(body)).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("SERVICE_PROVIDER")).andReturn();
        String id=JsonPath.read(response.getResponse().getContentAsString(),"$.id");
        String provider=login("vendor2",200);
        api.perform(get("/api/users/"+id+"/history").header("Authorization",bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].status").value("ACTIVE"));
        api.perform(get("/api/users/"+owner.getId()+"/history").header("Authorization",provider))
                .andExpect(status().isForbidden());
        api.perform(put("/api/users/"+id).header("Authorization",bearer)
                .contentType("application/json").content(body.replace("true","false"))).andExpect(status().isOk());
        api.perform(get("/api/auth/me").header("Authorization",provider)).andExpect(status().isUnauthorized());
    }
    @Test void adminCanOnlyUpdateOwnSettings() throws Exception {
        var staff=users.saveAndFlush(new UserEntity("Staff","staff","staff@example.org","0000000008",
                new BCryptPasswordEncoder(4).encode(password),UserRole.ADMIN));
        var owner=users.findByUsername("ananddikule").orElseThrow();
        String bearer=login("staff",200);
        String body="""
                {"id":"%s","role":"SUPER_ADMIN","username":"staff2","fullName":"Staff Two",
                "email":"staff2@example.org","mobile":"0000000009","currentPassword":"%s"}
                """;
        api.perform(post("/api/auth/account").header("Authorization",bearer).contentType("application/json")
                .content(body.formatted(owner.getId(),"wrong"))).andExpect(status().isForbidden());
        var result=api.perform(post("/api/auth/account").header("Authorization",bearer).contentType("application/json")
                .content(body.formatted(owner.getId(),password))).andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andExpect(jsonPath("$.user.mobile").value("0000000009")).andReturn();
        assertEquals(staff.getId(),users.findByUsername("staff2").orElseThrow().getId());
        assertEquals(owner.getId(),users.findByUsername("ananddikule").orElseThrow().getId());
        api.perform(get("/api/auth/me").header("Authorization",bearer)).andExpect(status().isUnauthorized());
        String refreshed="Bearer "+JsonPath.read(result.getResponse().getContentAsString(),"$.accessToken");
        api.perform(post("/api/auth/account").header("Authorization",refreshed).contentType("application/json")
                .content("{\"currentPassword\":\""+password+"\",\"newPassword\":\""+password+"x\"}"))
                .andExpect(status().isOk());
        login("staff2",401);
    }
    @Test void providerCannotUseAdminSettings() throws Exception {
        users.saveAndFlush(new UserEntity("Service","service","service@example.org","0000000010",
                new BCryptPasswordEncoder(4).encode(password),UserRole.SERVICE_PROVIDER));
        api.perform(post("/api/auth/account").header("Authorization",login("service",200))
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
    }

    @Test @org.springframework.transaction.annotation.Transactional
    void scopedDirectoriesAndIndependentStatus() throws Exception {
        var encoder=new BCryptPasswordEncoder();
        var owner=users.findByUsername("ananddikule").orElseThrow();
        owner.changeLogin(owner.getUsername(),owner.getEmail(),encoder.encode(password));
        users.saveAndFlush(owner);
        var client=users.saveAndFlush(new UserEntity("Client","scopeclient","scope@example.org",
            "0000000241",encoder.encode(password),UserRole.APP_USER));
        users.saveAndFlush(new UserEntity("Staff","scopestaff","staffscope@example.org",
            "0000000242",encoder.encode(password),UserRole.ADMIN));
        var token=login(owner.getUsername(),200);
        var admin=login("scopestaff",200);
        var old=login("scopeclient",200);
        for(boolean clients:new boolean[]{true,false}){
            api.perform(get("/api/users?clients="+clients).header("Authorization",admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == '"+(clients?"scopeclient":"scopestaff")+"')]").isNotEmpty())
                .andExpect(jsonPath("$[?(@.username == '"+(clients?"scopestaff":"scopeclient")+"')]").isEmpty())
                .andExpect(jsonPath("$[*].passwordHash").doesNotExist());
        }
        String url="/api/users/"+client.getId()+"/status";
        String off="{\"active\":false}";
        api.perform(put(url).header("Authorization",admin).contentType("application/json").content(off))
            .andExpect(status().isForbidden());
        api.perform(put("/api/users/"+owner.getId()+"/status").header("Authorization",token)
            .contentType("application/json").content(off)).andExpect(status().isBadRequest());
        for(boolean active:new boolean[]{false,true})
            api.perform(put(url).header("Authorization",token).contentType("application/json")
                .content("{\"active\":"+active+"}")).andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(active)).andExpect(jsonPath("$.email").value("scope@example.org"));
        api.perform(get("/api/auth/me").header("Authorization",old)).andExpect(status().isUnauthorized());
        login("scopeclient",200);
    }
}
