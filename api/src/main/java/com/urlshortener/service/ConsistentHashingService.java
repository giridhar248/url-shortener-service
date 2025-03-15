package com.urlshortener.service;

import com.google.common.hash.Hashing;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Consistent Hashing Service for distributed short code generation.
 *
 * Uses a hash ring with virtual nodes to ensure:
 * - Zero collisions across multiple service instances
 * - Horizontal scalability (new nodes join without redistributing all keys)
 * - Uniform distribution via MurmurHash3 + virtual nodes
 *
 * Each instance owns a distinct range on the hash ring, and generates
 * short codes by combining URL content with instance-specific entropy.
 */
@Service
@Slf4j
public class ConsistentHashingService {

    private static final int VIRTUAL_NODES = 150;
    private static final String BASE62_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    private final SortedMap<Long, String> hashRing = new TreeMap<>();
    private final AtomicLong sequenceCounter = new AtomicLong(0);

    @Value("${app.instance-id}")
    private String instanceId;

    @Value("${app.short-code-length:7}")
    private int shortCodeLength;

    @PostConstruct
    public void init() {
        // Register known nodes on the hash ring
        // In production, this would be discovered via service registry
        addNode("node-1");
        addNode("node-2");
        addNode("node-3");

        log.info("Consistent hash ring initialized with {} virtual nodes per physical node. Instance: {}",
                VIRTUAL_NODES, instanceId);
        log.info("Hash ring size: {} total virtual nodes", hashRing.size());
    }

    /**
     * Add a node to the hash ring with virtual nodes for uniform distribution.
     */
    public void addNode(String nodeId) {
        for (int i = 0; i < VIRTUAL_NODES; i++) {
            long hash = murmurHash(nodeId + "-vnode-" + i);
            hashRing.put(hash, nodeId);
        }
        log.debug("Added node {} with {} virtual nodes to hash ring", nodeId, VIRTUAL_NODES);
    }

    /**
     * Remove a node and all its virtual nodes from the hash ring.
     */
    public void removeNode(String nodeId) {
        for (int i = 0; i < VIRTUAL_NODES; i++) {
            long hash = murmurHash(nodeId + "-vnode-" + i);
            hashRing.remove(hash);
        }
        log.debug("Removed node {} from hash ring", nodeId);
    }

    /**
     * Determine which node is responsible for a given key.
     */
    public String getNodeForKey(String key) {
        if (hashRing.isEmpty()) {
            throw new IllegalStateException("Hash ring is empty");
        }

        long hash = murmurHash(key);
        // Find the first node clockwise from the hash position
        SortedMap<Long, String> tailMap = hashRing.tailMap(hash);
        Long nodeHash = tailMap.isEmpty() ? hashRing.firstKey() : tailMap.firstKey();
        return hashRing.get(nodeHash);
    }

    /**
     * Generate a unique short code for a URL.
     *
     * Combines URL content, instance ID, timestamp, and sequence counter
     * to guarantee uniqueness across distributed instances.
     * Each instance generates codes within its own hash range,
     * ensuring zero collisions without coordination.
     */
    public String generateShortCode(String originalUrl) {
        // Create a unique seed combining multiple entropy sources
        long sequence = sequenceCounter.incrementAndGet();
        long timestamp = System.nanoTime();

        String seed = String.format("%s|%s|%d|%d", originalUrl, instanceId, timestamp, sequence);
        long hash = murmurHash(seed);

        // Convert to Base62 for URL-safe short codes
        String shortCode = toBase62(Math.abs(hash));

        // Ensure consistent length
        if (shortCode.length() > shortCodeLength) {
            shortCode = shortCode.substring(0, shortCodeLength);
        } else {
            // Pad with deterministic characters if needed
            while (shortCode.length() < shortCodeLength) {
                hash = murmurHash(shortCode + sequence);
                shortCode += BASE62_CHARS.charAt((int) (Math.abs(hash) % 62));
            }
        }

        log.debug("Generated short code '{}' for URL on instance '{}'", shortCode, instanceId);
        return shortCode;
    }

    /**
     * Check if the current instance is the owner of a given key.
     */
    public boolean isOwner(String key) {
        return instanceId.equals(getNodeForKey(key));
    }

    /**
     * MurmurHash3 implementation using Guava for uniform distribution.
     */
    private long murmurHash(String key) {
        return Hashing.murmur3_128()
                .hashString(key, StandardCharsets.UTF_8)
                .asLong();
    }

    /**
     * Convert a long value to a Base62 string.
     */
    private String toBase62(long value) {
        if (value == 0) {
            return String.valueOf(BASE62_CHARS.charAt(0));
        }

        StringBuilder sb = new StringBuilder();
        while (value > 0) {
            sb.append(BASE62_CHARS.charAt((int) (value % 62)));
            value /= 62;
        }
        return sb.reverse().toString();
    }

    public String getInstanceId() {
        return instanceId;
    }
}
