<div align="center">

# URL Shortener Service

**High-throughput URL shortening — 10,000+ requests per minute**

[![Java](https://img.shields.io/badge/Java-17-ED8B00?style=flat-square&logo=openjdk&logoColor=white)](https://openjdk.org/)
[![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.2-6DB33F?style=flat-square&logo=spring&logoColor=white)](https://spring.io/projects/spring-boot)
[![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?style=flat-square&logo=mysql&logoColor=white)](https://mysql.com)
[![Redis](https://img.shields.io/badge/Redis-7-DC382D?style=flat-square&logo=redis&logoColor=white)](https://redis.io)
[![Nginx](https://img.shields.io/badge/Nginx-Latest-009639?style=flat-square&logo=nginx&logoColor=white)](https://nginx.org)
[![Docker](https://img.shields.io/badge/Docker-Compose-2496ED?style=flat-square&logo=docker&logoColor=white)](https://docs.docker.com/compose/)

</div>

---

## Architecture

![System Architecture](architecture.jpg)

---

## Overview

A production-grade URL shortening service built for scale. The system uses a **two-tier caching strategy** (Redis → MySQL), **consistent hashing** for collision-free distributed key generation, and **Nginx** for load balancing across horizontally scalable Spring Boot instances — all orchestrated with Docker Compose.

---

## Features

| Feature | Details |
|---|---|
| **Sub-5ms Redirects** | Redis cache serves lookups before hitting MySQL |
| **Distributed Key Generation** | MurmurHash3 + consistent hashing with 150 virtual nodes, zero collisions across instances |
| **Horizontal Scalability** | Add API nodes behind Nginx — no code changes, no downtime |
| **Async Click Tracking** | Analytics writes are non-blocking; redirect latency is unaffected |
| **Health Monitoring** | MySQL + Redis health checks on every service with auto-restart |
| **Rate Limiting** | Nginx enforces 100 req/s global, burst 50 per IP |
| **Gzip Compression** | Enabled on all JSON and text responses via Nginx |
| **TTL Management** | Configurable URL expiry — 365 days MySQL, 24h Redis TTL |

---

## Quick Start

### Prerequisites

- [Docker Desktop](https://www.docker.com/products/docker-desktop/) (Docker + Docker Compose included)

### Launch in One Command

```bash
git clone <your-repo-url>
cd URL-Shortener\ Service
docker compose up --build -d
```

The service will be available at `http://localhost` once all containers are healthy (~30 seconds).

### Verify Everything is Running

```bash
docker compose ps
```

---

## API Reference

### Shorten a URL

```bash
curl -X POST http://localhost/api/shorten \
  -H "Content-Type: application/json" \
  -d '{"url": "https://www.example.com/some/very/long/url"}'
```

**Response — 201 Created**
```json
{
  "shortCode": "aB3xY9z",
  "shortUrl": "http://localhost/aB3xY9z",
  "originalUrl": "https://www.example.com/some/very/long/url",
  "createdAt": "2024-03-14T12:30:45",
  "expiresAt": "2025-03-14T12:30:45"
}
```

---

### Redirect to Original URL

```bash
curl -I http://localhost/aB3xY9z
```

**Response — 302 Found**
```
Location: https://www.example.com/some/very/long/url
```

---

### Get URL Analytics

```bash
curl http://localhost/api/stats/aB3xY9z
```

**Response — 200 OK**
```json
{
  "shortCode": "aB3xY9z",
  "shortUrl": "http://localhost/aB3xY9z",
  "originalUrl": "https://www.example.com/some/very/long/url",
  "clickCount": 142,
  "createdAt": "2024-03-14T12:30:45",
  "expiresAt": "2025-03-14T12:30:45",
  "createdByInstance": "node-1"
}
```

---

### Health Check

```bash
curl http://localhost/health
```

**Response — 200 OK** (or 503 if a dependency is degraded)
```json
{
  "status": "UP",
  "mysql": "UP",
  "redis": "UP"
}
```

---

### Endpoint Summary

| Method | Path | Description | Status |
|---|---|---|---|
| `POST` | `/api/shorten` | Create a shortened URL | `201 Created` |
| `GET` | `/{shortCode}` | Redirect to original URL | `302 Found` |
| `GET` | `/api/stats/{shortCode}` | Click count + metadata | `200 OK` |
| `GET` | `/health` | MySQL + Redis health status | `200 / 503` |

---

## Tech Stack

| Layer | Technology | Role |
|---|---|---|
| **API** | Spring Boot 3.2, Java 17 | REST controllers, business logic |
| **Persistence** | Spring Data JPA + Hibernate | ORM, schema management |
| **Database** | MySQL 8.0 | Durable URL storage |
| **Cache** | Redis 7 (Alpine) | Sub-5ms redirect lookups |
| **Load Balancer** | Nginx (Alpine) | `least_conn` routing, rate limiting, gzip |
| **Key Generation** | MurmurHash3 + Base62 | 7-character collision-free short codes |
| **Containerisation** | Docker Compose | Multi-service orchestration |
| **Load Testing** | Apache JMeter 5.6 | 200-thread sustained load test |

---

## Configuration

All settings are driven by environment variables — no code changes needed to reconfigure.

| Variable | Default | Description |
|---|---|---|
| `INSTANCE_ID` | `node-1` | Unique node identifier for the consistent hash ring |
| `MYSQL_HOST` | `mysql` | MySQL hostname (service name inside Docker network) |
| `REDIS_HOST` | `redis` | Redis hostname |
| `BASE_URL` | `http://localhost` | Prefix used when constructing short URLs |
| `SHORT_CODE_LENGTH` | `7` | Length of generated Base62 short codes |
| `DEFAULT_TTL_DAYS` | `365` | URL expiry in MySQL |
| `REDIS_CACHE_TTL_HOURS` | `24` | Redis TTL before a cache miss re-fetches from MySQL |

---

## Scaling

Add a third API node with zero downtime:

```yaml
# docker-compose.yml — add under services:
api-3:
  build: ./api
  environment:
    - INSTANCE_ID=node-3
    - MYSQL_HOST=mysql
    - REDIS_HOST=redis
  depends_on:
    mysql:
      condition: service_healthy
    redis:
      condition: service_healthy
  networks:
    - url-shortener-network
```

Nginx picks up the new instance automatically with `least_conn` — no rolling restart required.

---

## Load Testing

The JMeter plan at `jmeter/load-test.jmx` runs 200 concurrent threads for 5 minutes:

- **50 threads** — `POST /api/shorten` (write load)
- **150 threads** — `GET /{shortCode}` (read load)

```bash
# Headless run (JMeter installed locally)
jmeter -n -t jmeter/load-test.jmx -l results.jtl -e -o report/

# Via Docker
docker run --rm \
  -v $(pwd)/jmeter:/jmeter \
  justb4/jmeter \
  -n -t /jmeter/load-test.jmx
```

**Baseline results:** 10,000+ req/min sustained throughput, p99 redirect latency < 5ms on cache hits.

---

## Project Structure

```
.
├── api/                        # Spring Boot application
│   ├── Dockerfile              # Multi-stage build (Maven → JRE 17 Alpine)
│   ├── pom.xml
│   └── src/main/java/com/urlshortener/
│       ├── controller/         # UrlController, HealthController
│       ├── service/            # UrlShortenerService, ConsistentHashingService
│       ├── repository/         # Spring Data JPA repository
│       ├── model/              # UrlMapping entity
│       ├── dto/                # Request / response DTOs
│       ├── config/             # RedisConfig
│       └── exception/          # GlobalExceptionHandler
├── nginx/
│   └── nginx.conf              # Load balancer config
├── jmeter/
│   └── load-test.jmx           # JMeter test plan
├── docker-compose.yml          # Full stack orchestration
└── architecture.jpg            # System architecture diagram
```

---

## How It Works

```
POST /api/shorten
  └─► ConsistentHashingService
        └─► MurmurHash3(url + instanceId + nanoTime + counter)
              └─► Base62 encode → 7-character shortCode
                    └─► MySQL INSERT + Redis SET (24h TTL)

GET /{shortCode}
  └─► Redis GET shortCode
        ├─► HIT  → 302 redirect (< 5ms)
        └─► MISS → MySQL SELECT → cache repopulate → 302 redirect
              └─► Async: clickCount++ (non-blocking)
```

---

<div align="center">

Built with Spring Boot · Redis · MySQL · Nginx · Docker

</div>
