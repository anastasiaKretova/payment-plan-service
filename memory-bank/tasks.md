# Memory Bank: Tasks

## Current Task
**v1 payment-plan-service** — Kotlin/Spring BNPL: order, draft plans, one ACTIVE schedule, daily collection via a neighboring payment service.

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
- [x] Create a **NEW Order** (`customerId`, `Money`, `createdAt`; `expiresAt` is computed as `createdAt + 30 minutes`). Order lifecycle: `NEW → APPROVED | EXPIRED`.
- [ ] On order create, generate **several DRAFT PaymentPlans** (full installment schedules); keep all offers (do not delete).
- [ ] A NEW Order expires 30 minutes after creation. Before expiry, the user can select any DRAFT and retry its first payment. On timeout Order becomes `EXPIRED`; its plans remain historical `DRAFT` records but cannot be activated.
- [ ] Selecting a draft immediately claims and attempts its first installment while Order is NEW and the plan remains DRAFT. Success atomically marks the installment `PAID`, Order `APPROVED`, selected plan `ACTIVE`, and sibling drafts `REJECTED`. Failure leaves Order NEW and plans DRAFT and returns the first installment to a retryable state. At most one ACTIVE plan per order.
- [ ] Plan completes when all its installments are `PAID`: `ACTIVE → COMPLETED`.
- [ ] **Daily job at 02:00 Europe/Moscow** scans ACTIVE plans for due `SCHEDULED`/`OVERDUE` installments and stale `PENDING` attempts. Claim via conditional update to `PENDING`, call the neighbor outside the DB transaction with a stable per-installment `collectionKey`, then finalize. Success → `PAID` + `paidAt` + `externalPaymentId`; failure → `OVERDUE`; retries reuse the same key. Never collect `PAID`.
- [ ] Generate exactly three immutable DRAFT schedules: 4 × every 14 days, 4 × every 28 days, 6 × every 28 days. The first installment is due on the order creation date; later dates add the fixed interval. Intervals are fixed days, not calendar months.
- [ ] Read APIs: order, list of plans (history), plan with installments.

### Out of v1
- Refunds / REFUNDED / PARTIALLY_REFUNDED
- Plan cancellation transitions: `DRAFT → CANCELLED` may be used by a future anti-fraud/business rejection flow; `ACTIVE → CANCELLED` is introduced only with a future refund/reversal flow
- Customer entity, local Payment aggregate, queue of upcoming payments
- Real acquiring (neighbor is a port + HTTP client; stub adapter for local/dev)
- Separate plan-level `AWAITING_PAYMENT` / `APPROVING` status (`DRAFT` + first installment `PENDING` is sufficient)

### Technical constraints
- Package-by-feature: `order/`, `plan/`, `common/`, `application/`
- PostgreSQL + Flyway + Spring Data JPA; Testcontainers in tests
- Domain without Spring; JPA in `persistence`
- `Money` in `common/` (positive amount + ISO 4217 currency with exactly two fraction digits; reject input with more than two decimal places)
- Partial unique index: one ACTIVE plan per `order_id`
- Kotlin 2.3.21, Spring Boot 4.1.1, Java 21, existing webmvc/validation/actuator

## Component Analysis

| Component | Changes | Depends on |
|---|---|---|
| Gradle / `application.properties` | JPA, Flyway, Postgres, Testcontainers; datasource + flyway config | — |
| `compose.yaml` | Postgres for local run | — |
| `common/` | `Money`, domain errors, clock port | — |
| `order/domain` | Order aggregate, create use-case | Money |
| `order/persistence` | `orders` table, JPA adapter | Flyway, Order |
| `order/api` | REST create/get order | Order + plan offer use-case |
| `plan/domain` | PaymentPlan, Installment, statuses, schedule factory, activate/collect/complete | Order id, Money, collector port |
| `plan/persistence` | `payment_plans`, `installments`, unique ACTIVE | Plan aggregate |
| `plan/infrastructure` | HTTP `PaymentCollector` + stub | Collector port |
| Root package / `application/` | Keep `PaymentPlanServiceApplication` in the root package; scheduling/configuration lives in `application/` | Collect use-case |

## Technology validation

