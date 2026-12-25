package com.janmeterai.service.mangalora_services.controller;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    public static final String PATH = "/health/check";
    private final JdbcTemplate db;

    public HealthController(JdbcTemplate db) {
        this.db = db;
    }

    @GetMapping(PATH)
    public ResponseEntity<Map<String, String>> check() {
        boolean ready;
        try {
            ready = Integer.valueOf(1).equals(db.queryForObject("SELECT 1", Integer.class));
        } catch (DataAccessException unavailable) {
            ready = false;
        }
        return ResponseEntity.status(ready ? 200 : 503)
                .cacheControl(CacheControl.noStore())
                .body(Map.of("status", ready ? "UP" : "DOWN"));
    }
}
