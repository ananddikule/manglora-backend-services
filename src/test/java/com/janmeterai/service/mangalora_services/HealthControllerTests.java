package com.janmeterai.service.mangalora_services;

import com.janmeterai.service.mangalora_services.controller.HealthController;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
class HealthControllerTests {
    @Test
    void publicReadinessCheck(@Autowired WebApplicationContext context) throws Exception {
        var api = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        api.perform(get("/manglora-service/health/check").contextPath("/manglora-service"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().string("{\"status\":\"UP\"}"));
        api.perform(post("/health/check")).andExpect(status().isUnauthorized());
        api.perform(get("/api/users")).andExpect(status().isUnauthorized());
    }

    @Test
    void databaseFailureReturnsOnlyStatus() throws Exception {
        JdbcTemplate db = new JdbcTemplate() {
            @Override
            public <T> T queryForObject(String sql, Class<T> type) {
                throw new CannotGetJdbcConnectionException("internal error");
            }
        };
        MockMvcBuilders.standaloneSetup(new HealthController(db)).build()
                .perform(get("/health/check"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().string("{\"status\":\"DOWN\"}"));
    }
}
