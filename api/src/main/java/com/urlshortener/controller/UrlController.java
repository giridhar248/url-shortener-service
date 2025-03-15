package com.urlshortener.controller;

import com.urlshortener.dto.ShortenRequest;
import com.urlshortener.dto.ShortenResponse;
import com.urlshortener.dto.UrlStatsResponse;
import com.urlshortener.model.UrlMapping;
import com.urlshortener.service.UrlShortenerService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.Optional;

@RestController
@RequiredArgsConstructor
@Slf4j
public class UrlController {

    private final UrlShortenerService urlShortenerService;

    /**
     * POST /api/shorten - Create a shortened URL
     */
    @PostMapping("/api/shorten")
    public ResponseEntity<ShortenResponse> shortenUrl(@Valid @RequestBody ShortenRequest request) {
        log.info("Shortening URL: {}", request.getUrl());

        UrlMapping mapping = urlShortenerService.shortenUrl(request.getUrl());

        ShortenResponse response = ShortenResponse.builder()
                .shortCode(mapping.getShortCode())
                .shortUrl(urlShortenerService.getBaseUrl() + "/" + mapping.getShortCode())
                .originalUrl(mapping.getOriginalUrl())
                .createdAt(mapping.getCreatedAt())
                .expiresAt(mapping.getExpiresAt())
                .build();

        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /**
     * GET /{shortCode} - Redirect to original URL
     */
    @GetMapping("/{shortCode}")
    public ResponseEntity<Void> redirectUrl(@PathVariable String shortCode) {
        long startTime = System.nanoTime();

        Optional<String> originalUrl = urlShortenerService.resolveUrl(shortCode);

        if (originalUrl.isPresent()) {
            long latencyMs = (System.nanoTime() - startTime) / 1_000_000;
            log.info("Redirect {} -> {} (latency: {}ms)", shortCode, originalUrl.get(), latencyMs);

            HttpHeaders headers = new HttpHeaders();
            headers.setLocation(URI.create(originalUrl.get()));
            return new ResponseEntity<>(headers, HttpStatus.FOUND);
        }

        log.warn("Short code not found: {}", shortCode);
        return ResponseEntity.notFound().build();
    }

    /**
     * GET /api/stats/{shortCode} - Get URL statistics
     */
    @GetMapping("/api/stats/{shortCode}")
    public ResponseEntity<UrlStatsResponse> getStats(@PathVariable String shortCode) {
        Optional<UrlMapping> mapping = urlShortenerService.getUrlStats(shortCode);

        if (mapping.isPresent()) {
            UrlMapping m = mapping.get();
            UrlStatsResponse response = UrlStatsResponse.builder()
                    .shortCode(m.getShortCode())
                    .shortUrl(urlShortenerService.getBaseUrl() + "/" + m.getShortCode())
                    .originalUrl(m.getOriginalUrl())
                    .clickCount(m.getClickCount())
                    .createdAt(m.getCreatedAt())
                    .expiresAt(m.getExpiresAt())
                    .createdByInstance(m.getCreatedByInstance())
                    .build();

            return ResponseEntity.ok(response);
        }

        return ResponseEntity.notFound().build();
    }
}
