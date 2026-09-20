# Active Context

## Current Focus
**BUILD Phases 1–2 complete**: the platform and shared domain kernel are verified. Next: Phase 3 — Order domain, persistence migration/adapter, and create/get use-cases.

## Status
Level 3. PLAN and CREATIVE complete. BUILD is in progress; platform and shared kernel are complete.

## Latest Changes
- Wrote implementation plan: 6 phases, tables, REST sketch, Testcontainers, no refunds in v1.
- Locked three fixed-day schedule policies: 4×14 days, 4×28 days, 6×28 days; first installment is due on the purchase/order date.
- Locked activation semantics: first collection happens immediately while Order is NEW and the plan remains DRAFT; only success produces Order APPROVED, chosen plan ACTIVE, and sibling plans REJECTED. Failure is retryable for 30 minutes; timeout changes only Order to EXPIRED. No plan-level waiting/expiry status.
- Locked two-decimal ISO currencies, Moscow business time, and daily collection at 02:00 Europe/Moscow.
- Locked safe collection flow: conditional `PENDING` claim, stable idempotency key, call outside DB transaction, and stale-PENDING recovery.
- Removed cancellation from v1: an ACTIVE plan can only complete in the current scope.
- Clarified future cancellation: `DRAFT → CANCELLED` may be used for anti-fraud/business rejection, while `ACTIVE → CANCELLED` belongs to a refund/reversal flow. Neither transition is implemented in v1.
- Kept `PaymentPlanServiceApplication` in the root package for component scanning.
- Tech validation: `./gradlew test` passed on the generated skeleton on 2026-09-03.
- Completed CREATIVE architecture and algorithm documents covering API, persistence, activation lease, first payment, expiry, idempotent collection, jobs, completion, and tests.
- Initialized Git and published the current project to the private GitHub repository `anastasiaKretova/payment-plan-service`; local `main` tracks `origin/main`.
- Added Spring Data JPA, Flyway, PostgreSQL, Kotlin JPA, Spring Boot Testcontainers, and PostgreSQL/JUnit Testcontainers dependencies.
- Added environment-driven datasource settings, `compose.yaml` with PostgreSQL 17, empty Flyway V1 baseline, and a full-context Testcontainers smoke test that verifies V1 was applied.
- Added a Gradle fallback for local Colima sockets when `DOCKER_HOST` is not explicitly configured.
- Verified `./gradlew test` successfully against a temporary PostgreSQL container on 2026-09-20.
- Added framework-free `Money`: positive values, exactly two-digit ISO currencies, scale validation without rounding, exact minor-unit conversion, and same-currency addition.
- Added typed UUID ids for Order, PaymentPlan, and Installment; added validated external `CustomerId`.
- Added stable domain exception categories/codes and an injectable `Clock` port with `SystemClock`.
- Refined the six-cent rule: it belongs to offer generation, not the reusable Money type, because an individual installment may be one cent.
- Verified all 12 tests (11 unit + 1 PostgreSQL integration) with `./gradlew clean test` on 2026-09-20.
