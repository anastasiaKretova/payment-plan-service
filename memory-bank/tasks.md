# Memory Bank: Tasks

## Current Task
**v1 payment-plan-service** — Kotlin/Spring BNPL: order, alternative plans, one selected/active schedule, and collection via a neighboring payment service.

## Complexity
**Level 3 — Intermediate Feature**

Workflow: **VAN → PLAN → CREATIVE → BUILD → REFLECT**

## Status
- [x] Platform detection
- [x] Memory Bank created
- [x] Complexity determined (Level 3)
- [x] Joint structure discussion (core domain/structure locked)
- [x] PLAN: package map, entity list, v1 boundaries
- [x] CREATIVE draft: architecture (API + persistence mapping) + algorithm (schedule split, collect transitions)
- [x] CREATIVE review: jointly validated and approved the two design documents
- [ ] BUILD: implementation
- [ ] REFLECT

---

# Feature Planning Document

## Requirements Analysis

### Core requirements
- [x] Create a **NEW Order** (`externalId` supplied by the shop, `customerId`, `Money`, `createdAt`; `expiresAt` is computed as `createdAt + 30 minutes`). Order lifecycle: `NEW → APPROVED | EXPIRED`.
- [x] On order create, generate **three DRAFT PaymentPlans** (full installment schedules); keep all offers (do not delete).
- [x] A NEW Order gets a durable one-shot task for 30 minutes after creation. Before expiry, the user can select any DRAFT or retry the already SELECTED plan. At timeout, Order becomes EXPIRED unless a first-payment session is already CREATED/PENDING; that session then owns finalization. Plans retain their historical DRAFT/SELECTED states.
- [x] `POST /plans/{planId}/activate` atomically changes the chosen plan `DRAFT → SELECTED`, then creates the first-payment session with the neighboring payment service and returns that transaction/session to the frontend without waiting for payment completion. At most one SELECTED/ACTIVE plan per order.
- [x] An authenticated external callback applies the first-payment result. Success atomically marks the session SUCCEEDED, installment PAID, Order APPROVED, selected plan ACTIVE, and sibling drafts REJECTED. Decline leaves installment SCHEDULED and plan SELECTED; at or after the deadline it also expires a still-NEW Order.
- [x] A durable one-shot expiry worker processes due NEW Orders in bounded `SKIP LOCKED` batches. Without a CREATED/PENDING first-payment session it expires Order; with one it deletes the task and hands finalization to callback/reconciliation.
- [x] Bounded indexed recovery of old CREATED/PENDING PaymentSessions is the fallback for crashes, ambiguous create responses, and missing callbacks. No separate task table is used. A `(created_at, id)` cursor advances between batches and wraps at the end; its age cutoff stays fixed for each scan so new arrivals cannot starve repeated checks of old PENDING rows. CREATED repeats start with the same idempotency key; PENDING polls the neighbor status.
- [x] Plan completes when all its installments are `PAID`: `ACTIVE → COMPLETED`.
- [x] **Minute worker from 02:00 Europe/Moscow** scans ACTIVE plans for due `SCHEDULED`/`OVERDUE` installments and creates PaymentSessions using the opaque card reference returned by the neighbor after first-payment success. Installments never become PENDING; success changes SCHEDULED/OVERDUE to PAID. A definite later-payment decline changes SCHEDULED → OVERDUE (or keeps OVERDUE), and the next new attempt waits until the following Moscow date; no more than one new automatic attempt per installment per day. Repeat without a cap until PAID; additional debtor handling is deferred.
- [x] Generate exactly three immutable DRAFT schedules: 4 × every 14 days, 4 × every 28 days, 6 × every 28 days. The first installment is due on the Moscow order creation date; later dates add the fixed interval. Intervals are fixed days, not calendar months.
- [x] Contract-first read APIs: order, list of plans (history), plan with installments.

