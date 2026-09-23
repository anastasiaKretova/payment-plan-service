# Active Context

## Current Focus
**BUILD Phase 4A is being prepared as a plan-core-only commit**: three DRAFT schedules, persistence, and application services are separate from REST. Phase 4B will replace the handwritten API DTO draft with an OpenAPI-first generated contract. Do not commit or push until explicit confirmation.

## Status
Level 3. PLAN and CREATIVE complete. BUILD is in progress; Phases 1–3 are committed and Phase 4 is currently uncommitted.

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
- A local REST draft covers nested-Money `POST /orders`, `GET /orders/{id}`, `GET /orders/{id}/plans`, and `GET /payment-plans/{id}`, but it is excluded from the first commit and will be converted to generated OpenAPI types before its own commit.
- Decided that a committed OpenAPI document, not handwritten DTOs, is the REST source of truth; Gradle will generate models and server interfaces.
- Replaced the planned Order-table expiry scan with a Phase 5 PostgreSQL work queue (`order_expiration_tasks`), created transactionally with the Order and removed on approval. A bounded `SKIP LOCKED` worker will consume only due tasks through an `execute_at` index.
- Removed the premature `(status, created_at)` Order index and redundant explicit plan/installment FK indexes; the latter lookups are already served by leading columns of unique indexes.
- Renamed the persisted plan discriminator from unclear `policy_code` to `schedule_type`; the Kotlin aggregate exposes it as `scheduleType`.
- Verified the exact staged Phase 4A snapshot without REST sources: all 23 tests pass with `./gradlew clean test` on 2026-09-23.
