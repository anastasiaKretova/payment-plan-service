# Progress

## Done
- VAN: platform, Memory Bank, Level 3, domain/structure decisions
- PLAN: requirements, components, phases, REST/table sketch, creative flags
- Follow-up decisions: fixed schedules starting on purchase day, two-decimal currencies, Moscow time/02:00 job, and safe idempotent collection rules
- CREATIVE decision: Order lifecycle is NEW → APPROVED | EXPIRED; plans have no waiting/expiry status and become ACTIVE only after successful first collection
- CREATIVE architecture and algorithm documents drafted
- CREATIVE reviewed and completed; all cancellation transitions deferred from v1
- Generated skeleton verified with `./gradlew test` on 2026-09-03
- Git initialized; private GitHub repository published at `anastasiaKretova/payment-plan-service`
- Future cancellation semantics clarified: DRAFT may later be cancelled by anti-fraud; ACTIVE only by refund/reversal
- BUILD Phase 1: JPA/Flyway/PostgreSQL/Testcontainers dependencies and configuration
- BUILD Phase 1: local PostgreSQL Compose service and Flyway wiring
- BUILD Phase 1: full Spring context verified against temporary PostgreSQL with `./gradlew test` on 2026-09-20
- BUILD Phase 2: framework-free Money, typed ids, domain error hierarchy, and Clock port
- BUILD Phase 2: 11 kernel unit tests; full suite of 12 tests passes on 2026-09-20
- Design refinement: Money accepts any positive minor-unit value, while Order creation requires at least `1.00` of its currency
- Removed unused Money `plus`; aggregate ids now live beside their domain classes
- BUILD Phase 3 implemented locally: Order domain, feature-local ids, evolving Flyway V1 initial schema, repository adapter, create/get services
- Full Phase 3 suite: 17 tests pass, including PostgreSQL create/get and Hibernate schema validation
- Simplified Order persistence after review: expiry is derived; approval time, selected-plan id, and activation reservation fields were removed
- Removed Order version counter; locking will be revisited with real concurrent status transitions
- Kept CreateOrderService and GetOrderService separate as one-use-case classes; this is an architecture choice, not Kotlin-specific
- Replaced the empty V1 baseline and V2 first-table migration with a single pre-release `V1__initial_schema.sql`; remaining base tables will join V1 before it is frozen
- BUILD Phase 4A implemented locally: plan/installment domain, three schedule policies, exact split, minimal V1 tables, repositories, and read services
- POST `/orders/create` accepts shop `externalId` plus nested Money and atomically persists Order plus three DRAFT plans
- Removed the premature Order expiry-scan index; Phase 5 will use a dedicated PostgreSQL-backed expiration-task queue instead of scanning Orders
- Removed redundant plan/installment lookup indexes because their `(order_id, schedule_type)` and `(plan_id, sequence_number)` unique indexes already support those leading-column lookups
- Verified the exact REST-free Phase 4A snapshot: all 23 tests pass with `./gradlew clean test` on 2026-09-23
- Phase 4A committed and pushed as `3d476f9 Add draft payment plans and schedules`
- BUILD Phase 4B complete: committed YAML is the source of truth; OpenAPI Generator 7.25.0 generates Boot 4 Kotlin models and API interfaces under ignored `build/generated`
- Controllers implement generated `OrdersApi`/`PlansApi`; handwritten code is limited to domain orchestration, explicit boundary mapping, and exception handling
- Initial Phase 4B suite passed 28 tests, including five MockMvc contract/behavior tests and a generated-schema validation check
- Phase 4B refinement in progress: create route moved to `/orders/create`, plan resource shortened to `/plans`, and shop-supplied `externalId` added throughout API/domain/persistence
- Refined Phase 4B suite: all 29 tests pass, including ExternalOrderId domain validation and PostgreSQL round-trip
- Schedule refinement: regular installments are rounded up and the exact remainder is placed last, making the final installment equal to or smaller than the earlier ones
- Full 29-test suite remains green after the schedule-rounding refinement; this refinement is not committed yet
- Phase 5A activation implemented: SELECTED state, parent-Order lock, partial unique SELECTED/ACTIVE index, generated activate endpoint, local stub, and HTTP neighbor adapter
- PaymentSession model refinement: external transaction state moved off Installment into one-to-many `payment_sessions`; retries use new session ids/redirects while duplicate delivery reuses the current session
- Full 34-test suite is green for committed activation and PaymentSession history
- Phase 5B callback implemented with token authentication, atomic success finalization, deadline-aware decline handling, and duplicate-result idempotency
- Deadline rule refined: it gates only new PaymentSession creation. An in-progress payment may finish after the deadline; its late success approves Order and its late decline expires Order.
- Redundant public Order-not-found branches after FK-backed plan lookup were replaced by internal invariant checks; Order now owns the reusable payment-start guard.
- Full 42-test suite was green for Phase 5B, committed and pushed as `a8a0f1c`.
- Phase 5C expiry implemented, committed, and pushed as `dbb8a54`: transactional task enqueue, `execute_at` index, bounded `FOR UPDATE SKIP LOCKED` worker, one-shot consumption, and scheduled polling.
- The worker expires a due NEW Order only when no first-payment session is CREATED/PENDING. Otherwise it removes the task and payment callback/reconciliation owns completion.
- Full 44-test suite was green for committed Phase 5C.
- Phase 5D reconciliation simplified locally: no separate task table or leases. A partial `(created_at, id)` index contains only CREATED/PENDING sessions, and a bounded scheduled query reads old unfinished sessions directly. A process-local keyset cursor advances between batches and wraps. A later review fix freezes the age cutoff for each scan so continuous new arrivals cannot prevent wrapping and starve old sessions.
- HTTP start has a configurable two-second timeout and one immediate transport retry with the same idempotency key. Background CREATED replay remains only for crash/ambiguous-response recovery; PENDING sessions query status.
- Callback and recovery share one terminal finalizer. All 48 tests pass after the cursor fairness test.
- Separate post-5D cleanup complete: JPA adapters own public `get…` not-found errors and internal `require…` invariant errors, while optional `find…` stays nullable. Application services no longer construct lookup errors or repeat null checks; an unnecessary selected-plan search was removed. All 49 tests pass.
- First-payment `paymentMethodId` receipt and atomic persistence passed 50 tests and was committed/pushed as `0ab885e`. Checkout consent and the neighbor's card binding are assumed; no mandate id or raw card data is stored.
- Bounded later collection at/after 02:00 Moscow, card-reference request, durable PaymentSession claims, next-day OVERDUE retry, and PAID finalization are implemented. A PostgreSQL test covers a decline arriving the day after the attempt and blocks another attempt until the following date. This was committed/pushed as `66e81ad` with 52 passing tests.
- ACTIVE → COMPLETED on the last successful installment keeps the opaque card reference and extends the existing unique chosen-plan index to COMPLETED. Unit, PostgreSQL, and REST checks cover intermediate ACTIVE and final COMPLETED states; all 54 tests pass.
- Review bug fixed: persist an automatic attempt's Moscow date and enforce one `(installment_id, automatic_attempt_date)` at the database level. V2 backfills existing later-installment sessions and adds the index without changing V1. This closes a race not covered by the due-query history check alone, while leaving first-payment retries unrestricted. PostgreSQL and domain tests added; all 56 tests pass.
- Review bug fixed: keep reconciliation's `createdBefore` fixed across a scan, then refresh it after the cursor wraps. This prevents new sessions from indefinitely delaying a repeated status check on an old PENDING payment with a lost callback. A PostgreSQL regression test covers continuous arrivals and eventual SUCCEEDED finalization; all 57 tests pass.
- Review bug fixed: a callback can finish a PaymentSession during a repeated activation's gateway call. Recording the same `transactionId` on that terminal session returns the current ACTIVE plan instead of a 409; it never reverts SUCCEEDED to PENDING. A PostgreSQL race test covers this; all 58 tests pass.
- Review bug fixed: cap `customerId` at 255 in the OpenAPI request and domain value object to match PostgreSQL `VARCHAR(255)`. REST returns 400 before persistence for 256 characters; 255 is accepted. Boundary tests added; all 60 tests pass.
- Review bug fixed: cap Money at `Long.MAX_VALUE` minor units and return 400 `AMOUNT_TOO_LARGE` above it. The reported `92233720368547758.0` is valid; `.07` is the exact maximum and `.08` is the first overflow. REST and unit tests cover the boundary; all 63 tests pass.
- Review bug fixed: activation response uses the actual PaymentSession status returned with the plan from the Order-locked recording transaction instead of always PENDING. OpenAPI enum includes SUCCEEDED and DECLINED; two MockMvc/PostgreSQL callback-race tests cover both. All 65 tests pass.