### Out of v1
- Refunds / REFUNDED / PARTIALLY_REFUNDED
- Plan cancellation transitions: `DRAFT → CANCELLED` may be used by a future anti-fraud/business rejection flow; `ACTIVE → CANCELLED` is introduced only with a future refund/reversal flow
- Customer entity, local Payment aggregate, external broker / queue of upcoming installment payments
- Real acquiring (neighbor is a port + HTTP client; stub adapter for local/dev)
- Additional plan-level waiting statuses beyond the explicit `SELECTED` state

### Technical constraints
- Package-by-feature: `order/`, `plan/`, `common/`, `application/`
- PostgreSQL + Flyway + Spring Data JPA; Testcontainers in tests
- Domain without Spring; JPA in `persistence`
- `Money` in `common/` (positive amount + ISO 4217 currency with exactly two fraction digits; reject input with more than two decimal places)
- Partial unique index: one SELECTED/ACTIVE/COMPLETED plan per `order_id`
- Kotlin 2.3.21, Spring Boot 4.1.1, Java 21, existing webmvc/validation/actuator

## Component Analysis

| Component | Changes | Depends on |
|---|---|---|
| Gradle / `application.properties` | JPA, Flyway, Postgres, Testcontainers; datasource + flyway config | — |
| `compose.yaml` | Postgres for local run | — |
| `common/` | `Money`, domain errors, clock port | — |
| `order/domain` | Order aggregate, create use-case | Money |
| `order/persistence` | `orders` table, JPA adapter | Flyway, Order |
| `order/api` | Generated REST contract + handwritten create/get adapter | Order + plan offer use-case |
| `plan/domain` | PaymentPlan, Installment, statuses, schedule factory, activate/collect/complete | Order id, Money, collector port |
| `plan/persistence` | `payment_plans`, `installments`, unique SELECTED/ACTIVE | Plan aggregate |
| `plan/integration` | HTTP `PaymentSessionGateway` + local stub | Payment-session port |
| Root package / `application/` | Keep `PaymentPlanServiceApplication` in the root package; scheduling/configuration lives in `application/` | Collect use-case |

## Technology validation

### Stack (locked)
- Runtime: already in repo (Boot 4.1.1, Kotlin, Java 21, Gradle 9.7.1 wrapper)
- Add: `spring-boot-starter-data-jpa`, Kotlin JPA plugin, Flyway + Postgres, `postgresql`, Testcontainers
- HTTP client for neighbor: Spring `RestClient` behind `PaymentSessionGateway`
- Scheduling: `spring-boot-starter` scheduling (`@EnableScheduling`) or Boot 4 equivalent

### Proof of concept
- Existing `PaymentPlanServiceApplication` is the Boot hello-world.
- `./gradlew test` was executed successfully on the generated skeleton on 2026-09-03.

### Dependencies to add in BUILD (do not invent extra frameworks)
- JPA + Flyway + Postgres driver
- Testcontainers PostgreSQL + Spring Boot testcontainers
- Optional: `kotlin-test` already present; MockK if we mock the collector

## Proposed package map

```text
dev.kretova.paymentplan
  PaymentPlanServiceApplication.kt  # keep at root so component scanning sees all features
  application/          # scheduling and configuration
  common/
    money/
    error/
    time/               # Clock
  order/
    domain/             # Order and its OrderId/CustomerId
    api/
    persistence/
  plan/
    domain/             # PaymentPlan, Installment, SchedulePolicy, collect port
    api/
    persistence/
    infrastructure/     # RestClient collector + stub
```

## Proposed tables (logical)

**orders:** `id`, `external_id`, `customer_id`, `amount`, `currency`, `status`, `created_at`. `id` is the service UUID; `external_id` is the shop's order identifier and is not globally unique without a shop/merchant identity. Expiry is derived; approval time, selected/activation plan ids, and speculative optimistic-lock version are not stored.

**payment_plans:** `id`, `order_id`, `status`, `schedule_type`, `payment_method_id`. Count and interval are derived from the schedule type; creation time is derived from Order. A partial unique index permits at most one SELECTED/ACTIVE/COMPLETED row per Order.

**installments:** `id`, `plan_id`, `sequence_number`, `amount`, `currency`, `due_date`, `status`. Attempt state and external ids do not belong to the obligation row.

