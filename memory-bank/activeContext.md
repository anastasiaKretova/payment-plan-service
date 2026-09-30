# Active Context

## Current Focus
**BUILD Phase 5D is complete**: a minimal indexed PaymentSession recovery process handles stuck CREATED sessions and polls PENDING sessions when callbacks are missing, without a separate reconciliation-task table. Next separate step: design later scheduled installment collection with the first-payment card reference.

## Status
Level 3. PLAN and CREATIVE complete. BUILD is in progress; Phases 1–4 and Phases 5A–5D are complete.

## Latest Changes
- Wrote implementation plan: 6 phases, tables, REST sketch, Testcontainers, no refunds in v1.
- Locked three fixed-day schedule policies: 4×14 days, 4×28 days, 6×28 days; first installment is due on the purchase/order date.
- Earlier synchronous activation semantics were superseded by Phase 5A: the chosen plan becomes SELECTED before the neighbor creates an asynchronous first-payment session. Success/failure finalization is a separate background step.
- Locked two-decimal ISO currencies, Moscow business time, and daily collection at 02:00 Europe/Moscow.
- Earlier draft wording about claiming an Installment as PENDING was superseded by PaymentSession history: only the session is CREATED/PENDING, while an unpaid installment stays SCHEDULED.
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
- Replaced the planned Order-table expiry scan with a PostgreSQL work queue (`order_expiration_tasks`) created transactionally with the Order. A bounded `SKIP LOCKED` worker consumes each due task once through an `execute_at` index; callbacks never lock this table, avoiding lock-order inversion with the Order lock.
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
- Re-verified the full 29-test suite after the rounding change on 2026-09-23; the change was included in the later committed Phase 5 baseline.
- Phase 5 activation direction updated: the endpoint only persists `SELECTED`, starts a neighbor-owned payment session, and returns it. Final payment outcomes are applied asynchronously; merchants poll the plan resource. Payment-method selection remains entirely the neighbor's responsibility.
- Implemented generated `POST /plans/{planId}/activate`: lock the parent Order, enforce NEW/unexpired state before creating a new session, persist `DRAFT → SELECTED`, persist a local PaymentSession before the network call, call the neighbor outside the transaction, and record its transaction on the session. Replaying an already-started session remains valid after the deadline. Installment remains SCHEDULED.
- Added a partial unique PostgreSQL index for at most one SELECTED/ACTIVE plan per Order. A same-plan retry is idempotent through the first installment id; selecting a sibling conflicts.
- Added a default local stub plus an HTTP `RestClient` adapter selected with `PAYMENT_SERVICE_MODE=http`; our defined neighbor endpoint is `POST /payment-sessions` with `Idempotency-Key` equal to the local PaymentSession UUID.
- Locked background-result direction without implementing it in this step: signed webhook/event is primary, while bounded periodic reconciliation of persisted PENDING transaction ids is the recovery path.
- Verified all 34 tests for the committed Phase 5A activation and PaymentSession model (`5f6e1b3`).
- Locked first-payment decline semantics: never return the chosen plan to DRAFT and never mutate the installment away from SCHEDULED. Before the deadline, allow another PaymentSession on the same SELECTED plan; at or after the deadline, a decline also expires a still-NEW Order.
- Corrected the payment model before callback work: Installment is one obligation and may have many PaymentSessions. Each retry creates a new session/idempotency key and redirect; DECLINED sessions remain as history, while the installment stays SCHEDULED until one session succeeds.
- Implemented and committed the PaymentSession refactor with `payment_sessions`, per-session idempotency, one non-terminal session per installment, and no PENDING Installment state (`5f6e1b3`).
- Implemented generated `POST /internal/payment-sessions/result` with a configured callback token. SUCCEEDED atomically updates session, installment, Order, selected plan, and sibling plans; DECLINED changes only the session.
- Locked the deadline boundary: only starting a new PaymentSession is forbidden at/after `expiresAt`; an already-started session may finish later. The expiry task runs once: it expires Order when no session is in progress, otherwise removes itself and transfers responsibility to payment result processing. Late success approves Order; late decline expires it.
- Replaced repeated public `ORDER_NOT_FOUND` branches after a plan FK lookup with internal invariant checks and centralized payment-start status/time validation in Order.
- Callback processing is idempotent for duplicate terminal events and rejects conflicting results. All 42 Phase 5B tests passed before commit.
- Committed and pushed Phase 5B as `a8a0f1c Add first payment result handling`.
- Implemented and pushed Phase 5C expiry as `dbb8a54 Add durable order expiration worker`; all 44 tests passed.
- Simplified Phase 5D after review: removed `payment_reconciliation_tasks`, per-task leases, and retry scheduling. A partial `(created_at, id)` index contains only CREATED/PENDING sessions, and a bounded minute worker reads only sessions older than 30 seconds. A process-local keyset cursor advances between batches and wraps after reaching the end; it resets after application restart. The later review fix also freezes the eligibility cutoff for each scan, guaranteeing that the end can be reached despite continuous arrivals.
- HTTP start now has a configurable two-second connect/read timeout and one immediate retry after a transport failure, always with the same PaymentSession UUID/idempotency key.
- Background CREATED recovery is still required for process crashes before the HTTP call or after the neighbor accepted it but before the response was stored. It replays the same idempotent command; PENDING recovery uses our defined `GET /payment-sessions/{transactionId}` contract. The creation call and response are synchronous; only payment completion is asynchronous. A repeated creation key returns the original transaction id and redirect without starting a second session.
- Callback and recovery share `ApplyPaymentSessionResultService`. Per-session recovery failures are logged without aborting the rest of the batch. The cursor fairness test passes with batch size 1; all 48 tests pass after simplification.
- Post-5D repository cleanup is complete: nullable `find…` supports optional reads; public `get…` raises `DomainNotFoundException` from the JPA adapter; internal `require…` raises an invariant error when an FK-backed row unexpectedly disappears. Application services no longer construct lookup-not-found errors or repeat repository `checkNotNull`; aggregate-owned installment/transaction accessors keep their own invariant checks. A follow-up review moved the internal `sessionId` lookup in `RecordPaymentSessionService` to `requireById` and the public plan/transaction lookup errors into JPA. The duplicate selected-plan search during result finalization was removed. All 49 tests pass.
- First-payment `paymentMethodId` receipt/persistence was committed and pushed as `0ab885e`. The neighbor's opaque id is required for success and stored atomically on the ACTIVE plan; no raw card data or separate mandate id is stored.
- Later installment collection is implemented. A minute scheduler starts at/after 02:00 Moscow, claims bounded due SCHEDULED/OVERDUE installments with `FOR UPDATE SKIP LOCKED`, and creates durable CREATED PaymentSessions before calling the neighbor with the saved `paymentMethodId`. The existing CREATED/PENDING reconciliation recovers failed starts and missing callbacks. A definite later decline marks OVERDUE; a later success marks PAID. Session creation and completion dates prevent another attempt on the same Moscow date and require the next retry date to follow the decline date. Continue daily without a cap; additional debtor handling is deferred. The first-payment decline rule remains unchanged.
- Completion step: the successful last installment atomically moves ACTIVE → COMPLETED with PAID. The plan keeps its opaque paymentMethodId, public GET exposes COMPLETED, and the unique chosen-plan index includes SELECTED/ACTIVE/COMPLETED. No separate uniqueness-checking phase is needed; completion tests cover this boundary. Next is Phase 6 hardening.
- Review bug fixed: the due-query history check alone did not guarantee one automatic attempt per installment per Moscow date when workers race. Automatic PaymentSessions now carry `automaticAttemptDate`, derived from `createdAt` in Europe/Moscow; a partial unique database index on `(installment_id, automatic_attempt_date)` is the final guard. Interactive first-payment sessions keep this field null, so user retries are unaffected. The due query checks the persisted date, and a PostgreSQL test proves a second same-day automatic insert fails after the first was declined. V2 backfills the date for existing later-installment sessions and adds the index without modifying applied V1. All 56 tests pass.
- Review bug fixed: reconciliation now freezes `createdBefore` for one keyset scan. The prior moving cutoff admitted newly aged sessions on every batch, so a continuously growing tail could prevent cursor wrap and leave an old PENDING payment unpolled after a lost callback. New sessions wait for the next scan; after the current finite set is exhausted, the cursor wraps and the cutoff refreshes. A PostgreSQL regression test adds newly eligible sessions while an old PENDING payment waits, then confirms that the old payment is polled again and becomes SUCCEEDED. All 57 tests pass.
- Review bug fixed: when a callback finalizes the same PaymentSession while a repeated activation is waiting for the neighbor's idempotent start response, `RecordPaymentSessionService` recognizes the matching terminal session and returns the current plan without writing PENDING again or requiring SELECTED. The Order lock serializes both paths. A PostgreSQL test triggers a successful callback inside the retry's gateway call; activation returns ACTIVE instead of 409. All 58 tests pass.
- Review bug fixed: `customerId` was unbounded in the OpenAPI create request and `CustomerId` value object while `orders.customer_id` is `VARCHAR(255)`, so 256 characters could become a server-side persistence error. The YAML now generates a 255-character request limit, and `CustomerId` enforces the same limit for non-HTTP callers. REST and domain tests cover 255 accepted/256 rejected, a 400 `VALIDATION_ERROR`, and no invalid Order row. All 60 tests pass.
- Review this step from `ScheduledCollectionTests` (full PostgreSQL scenario) → `ClaimDueInstallmentsService` (selection and durable claim) → `CollectDueInstallmentsService` (neighbor call outside the transaction) → `SpringDataInstallmentRepository` (locking and date guard) → `ApplyPaymentSessionResultService` (later success/decline). Neighbor request shape lives in `HttpPaymentSessionGateway`.
- V1 is unchanged in this review fix. V2 is append-only so an existing local database can migrate normally; if it already contains duplicate automatic sessions for one Moscow date, the unique-index migration stops instead of silently concealing them.
