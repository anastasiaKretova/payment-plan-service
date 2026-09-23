# Creative Architecture

## Scope and boundary

`payment-plan-service` owns a checkout Order snapshot, alternative payment schedules, installment obligations, and their statuses. A neighboring payment service owns the actual money movement. This service sends collection commands and stores only the result (`externalPaymentId`, `paidAt`), not a local Payment ledger.

## Lifecycle

### Order

`NEW → APPROVED | EXPIRED`

- Order is created as NEW. `expiresAt` is derived from persisted `createdAt + 30 minutes`; it is not stored separately.
- APPROVED means the first installment of the selected plan was collected successfully.
- EXPIRED means no collection attempt was successfully completed within the checkout window.
- A collection attempt that started before expiry may finish after the deadline. Success wins; definite failure then expires the Order.
- APPROVED and EXPIRED are terminal in v1. Completing the later plan does not rewrite Order history.

### PaymentPlan

`DRAFT → ACTIVE | REJECTED`; `ACTIVE → COMPLETED`

- All three proposed schedules start as DRAFT.
- Successful first collection makes the selected plan ACTIVE and sibling plans REJECTED.
- Order expiry leaves its plans DRAFT for historical display, but application rules make them non-actionable.
- Post-v1, `DRAFT → CANCELLED` may represent anti-fraud/business rejection and `ACTIVE → CANCELLED` may represent a refund/reversal outcome. Neither transition is part of the v1 state machine.

### Installment

- DRAFT activation: `SCHEDULED → PENDING → PAID | SCHEDULED`.
- Regular ACTIVE collection: `SCHEDULED | OVERDUE → PENDING → PAID | OVERDUE`.
- Unknown external outcomes remain recoverable PENDING attempts and always reuse the same collection key.

## Components and packages

```text
dev.kretova.paymentplan
  PaymentPlanServiceApplication.kt
  application/
    config/
    scheduling/
  common/
    money/
    error/
    time/
  order/
    domain/
    application/
    api/
    persistence/
  plan/
    domain/
    application/
    api/
    persistence/
    infrastructure/collector/
```

- Keep `PaymentPlanServiceApplication` in the root package so default component scanning sees every feature.
- Domain packages contain no Spring or JPA annotations.
- Application services orchestrate repositories, transactions, and the collector port.
- Persistence packages contain JPA records/entities, Spring Data repositories, custom claim queries, and domain mappers.
- `PaymentCollector` is an outbound port in the plan application/domain boundary. Local stub and HTTP implementations are infrastructure adapters.

## Public REST API

| Method | Path | Result |
|---|---|---|
| POST | `/orders/create` | Create NEW Order from shop `externalId` and three DRAFT schedules; return `201` with expiry and plan summaries |
| GET | `/orders/{orderId}` | Order state, computed expiry, and money; selected plan is derived from plan data when needed |
| GET | `/orders/{orderId}/plans` | All offered plans, including DRAFT history below an expired Order |
| GET | `/plans/{planId}` | Full schedule and installment statuses |
| POST | `/plans/{planId}/activate` | Phase 5: immediately attempt installment #1; no request body in v1 |

The activation response is synchronous when the neighbor gives a definite result:

- `200 OK`: first installment PAID, Order APPROVED, chosen plan ACTIVE.
- `422 Unprocessable Content` with `FIRST_PAYMENT_DECLINED`: Order remains NEW and plan DRAFT; retry is allowed before expiry.
- `410 Gone` with `ORDER_EXPIRED`: the Order can no longer approve a plan.
- The exact conflict response for simultaneous activation requests will be fixed together with the Phase 5 concurrency mechanism.
- `409 Conflict` with `ORDER_ALREADY_APPROVED`: another plan is already active.
- `202 Accepted` with `PAYMENT_RESULT_PENDING`: external result is unknown; recovery continues using the same idempotency key.

API errors use a stable body: `code`, `message`, `timestamp`, optional `details`.

The REST layer is contract-first. `src/main/openapi/payment-plan-service.yaml` is the source of truth; OpenAPI Generator creates request/response models and server interfaces under ignored `build/generated/openapi`, and handwritten controllers implement those interfaces and map generated API types to the domain. Generated sources are build output and are never edited manually. Generation guarantees structural agreement with the contract; business semantics remain protected by domain rules and tests.

## Neighbor contract

```text
PaymentCollector.collect(
  collectionKey,
  customerId,
  orderId,
  planId,
  installmentId,
  money
) -> Collected | Declined | Unknown
```

- `collectionKey` is stable for the installment and unique in this service.
- The neighbor must guarantee idempotency for that key.
- `Collected` contains `externalPaymentId` and `paidAt`.
- `Declined` is a definite no-charge result and is safe to offer for retry.
- `Unknown` means timeout/connection loss; it must not be treated as a definite decline.
- v1 includes an HTTP `RestClient` adapter and a configurable local stub. Tests replace the port with a deterministic fake.