- Phase 6 complete locally: explicit DB health component exposure without connection details; isolated PostgreSQL UP/DOWN test verifies 200/503. Targeted `DatabaseHealthTests` run passed (1 test). English README covers Compose/IDE startup, env defaults, fixed schedule policies and stub callback walkthrough. Version-scope section removed at the user's request.

- Post-review fix: HttpPaymentModeTests reproduced missing RestClient.Builder before the fix. Added spring-boot-starter-restclient. A full HTTP activation now sends 25 RUB of a 100 RUB order with an idempotency key to a local test provider and returns its transaction ID and redirect. PostgreSQL 17, all 67 tests and bootJar passed.

- HTTP startup fix pushed as 18f37c7. The next fix maps plans and installments bidirectionally with cascade persist/merge, ordered by sequence number. All three full-plan reads use JOIN FETCH. The due query locks the same rows and returns IDs only. Both new PostgreSQL tests failed before the change (two statements and SELECTED/PAID) and passed afterward. Full suite: 69 passed.

- JPA plan read fix pushed as 8be141f. Added two Spring scheduling tests with a blocked collection service. On the old configuration, expiration stalled. With separate order and payment schedulers, expiration continues and reconciliation runs on the collection thread after release. All 71 tests passed.

- After review, added a test that checks `corePoolSize == 1` on both running Spring schedulers. All three SchedulingTests passed in the targeted run.