**payment_sessions:** `id`, `installment_id`, nullable `external_transaction_id`, `status`, `created_at`. One installment may have multiple sessions; session id is the neighbor idempotency key. Partial unique indexes permit at most one CREATED/PENDING session per installment and uniquely identify callbacks by external transaction id.

## REST v1 (locked in CREATIVE draft)

The committed OpenAPI document is the source of truth. Gradle generates DTOs and server interfaces; controllers only implement and map them. Generated files are not edited manually.

- `POST /orders/create` — nested body `{ externalId, customerId, money: { amount, currency } }`; creates NEW order + three DRAFT plans; returns order, computed expiry, and draft summaries
- `GET /orders/{orderId}` — order money, status, creation time, and computed expiry
- `GET /orders/{orderId}/plans` — history of offers
- `GET /plans/{planId}` — plan + installments
- `POST /plans/{planId}/activate` — select the draft, create the neighbor-owned first-payment session, return `202` with its transaction and redirect URL; the plan becomes ACTIVE only after an asynchronous success result

Daily collect is **not** a public “pay now” API. There is no internal job-trigger HTTP endpoint in v1; tests call the use-case directly.

## Design decisions already locked (VAN)
- Aggregates, statuses, daily scan, Money, Postgres, no local Payment — see `systemPatterns.md`

## CREATIVE design documents
- **Architecture:** `memory-bank/creative-architecture.md` — REST resources, domain/JPA mapping, transaction boundaries, repository ports/adapters, HTTP/stub collector wiring, jobs and configuration.
- **Algorithms:** `memory-bank/creative-algorithms.md` — Money split, fixed schedules, derived Order expiry, first-payment success/failure, idempotent recovery, and completion. Cross-plan activation concurrency is open until the payment flow is implemented.
- **UI/UX:** not applicable — REST only.

## Implementation strategy

### Phase 1 — Platform
- [x] Initialize Git, commit the generated skeleton, and publish private GitHub repository
- [x] Gradle: JPA, Flyway, Postgres, Testcontainers; scheduling support is already available through Spring Context
- [x] `compose.yaml` PostgreSQL 17 for local run
- [x] Flyway V1 initial schema + Testcontainers smoke test that starts the full context against PostgreSQL and verifies migration V1

### Phase 2 — Kernel
- [x] `Money` + tests (positive, two-decimal ISO currency, exact minor units; no speculative arithmetic API)
- [x] Domain error hierarchy; typed ids are defined beside their owning aggregate instead of in `common`
- [x] `Clock` port and system implementation

### Phase 3 — Order
- [x] Order domain, feature-local `OrderId`/`CustomerId`, lifecycle tests
- [x] Flyway V1 initial schema with `orders` + repository port/JPA adapter
- [x] Separate transactional create/get use-case classes; minimum `1.00` order validation
- [x] PostgreSQL integration test for create/get and schema validation

### Phase 4A — Plan drafts
- [x] Schedule policy + exact minor-unit split algorithm + tests
- [x] Feature-local PaymentPlan/Installment ids and domain; minimal tables added to evolving V1
- [x] Atomically create three drafts with Order; list history and full schedule

### Phase 4B — Contract-first REST
- [x] Add OpenAPI specification for nested-Money create/read endpoints and stable error responses
- [x] Configure Gradle generation of DTOs and server interfaces; generated output is not handwritten or edited
- [x] Make REST controllers implement generated interfaces and map API types to domain types
- [x] Keep activation endpoint deferred to Phase 5 because DRAFT cannot become ACTIVE without successful first collection

