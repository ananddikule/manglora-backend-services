package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.serviceimpl.SignupService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;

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