- Scheduler isolation pushed as 2a2b52b. Added OpenAPI validation for NUL in customerId, externalId, transactionId and paymentMethodId, plus a 255-character transactionId limit. Invalid input returns 400. Missing, empty and incorrect callback tokens return 401 with INVALID_PAYMENT_CALLBACK_TOKEN. OpenAPI describes both first and automatic payments.
- The HTTP adapter rejects invalid provider IDs. A local HTTP test with PostgreSQL verified 502 for a 256-character or NUL-containing transactionId and a successful retry at 255 characters with the same idempotency key. All 77 tests passed.

## Manual first-payment retries
- First payment now requires a manual retry after an unanswered start. No immediate or background replay. A retry reuses the same session until the original order deadline. A late start response cannot change CREATED to PENDING or return a redirect. PENDING can finish after the deadline. The provider must require interactive confirmation for the first charge.
- V3 restores consumed expiry tasks for NEW orders with a first CREATED session and excludes interactive CREATED rows from the reconciliation index. Stop older instances before starting V3 to prevent a worker from consuming restored tasks or accepting a late response.
- Added seven PostgreSQL lock contention cases, one exact-deadline check and one direct repository test for mixed reconciliation pages. All 89 tests passed. The clock used by the application is unchanged.
- Keep SystemClock for the current single-instance setup. Before deploying across hosts, revisit the case where the expiry worker consumes the task for PENDING while a slower callback instance records a decline before its local deadline and leaves the order NEW.

## Not started
- Future functionality outside v1 (refunds, cancellation, debtor handling); no implementation authorized yet.

## Next
Discuss idempotency for order creation. Visibility of the latest declined payment when polling a plan is also open.
