package com.urlshortener.service;

import com.urlshortener.model.UrlMapping;
import com.urlshortener.repository.UrlMappingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * Core URL shortening service.
 *
 * Handles URL shortening, redirect resolution, and click tracking.
 * Uses Redis as a caching layer for sub-5ms redirect latency,
 * with MySQL as the persistent backing store.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class UrlShortenerService {

    private static final String CACHE_PREFIX = "url:";

    private final UrlMappingRepository urlMappingRepository;
    private final ConsistentHashingService consistentHashingService;
    private final RedisTemplate<String, String> redisTemplate;

    @Value("${app.base-url}")
    private String baseUrl;

    @Value("${app.default-ttl-days:365}")
    private int defaultTtlDays;

    @Value("${app.redis-cache-ttl-hours:24}")
    private int redisCacheTtlHours;

    /**
     * Shorten a URL: generate a unique short code, persist to MySQL, and cache in Redis.
     */
    @Transactional
    public UrlMapping shortenUrl(String originalUrl) {
        // Generate a unique short code using consistent hashing
        String shortCode = generateUniqueShortCode(originalUrl);

        // Build the entity
        UrlMapping mapping = UrlMapping.builder()
                .shortCode(shortCode)
                .originalUrl(originalUrl)
                .createdAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusDays(defaultTtlDays))
                .clickCount(0L)
                .createdByInstance(consistentHashingService.getInstanceId())
                .build();

        // Persist to MySQL
        UrlMapping saved = urlMappingRepository.save(mapping);
        log.info("Shortened URL: {} -> {} (instance: {})", originalUrl, shortCode,
                consistentHashingService.getInstanceId());

        // Cache in Redis for fast redirects
        cacheUrl(shortCode, originalUrl);

        return saved;
    }

    /**
     * Resolve a short code to the original URL.
     * Checks Redis cache first (sub-5ms), falls back to MySQL.
     */
    public Optional<String> resolveUrl(String shortCode) {
        // Step 1: Check Redis cache (sub-5ms response)
        String cachedUrl = redisTemplate.opsForValue().get(CACHE_PREFIX + shortCode);
        if (cachedUrl != null) {
            log.debug("Cache HIT for short code: {} (sub-5ms)", shortCode);
            // Async increment click count
            incrementClickCountAsync(shortCode);
            return Optional.of(cachedUrl);
        }

        log.debug("Cache MISS for short code: {}, falling back to MySQL", shortCode);

        // Step 2: Fall back to MySQL
        Optional<UrlMapping> mapping = urlMappingRepository.findByShortCode(shortCode);
        if (mapping.isPresent()) {
            String originalUrl = mapping.get().getOriginalUrl();

            // Re-populate cache for future requests
            cacheUrl(shortCode, originalUrl);

            // Async increment click count
            incrementClickCountAsync(shortCode);

            return Optional.of(originalUrl);
        }

        return Optional.empty();
    }

    /**
     * Get URL mapping details including click count.
     */
    public Optional<UrlMapping> getUrlStats(String shortCode) {
        return urlMappingRepository.findByShortCode(shortCode);
    }

    /**
     * Generate a unique short code, retrying on collision (though collisions
     * are effectively impossible with the consistent hashing approach).
     */
    private String generateUniqueShortCode(String originalUrl) {
        int maxRetries = 5;
        for (int i = 0; i < maxRetries; i++) {
            String shortCode = consistentHashingService.generateShortCode(originalUrl);
            if (!urlMappingRepository.existsByShortCode(shortCode)) {
                return shortCode;
            }
            log.warn("Short code collision detected (attempt {}): {}", i + 1, shortCode);
        }
        throw new RuntimeException("Failed to generate unique short code after " + maxRetries + " attempts");
    }

    /**
     * Cache a URL mapping in Redis with TTL.
     */
    private void cacheUrl(String shortCode, String originalUrl) {
        try {
            redisTemplate.opsForValue().set(
                    CACHE_PREFIX + shortCode,
                    originalUrl,
                    redisCacheTtlHours,
                    TimeUnit.HOURS
            );
            log.debug("Cached short code {} in Redis (TTL: {}h)", shortCode, redisCacheTtlHours);
        } catch (Exception e) {
            log.error("Failed to cache URL in Redis: {}", e.getMessage());
            // Don't fail the operation if caching fails
        }
    }

    /**
     * Asynchronously increment click count to avoid blocking redirects.
     */
    @Async
    @Transactional
    public void incrementClickCountAsync(String shortCode) {
        try {
            urlMappingRepository.incrementClickCount(shortCode);
            log.debug("Incremented click count for: {}", shortCode);
        } catch (Exception e) {
            log.error("Failed to increment click count for {}: {}", shortCode, e.getMessage());
        }
    }

    public String getBaseUrl() {
        return baseUrl;
    }
}