## Persistence model

### `orders`

`id`, `external_id`, `customer_id`, `amount NUMERIC(19,2)`, `currency VARCHAR(3)`, `status`, `created_at`

- `id` is the service-owned UUID. `external_id` is the order identifier supplied by the shop and is returned through the API.
- `external_id` is not globally unique in v1 because the model has no shop/merchant identity. A future idempotency constraint must be scoped as `(merchant_id, external_id)` rather than incorrectly rejecting equal identifiers from different shops.
- `expiresAt` is calculated from `created_at` and the fixed 30-minute TTL.
- There is no `approved_at`: `APPROVED` already records the business fact required in v1.
- There is no `selected_plan_id`: the selected plan is derived from plans belonging to the Order.
- There are no activation-reservation columns. Concurrency will be designed against the actual Phase 5 flow instead of reserving speculative fields.
- There is no optimistic-lock `version` in Phase 3. Add a concurrency mechanism only together with the status-changing flow that needs it.

### `payment_plans`

Phase 4: `id`, `order_id`, `status`, `schedule_type`

- Foreign key to orders.
- Installment count and interval are derived from `schedule_type`; plan creation time is the parent Order time.
- During Phase 4 only `DRAFT` is implemented. Extend statuses and add the partial unique ACTIVE index together with activation in Phase 5.

### `installments`

Phase 4: `id`, `plan_id`, `sequence_number`, `amount NUMERIC(19,2)`, `currency VARCHAR(3)`, `due_date DATE`, `status`

- Unique `(plan_id, sequence)`.
- During Phase 4 only `SCHEDULED` is implemented. Add collection key/result fields and collection-scan indexes together with the real Phase 5 flow.
- Plans are aggregate roots; installments are not exposed through an independent repository API.

JPA records store amount and currency as ordinary columns and map them to/from domain `Money`. Do not annotate the domain `Money` value object as a JPA entity or expose JPA records through REST.

### `order_expiration_tasks` (Phase 5)

`order_id`, `execute_at`

- This is a PostgreSQL-backed work queue, not Order business state. `execute_at` is the persisted operational deadline even though the public `expiresAt` value remains derived from Order creation time.
- Insert the task in the same transaction as the Order. Delete it in the successful approval transaction.
- Index `execute_at`; workers claim only due rows in bounded batches with `FOR UPDATE SKIP LOCKED`.
- Expiry uses a conditional `NEW → EXPIRED` update and then removes the task. This keeps duplicate/retried workers harmless and resolves races with approval through database locking and state checks.
- Do not scan a large portion of `orders`, and do not add an Order expiry-scan index before this worker exists.
- An external delayed-message broker is unnecessary in v1: it would additionally require transaction-outbox delivery and idempotent handling, while reliable cancellation of an already published delayed message cannot be assumed.

## Transaction and concurrency boundaries

- Never keep a DB transaction open during a network call.
- Activation claim/finalization still requires a concurrency design that prevents charging two sibling plans. This decision is intentionally open until the payment flow is implemented.
- Successful activation finalization must write PAID + APPROVED + ACTIVE + REJECTED atomically.
- The partial unique ACTIVE index is the final database guard; constraint violations become a domain conflict.
- A definite failure restores the DRAFT first installment to SCHEDULED.
- An unknown result keeps the installment PENDING for recovery with the same key.
- Later collection uses a conditional installment claim so overlapping job instances cannot both own a row.

## Scheduled work

- Due collection: daily at `02:00`, zone `Europe/Moscow`, for ACTIVE-plan SCHEDULED/OVERDUE rows with `dueDate <= today`.
- Order expiry: every minute, claim due rows from `order_expiration_tasks` in bounded batches. Expire only a still-NEW Order; approval removes its task. The Phase 5 first-payment design must define how an in-flight PENDING result and the deadline race are resolved.
- PENDING recovery: every minute, for attempts older than a configurable two-minute lease timeout. Retry/reconcile with the same `collectionKey`.
- No internal HTTP endpoint for manually running jobs in v1; tests invoke application use-cases directly.

## Configuration defaults

```text
offerTtl = 30 minutes
businessZone = Europe/Moscow
collectionCron = 0 0 2 * * *
expiryCron = 0 * * * * *
pendingLeaseTimeout = 2 minutes
collectionBatchSize = 100
collectorMode = stub (local), http (non-local)
```

## Explicit v1 limits

- The collector uses the customer's default payment instrument known to the neighboring service; this service does not accept or store card/payment-method data.
- No cancellation, refunds, partial payments, early payoff, scoring, ledger, broker, or public merchant-grade API. Future DRAFT cancellation belongs to anti-fraud/business rejection; future ACTIVE cancellation belongs to refund/reversal.
- POST `/orders/create` request idempotency is deferred; accepting `externalId` does not yet make creation idempotent.
