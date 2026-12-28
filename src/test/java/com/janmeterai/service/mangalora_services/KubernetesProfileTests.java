package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.model.Details;
import com.janmeterai.service.mangalora_services.serviceimpl.SignupService;
import com.janmeterai.service.shared.RegistrationOtp;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.*;

@ActiveProfiles({"dev", "kubernetes"})
@SpringBootTest(properties = {
        "MANGLORA_DB_URL=jdbc:h2:mem:kubeprofile;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "MANGLORA_DB_USER=sa",
        "MANGLORA_DB_PASSWORD=test-only",
        "MANGLORA_DB_POOL=3",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "MANGLORA_KAFKA_SERVERS=localhost:19092",
        "MANGLORA_OTP_KEY=AgICAgICAgICAgICAgICAgICAgICAgICAgICAgICAgI=",
        "MANGLORA_JWT_SECRET=AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=",
        "MANGLORA_OTP_EMAIL_ENABLED=true",
        // Exercise real delivery even when Jenkins enables the shared OTP for its dev deployment.
        "manglora.otp.test-mode=false",
        "manglora.otp.publish=false",
        "PLANNER_AI_ENABLED=false"
})
class KubernetesProfileTests {
    @Autowired JdbcTemplate db;
    @Autowired Environment env;

    @Test void loadsClusterPropertiesAndExcludesDemoData(@Autowired HikariDataSource pool) {
        assertEquals("/manglora-service", env.getRequiredProperty("server.servlet.context-path"));
        assertEquals("MangloraDev", pool.getPoolName());
        assertEquals(3, pool.getMaximumPoolSize());
        assertEquals(env.getRequiredProperty("MANGLORA_DB_URL"), pool.getJdbcUrl());
        assertEquals("localhost:19092", env.getRequiredProperty("spring.kafka.bootstrap-servers"));
        assertEquals("schema", env.getRequiredProperty("spring.liquibase.contexts"));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM hall_profiles", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM caterer_profiles", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM databasechangelog WHERE id='076-omerga-snack-plates'", Integer.class));
        assertEquals(0, db.queryForObject("SELECT COUNT(*) FROM app_users WHERE username='demo.client'", Integer.class));
    }

    @Test void clusterSignupQueuesBothChannelsAndRejectsLocalShortcut(@Autowired SignupService service)
            throws Exception {
        var challenge = service.start(new Details("kubeclient", "Cluster Client", "9000000192",
                "cluster@example.org", UUID.randomUUID().toString(), null, null), "localhost");
        UUID id = challenge.challengeId();
        assertTrue(challenge.emailRequired());
        assertEquals(List.of("EMAIL", "WHATSAPP"), db.queryForList(
                "SELECT channel FROM signup_outbox WHERE signup_id=? ORDER BY channel", String.class, id));
        assertThrows(SignupService.InvalidCode.class, () ->
                service.verify(new SignupService.Verification(id, "000000", "000000"), "test"));

        String key = env.getRequiredProperty("MANGLORA_OTP_KEY");
        var verification = new SignupService.Verification(id,
                RegistrationOtp.code(key, id, 1, RegistrationOtp.Channel.WHATSAPP),
                RegistrationOtp.code(key, id, 1, RegistrationOtp.Channel.EMAIL));
        assertNotNull(service.verify(verification, "test").accessToken());
    }
}
