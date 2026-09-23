# Active Context

## Current Focus
**BUILD Phase 4B is complete**: `payment-plan-service.yaml` is the REST source of truth, Gradle generates models and Spring interfaces, and handwritten controllers only implement/map them. Next implementation phase: Phase 5 — activation, expiry queue, and collection.

## Status
Level 3. PLAN and CREATIVE complete. BUILD is in progress; Phases 1–4 are complete.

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
- Added environment-driven datasource settings, `compose.yaml` with PostgreSQL 17, Flyway V1 initial schema, and a full-context Testcontainers smoke test that verifies V1 was applied.
- Added a Gradle fallback for local Colima sockets when `DOCKER_HOST` is not explicitly configured.
- Verified `./gradlew test` successfully against a temporary PostgreSQL container on 2026-09-20.
- Added framework-free `Money`: positive values, exactly two-digit ISO currencies, scale validation without rounding, and exact minor-unit conversion. Removed speculative `plus` arithmetic.
- Moved typed ids out of `common`: `OrderId` and `CustomerId` now live beside Order; plan/installment ids are deferred until those classes appear in Phase 4.
- Added stable domain exception categories/codes and an injectable `Clock` port with `SystemClock`.
- Set the minimum Order amount to `1.00` of the selected currency; reusable Money can still represent one minor unit.
- Implemented immutable Order lifecycle (`NEW → EXPIRED` for now), derived 30-minute expiry, repository port, JPA adapter, Flyway V1 `orders` table, and separate transactional create/get services.
- Removed unnecessary Order persistence fields: `expires_at`, `approved_at`, `selected_plan_id`, `activation_plan_id`, and `activation_started_at`.
- Removed speculative Order optimistic-lock `version`; concurrency protection will be introduced only with the flow that needs it.
- Reopened cross-plan activation concurrency as an explicit design question for Phase 5 instead of storing speculative reservation fields.
- Verified all 18 tests (16 unit + 2 PostgreSQL integration) with `./gradlew clean test` on 2026-09-23.
- User workflow rule: show tested changes first, then wait for explicit confirmation before every commit/push.
- During pre-release BUILD, V1 is the evolving initial schema and will receive the remaining base tables. Freeze it at the first shared/long-lived deployment; after that, use append-only migrations.
- Added feature-local PaymentPlanId and InstallmentId beside their owning domain classes.
- Added only current Phase 4 states (`DRAFT`, `SCHEDULED`) and only currently used columns; activation/collection states and fields remain Phase 5.
- Added policies 4×14, 4×28, and 6×28 with Moscow purchase date, fixed-day gaps, exact minor-unit splitting, and remainder on the last installment.
- Order creation now saves Order plus all three plans atomically in one transaction.
- Phase 4B routes are `POST /orders/create`, `GET /orders/{id}`, `GET /orders/{id}/plans`, and `GET /plans/{id}`. The create contract requires the shop's `externalId` alongside `customerId` and nested Money.
- Decided that a committed OpenAPI document, not handwritten DTOs, is the REST source of truth; Gradle will generate models and server interfaces.
- Replaced the planned Order-table expiry scan with a Phase 5 PostgreSQL work queue (`order_expiration_tasks`), created transactionally with the Order and removed on approval. A bounded `SKIP LOCKED` worker will consume only due tasks through an `execute_at` index.
- Removed the premature `(status, created_at)` Order index and redundant explicit plan/installment FK indexes; the latter lookups are already served by leading columns of unique indexes.
- Renamed the persisted plan discriminator from unclear `policy_code` to `schedule_type`; the Kotlin aggregate exposes it as `scheduleType`.
- Verified the exact staged Phase 4A snapshot without REST sources: all 23 tests pass with `./gradlew clean test` on 2026-09-23.
- Committed and pushed Phase 4A as `3d476f9 Add draft payment plans and schedules`.
- Added OpenAPI Generator 7.25.0 in Boot 4 mode. `src/main/openapi/payment-plan-service.yaml` generates immutable API models and the `OrdersApi`/`PlansApi` interfaces into ignored `build/generated/openapi` before Kotlin compilation.
- Replaced handwritten request/response DTOs with generated types. Controllers implement the generated interfaces; explicit mapper functions keep the domain independent and map enums exhaustively.
- The YAML defines nested Money, UUID path parameters, response/error schemas, and current status/schedule enums. Generated output is never edited or committed.
- Added a stable `INVALID_PATH_PARAMETER` response for malformed UUID paths and expanded MockMvc coverage.
- Added a MockMvc check proving that Bean Validation constraints are generated from the YAML schema rather than handwritten DTO annotations.
- Verified the initial contract-first version with 28 tests on 2026-09-23.
- Added a separate typed `ExternalOrderId` to Order and persisted it as `orders.external_id`; it is exposed by the generated contract but intentionally has no global uniqueness constraint without merchant/shop identity.
- Verified the refined routes, generated `OrdersApi`/`PlansApi`, external-id persistence, and schema with all 29 tests passing on 2026-09-23.
