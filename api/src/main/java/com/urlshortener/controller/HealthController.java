package com.urlshortener.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.HashMap;
import java.util.Map;

@RestController
@RequiredArgsConstructor
@Slf4j
public class HealthController {

    private final DataSource dataSource;
    private final RedisConnectionFactory redisConnectionFactory;

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> health = new HashMap<>();
        health.put("status", "UP");
        health.put("timestamp", System.currentTimeMillis());

        // Check MySQL
        try (Connection conn = dataSource.getConnection()) {
            health.put("mysql", conn.isValid(2) ? "UP" : "DOWN");
        } catch (Exception e) {
            health.put("mysql", "DOWN");
            health.put("mysqlError", e.getMessage());
            log.error("MySQL health check failed: {}", e.getMessage());
        }

        // Check Redis
        try {
            redisConnectionFactory.getConnection().ping();
            health.put("redis", "UP");
        } catch (Exception e) {
            health.put("redis", "DOWN");
            health.put("redisError", e.getMessage());
            log.error("Redis health check failed: {}", e.getMessage());
        }

        boolean allUp = "UP".equals(health.get("mysql")) && "UP".equals(health.get("redis"));
        health.put("status", allUp ? "UP" : "DEGRADED");

        return allUp ? ResponseEntity.ok(health) : ResponseEntity.status(503).body(health);
    }
}
