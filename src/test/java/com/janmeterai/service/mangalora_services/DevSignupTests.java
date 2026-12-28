package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.auth.JwtAccess;
import com.janmeterai.service.mangalora_services.repository.UserRepository;
import com.janmeterai.service.mangalora_services.service.DeviceSessions;
import com.janmeterai.service.mangalora_services.serviceimpl.SignupService;
import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@ActiveProfiles("dev")
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:devsignup;MODE=PostgreSQL;DB_CLOSE_DELAY=-1"})
class DevSignupTests {
    @Test void demoCanLoginAsClient(@Autowired com.janmeterai.service.mangalora_services.service.LoginService login) throws Exception {
        var reply=login.login(new com.janmeterai.service.mangalora_services.model.Credentials("demo.client","Manglora@123"),"test");
        assertEquals("APP_USER",reply.user().role().name());
        assertNotNull(reply.accessToken());
    }
    @Autowired SignupService service;
    @Autowired JdbcTemplate db;
    @Autowired UserRepository users;
    @Autowired DeviceSessions sessions;
    @Autowired JwtAccess tokens;

    private SignupService signup(Boolean optIn,String... profiles){
        var env=new MockEnvironment().withProperty("manglora.otp.key","AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=");
        env.setActiveProfiles(profiles);
        if(optIn!=null)env.setProperty("manglora.otp.test-mode",optIn.toString());
        return new SignupService(db,users,sessions,tokens,env);
    }

    @Test @Transactional
    void kubernetesDevRequiresOptInAndReplacesRatherThanDowngradesRealChallenges() throws Exception {
        var details=new Details(null,"Test Client","9000000125","profiletest@example.org",UUID.randomUUID().toString(),null,null);
        var delivery=signup(null,"dev","kubernetes");
        var test=signup(true,"kubernetes","dev");
        var real=delivery.start(details,"localhost");
        assertTrue(real.emailRequired());
        var zeros=new SignupService.Verification(real.challengeId(),"000000","000000");
        assertThrows(SignupService.InvalidCode.class,()->delivery.verify(zeros,"phone"));
        assertEquals(410,assertThrows(ResponseStatusException.class,()->test.verify(zeros,"phone")).getStatusCode().value());
        var fresh=test.start(details,"localhost");
        assertNotEquals(real.challengeId(),fresh.challengeId());
        assertFalse(fresh.emailRequired());
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM signup_outbox",Integer.class));
        var code=new SignupService.Verification(fresh.challengeId(),"000000",null);
        for(var other:java.util.List.of(delivery,signup(false,"dev","kubernetes"),signup(true,"production"),
                signup(true,"dev","kubernetes","production"),signup(true,"dev","production"),
                signup(true,"kubernetes"),signup(true))){
            assertEquals(410,assertThrows(ResponseStatusException.class,()->other.verify(code,"phone")).getStatusCode().value());
        }
        assertNotNull(test.verify(code,"phone").accessToken());
    }

    @Test void registrationWithOnlyContactAndPasswordUsesDevOtpThenEmailOrMobile(
            @Autowired WebApplicationContext context) throws Exception {
        var api=MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        String password=UUID.randomUUID().toString();
        String request="""
                {"fullName":"New Customer","mobile":"9000000124","email":"NewSignUp@example.org","password":"%s"}
                """.formatted(password);
        var challenge=api.perform(post("/api/auth/register").contentType("application/json").content(request))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.emailRequired").value(false))
                .andExpect(jsonPath("$.accessToken").doesNotExist()).andExpect(jsonPath("$.otp").doesNotExist())
                .andReturn().getResponse().getContentAsString();
        String id=JsonPath.read(challenge,"$.challengeId");
        String verify="{\"challengeId\":\""+id+"\",\"otp\":\"000000\"}";
        String login="{\"username\":\"%s\",\"password\":\""+password+"\"}";
        api.perform(post("/api/auth/login").contentType("application/json").content(login.formatted("9000000124")))
                .andExpect(status().isUnauthorized());
        var reply=api.perform(post("/api/auth/register/verify").contentType("application/json").content(verify))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("APP_USER"))
                .andExpect(jsonPath("$.user.fullName").value("New Customer"))
                .andExpect(jsonPath("$.user.mobile").value("+919000000124"))
                .andExpect(jsonPath("$.user.email").value("newsignup@example.org"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty()).andReturn().getResponse().getContentAsString();
        String userId=JsonPath.read(reply,"$.user.id");
        String internal=JsonPath.read(reply,"$.user.username");
        assertTrue(internal.matches("client_[0-9a-f]{32}"));
        api.perform(post("/api/auth/login").contentType("application/json").content(login.formatted(internal)))
                .andExpect(status().isUnauthorized());
        for(String credential:java.util.List.of("9000000124","919000000124","+91 90000-00124","NEWSIGNUP@EXAMPLE.ORG"))
            api.perform(post("/api/auth/login").contentType("application/json").content(login.formatted(credential)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.user.id").value(userId));
        api.perform(post("/api/auth/register/verify").contentType("application/json").content(verify))
                .andExpect(status().isGone());
        api.perform(post("/api/auth/register").contentType("application/json")
                .content(request.replace("9000000124","+919000000124").replace("NewSignUp","Duplicate")))
                .andExpect(status().isConflict());
    }
    @Test void devOnlyCodeRequiresPendingRegistration() throws Exception {
        var challenge=service.start(new Details("devclient","Dev Client","9000000123","devclient@example.org",
                java.util.UUID.randomUUID().toString(),null,null),"localhost");
        assertFalse(challenge.emailRequired());
        var id=challenge.challengeId();
        assertEquals(0,db.queryForObject("SELECT COUNT(*) FROM signup_outbox",Integer.class));
        assertThrows(SignupService.InvalidCode.class,()->service.verify(new SignupService.Verification(id,"111111",null),"test"));
        assertEquals(1,db.queryForObject("SELECT attempts FROM pending_signup WHERE id=?",Integer.class,id));
        assertNotNull(service.verify(new SignupService.Verification(id,"000000",null),"test").accessToken());
    }
}