### Phase 5 — Activation + expiration + collect + complete
- [x] `PaymentSessionGateway` port, local stub, HTTP adapter, generated activation endpoint, parent-Order lock, and partial unique SELECTED/ACTIVE index
- [x] Refactor external state from Installment into one-to-many PaymentSession history with per-session idempotency keys; the first installment remains SCHEDULED through first-payment declines until success
- [x] Authenticated first-payment callback with atomic/idempotent terminal result finalization
- [x] Receive opaque `paymentMethodId` from successful first-payment callback or status lookup and persist it on the ACTIVE plan (`0ab885e`, pushed)
- [x] Durable bounded reconciliation fallback for missing callbacks
- [x] PostgreSQL-backed `order_expiration_tasks`: transactional enqueue, due-time index, bounded one-shot `SKIP LOCKED` worker, and payment-in-progress handoff tests
- [x] Bounded scan at/after 02:00 Moscow for due SCHEDULED/OVERDUE installments; create durable PaymentSession attempts with saved card reference, retry after later-payment decline on the next Moscow date, and continue daily without a cap until PAID
- [x] Mark plan COMPLETED when all installments are PAID; keep COMPLETED in the existing chosen-plan index and cover the transition in unit/PostgreSQL tests
- [x] Fix review bug: guard one automatic PaymentSession per installment per Moscow date with a partial unique database index; keep interactive first-payment retries unrestricted
- [x] Fix review bug: freeze reconciliation's age cutoff until the keyset cursor wraps, so continuous new sessions cannot starve old PENDING payments
- [x] Fix review bug: a repeated activation accepts its already-finalized PaymentSession with the same `transactionId` after a concurrent callback
- [x] Fix review bug: reject `customerId` longer than the 255-character database column at the generated REST boundary and in the domain
- [x] Fix review bug: validate Money against `Long.MAX_VALUE` minor units before converting to Long; return 400 instead of a server error for overflowing amounts
- [x] Fix review bug: return actual PaymentSession status in activation response after a concurrent callback, with PENDING/SUCCEEDED/DECLINED in OpenAPI

### Phase 6 — Hardening
- [x] Actuator health (db): explicit exposure, component states without connection details, PostgreSQL UP/DOWN integration test
- [x] English README: compose, env, how drafts are configured and stub callback walkthrough; no version-scope section

## Testing strategy
- Unit: Money, split/rounding, Order expiry, status transitions (activate success/failure, later collection, completion)
- Integration (Testcontainers): create NEW order+drafts, activation requires successful first collection, retry within 30 minutes, Order expiry leaves plans DRAFT/non-actionable, uniqueness of ACTIVE, job collection, and completion
- Web: MockMvc on REST (context + testcontainers or `@SpringBootTest`)

## Challenges and mitigations

| Challenge | Mitigation |
|---|---|
| Double collect / lost response | One non-terminal PaymentSession per installment; stable per-session idempotency key; stale-session recovery |
| Money vs JPA | Store `NUMERIC` + `VARCHAR(3)`; mapper at persistence boundary |
| One SELECTED/ACTIVE | Parent-Order pessimistic lock plus partial unique index in Flyway |
| Neighbor absent locally | Stub session gateway; simulate terminal results through authenticated callbacks |
| Rounding last installment | Round regular payments up in integer minor units; make the last payment equal or smaller; test sum = order amount |
| Boot 4 / Flyway artifact names | Verified in Phase 1: use `spring-boot-starter-flyway` plus `flyway-database-postgresql` |

## Documentation plan
- [x] README: run Postgres, env vars, neighbor stub
- [x] Status machines documented in `systemPatterns.md` and CREATIVE documents
- [x] OpenAPI document is the public contract and the source for generated server types

## Creative phases required
- [ ] UI/UX Design — **No**
- [x] Architecture Design — documented and jointly approved
- [x] Algorithm Design — documented and jointly approved

## Checkpoints
- [x] Requirements verified (from VAN)
- [x] Components identified
- [x] Creative phases completed
- [x] Implementation tested through local BUILD Phase 6 (targeted DB health integration test)
- [x] Memory Bank updated through local BUILD Phase 6

## Current status
- Phase: BUILD
- Status: Phases 1–6 are implemented. Phase 6 is tested locally; the user approved its commit and push.
- Blockers: none. The generated Gradle skeleton is healthy.

## Git workflow
- Never commit or push implementation changes until the user has reviewed the result and explicitly confirmed the commit.