### Stack (locked)
- Runtime: already in repo (Boot 4.1.1, Kotlin, Java 21, Gradle 9.7.1 wrapper)
- Add: `spring-boot-starter-data-jpa`, Kotlin JPA plugin, Flyway + Postgres, `postgresql`, Testcontainers
- HTTP client for neighbor: Spring `RestClient` (or WebClient) behind `PaymentCollector`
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

**orders:** `id`, `customer_id`, `amount`, `currency`, `status`, `created_at`. Expiry is derived; approval time, selected/activation plan ids, and speculative optimistic-lock version are not stored.

**payment_plans:** `id`, `order_id`, `status`, `policy_code`, `installment_count`, `interval_days`, `created_at`  
Unique: `(order_id) WHERE status = 'ACTIVE'`

**installments:** `id`, `plan_id`, `sequence`, `amount`, `currency`, `due_date`, `status`, `collection_key`, `collection_started_at`, `paid_at`, `external_payment_id`  
FK to plan; loaded with plan aggregate.

## REST v1 (locked in CREATIVE draft)

- `POST /orders` — body: customerId, money; creates NEW order + DRAFT plans; returns order, expiry, and drafts
- `GET /orders/{orderId}` — order summary and selected plan id when approved
- `GET /orders/{orderId}/plans` — history of offers
- `GET /payment-plans/{planId}` — plan + installments
- `POST /payment-plans/{planId}/activate` — select draft and immediately attempt installment #1; the plan becomes ACTIVE only on successful collection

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

### Phase 4 — Plan drafts + confirm
- [ ] Schedule policy + split algorithm + tests
- [ ] PaymentPlan/Installment domain + tables
- [ ] Create drafts with order; confirm; list history
- [ ] REST as above (without collect)

### Phase 5 — Collect + complete
- [ ] `PaymentCollector` port; stub; optional HTTP adapter
- [ ] Daily scan job + PENDING/PAID/OVERDUE
- [ ] Mark plan COMPLETED when all installments are PAID
- [ ] Unique ACTIVE constraint tests

### Phase 6 — Hardening
- [ ] Actuator health (db)
- [ ] README: compose, env, how drafts are configured

## Testing strategy
- Unit: Money, split/rounding, Order expiry, status transitions (activate success/failure, later collection, completion)
- Integration (Testcontainers): create NEW order+drafts, activation requires successful first collection, retry within 30 minutes, Order expiry leaves plans DRAFT/non-actionable, uniqueness of ACTIVE, job collection, and completion
- Web: MockMvc on REST (context + testcontainers or `@SpringBootTest`)

## Challenges and mitigations

| Challenge | Mitigation |
|---|---|
| Double collect / lost response | Conditional claim to `PENDING`; stable per-installment `collectionKey`; stale-PENDING recovery; neighbor idempotency |
| Money vs JPA | Store `NUMERIC` + `VARCHAR(3)`; mapper at persistence boundary |
| One ACTIVE | Partial unique index in Flyway + domain check |
| Neighbor absent locally | Stub collector (success/fail by config) |
| Rounding last installment | Split integer minor units; remainder on last row; test sum = order amount |
| Boot 4 / Flyway artifact names | Verified in Phase 1: use `spring-boot-starter-flyway` plus `flyway-database-postgresql` |

## Documentation plan
- [ ] README: run Postgres, env vars, neighbor stub
- [x] Status machines documented in `systemPatterns.md` and CREATIVE documents
- [ ] No separate public API docs beyond README endpoints until OpenAPI is wanted (out of v1 unless cheap)

## Creative phases required
- [ ] UI/UX Design — **No**
- [x] Architecture Design — documented and jointly approved
- [x] Algorithm Design — documented and jointly approved

## Checkpoints
- [x] Requirements verified (from VAN)
- [x] Components identified
- [x] Creative phases completed
- [ ] Implementation tested
- [x] Memory Bank updated through BUILD Phase 1

## Current status
- Phase: BUILD
- Status: Phase 3 implemented and tested locally; awaiting user review before commit. Next implementation phase: Phase 4 (plans)
- Blockers: none. The generated Gradle skeleton is healthy.

## Git workflow
- Never commit or push implementation changes until the user has reviewed the result and explicitly confirmed the commit.
