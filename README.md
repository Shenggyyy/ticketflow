# TicketFlow

**Fair & Reliable Event Ticketing Platform**

[中文说明](README.zh-CN.md) · [Product specification](PROJECT_SPEC.md) · [Development roadmap](ROADMAP.md)

## Status

This repository currently contains the product design and development plan. It does **not** yet contain a running application. No throughput, latency or production-readiness claim is made.

Update this README with verified commands and implemented capabilities as development progresses. The detailed specification is the intended behavior, not evidence that a feature exists.

## Product direction

TicketFlow is an independently designed Java backend project for assigned-seat event sales. It focuses on all-or-nothing group holds, safe order settlement, expiration, controlled admission, waitlist allocation and reliable availability views.

The plan has three versions:

| Version | Planned scope |
|---|---|
| V1 | Modular monolith, identity, venues, sessions, MySQL-backed atomic holds, orders, simulated payments, tickets, minimal web demo and tests |
| V2 | Fair admission, Redis-assisted reservation, RocketMQ, transactional outbox, idempotent consumers, smart waitlist, realtime seat map and measured load tests |
| V3 | Observability, tracing, resilience, justified service extraction, transfer/resale simulation, anti-abuse and optional read-only AI operations assistance |

## Intended technical direction

Java 21, Spring Boot, Spring MVC/Security, MyBatis, MySQL, Redis, Flyway, Maven Wrapper, JUnit/Jupiter, MockMvc, Testcontainers, Docker Compose and a minimal React/TypeScript frontend. Exact dependency versions must form an approved compatible combination when implemented.

## Core design guarantees to implement and verify

A session seat must not be sold twice. A requested seat group is held in full or not at all. Orders preserve server-side price snapshots and hold deadlines. Replayed requests must not create duplicate settlement effects. Redis views and realtime UI updates do not override authoritative inventory checks.

V1 uses local database transactions. V2 adds reliable asynchronous derived processing without automatically dismantling the core transaction. Selected V3 extensions require separate evidence and boundary design.

## Running and testing

There are no application commands yet. Build, test, deployment and benchmark instructions will be added alongside their implementation. Do not interpret future diagrams or planned technology lists as a completed system.

## References and attribution

The specification links the primary technical references. Standard patterns are not claimed as new inventions. Attribute any reused third-party code and honor its license. Performance results must be reproducible and actually measured.
