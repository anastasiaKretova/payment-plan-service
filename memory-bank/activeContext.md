# Active Context

## Current Focus
**BUILD Phase 5A is implemented and awaiting review**: plan selection and first-payment session creation are complete. Next separate step: asynchronous first-payment result handling; expiry and later collection remain subsequent steps.

## Status
Level 3. PLAN and CREATIVE complete. BUILD is in progress; Phases 1–4 and Phase 5A activation are implemented.

## Latest Changes
- Wrote implementation plan: 6 phases, tables, REST sketch, Testcontainers, no refunds in v1.
- Locked three fixed-day schedule policies: 4×14 days, 4×28 days, 6×28 days; first installment is due on the purchase/order date.
- Earlier synchronous activation semantics were superseded by Phase 5A: the chosen plan becomes SELECTED before the neighbor creates an asynchronous first-payment session. Success/failure finalization is a separate background step.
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
- Revised schedule rounding: equal regular installments are rounded up to minor units and the final installment receives the smaller remainder (`100.00 / 6 = 16.67 × 5 + 16.65`).
- Re-verified the full 29-test suite after the rounding change on 2026-09-23; the change remains uncommitted pending user approval.
- Phase 5 activation direction updated: the endpoint only persists `SELECTED`, starts a neighbor-owned payment session, and returns it. Final payment outcomes are applied asynchronously; merchants poll the plan resource. Payment-method selection remains entirely the neighbor's responsibility.
- Implemented generated `POST /plans/{planId}/activate`: lock the parent Order, enforce NEW/unexpired state, persist `DRAFT → SELECTED`, persist a local PaymentSession before the network call, call the neighbor outside the transaction, and record its transaction on the session. Installment remains SCHEDULED.
- Added a partial unique PostgreSQL index for at most one SELECTED/ACTIVE plan per Order. A same-plan retry is idempotent through the first installment id; selecting a sibling conflicts.
- Added a default local stub plus an HTTP `RestClient` adapter selected with `PAYMENT_SERVICE_MODE=http`; the assumed neighbor endpoint is `POST /payment-sessions` with `Idempotency-Key` equal to the installment UUID.
- Locked background-result direction without implementing it in this step: signed webhook/event is primary, while bounded periodic reconciliation of persisted PENDING transaction ids is the recovery path.
- Verified all 34 tests on 2026-09-23, including generated activation REST, real HTTP-adapter request shape, PostgreSQL persistence, and the partial unique index. Changes remain uncommitted pending user approval.
- Locked first-payment decline semantics: never return the chosen plan to DRAFT. Before the deadline, reset installment #1 for another attempt on the same SELECTED plan; after the deadline, expire only the Order and retain SELECTED as historical choice.
- Corrected the payment model before callback work: Installment is one obligation and may have many PaymentSessions. Each retry creates a new session/idempotency key and redirect; DECLINED sessions remain as history, while the installment stays SCHEDULED until one session succeeds.
- Implemented the PaymentSession refactor with `payment_sessions`, per-session idempotency, one non-terminal session per installment, and no PENDING Installment state. Full suite remains green on 2026-09-24; changes are uncommitted pending review.
