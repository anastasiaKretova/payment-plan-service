# Creative Architecture

## Scope and boundary

`payment-plan-service` owns a checkout Order snapshot, alternative payment schedules, installment obligations, and their statuses. A neighboring payment service owns the actual money movement. This service sends collection commands and stores only the result (`externalPaymentId`, `paidAt`), not a local Payment ledger.

## Lifecycle

### Order

`NEW → APPROVED | EXPIRED`

- Order is created as NEW with `expiresAt = createdAt + 30 minutes`.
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
| POST | `/orders` | Create NEW Order and three DRAFT schedules; return `201` with expiry and plan summaries |
| GET | `/orders/{orderId}` | Order state, timestamps, money, and selected plan id when approved |
| GET | `/orders/{orderId}/plans` | All offered plans, including DRAFT history below an expired Order |
| GET | `/payment-plans/{planId}` | Full schedule and installment statuses |
| POST | `/payment-plans/{planId}/activate` | Immediately attempt installment #1; no request body in v1 |

The activation response is synchronous when the neighbor gives a definite result:

- `200 OK`: first installment PAID, Order APPROVED, chosen plan ACTIVE.
- `422 Unprocessable Content` with `FIRST_PAYMENT_DECLINED`: Order remains NEW and plan DRAFT; retry is allowed before expiry.
- `410 Gone` with `ORDER_EXPIRED`: the Order can no longer approve a plan.
- `409 Conflict` with `ACTIVATION_IN_PROGRESS`: another plan/attempt currently owns the Order activation lease.
- `409 Conflict` with `ORDER_ALREADY_APPROVED`: another plan is already active.
- `202 Accepted` with `PAYMENT_RESULT_PENDING`: external result is unknown; recovery continues using the same idempotency key.

API errors use a stable body: `code`, `message`, `timestamp`, optional `details`.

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

`id`, `customer_id`, `amount NUMERIC(19,2)`, `currency CHAR(3)`, `status`, `created_at`, `expires_at`, `approved_at`, `selected_plan_id`, `activation_plan_id`, `activation_started_at`, `version`

`activation_plan_id` and `activation_started_at` form a technical lease. They prevent simultaneous charges for two different DRAFT plans without introducing a business status such as APPROVING.

### `payment_plans`

`id`, `order_id`, `status`, `policy_code`, `installment_count`, `interval_days`, `created_at`, `version`

- Foreign key to orders.
- Partial unique index: one row with `status = 'ACTIVE'` per `order_id`.

### `installments`

`id`, `plan_id`, `sequence`, `amount NUMERIC(19,2)`, `currency CHAR(3)`, `due_date DATE`, `status`, `collection_key`, `collection_started_at`, `paid_at`, `external_payment_id`, `version`

- Unique `(plan_id, sequence)`.
- Unique `collection_key`.
- Index `(status, due_date)` for collection scans.
- Plans are aggregate roots; installments are not exposed through an independent repository API.

JPA records store amount and currency as ordinary columns and map them to/from domain `Money`. Do not annotate the domain `Money` value object as a JPA entity or expose JPA records through REST.

## Transaction and concurrency boundaries

- Never keep a DB transaction open during a network call.
- Activation claim transaction locks/conditionally updates the NEW Order lease and the selected first installment.
- Successful activation finalization locks Order and sibling plans, then writes PAID + APPROVED + ACTIVE + REJECTED atomically.
- The partial unique ACTIVE index is the final database guard; constraint violations become a domain conflict.
- A definite failure clears the Order lease and restores the DRAFT first installment to SCHEDULED.
- An unknown result keeps the lease/PENDING state for recovery with the same key.
- Later collection uses a conditional installment claim so overlapping job instances cannot both own a row.

## Scheduled work

- Due collection: daily at `02:00`, zone `Europe/Moscow`, for ACTIVE-plan SCHEDULED/OVERDUE rows with `dueDate <= today`.
- Order expiry cleanup: every minute, for NEW Orders whose `expiresAt <= now` and which have no activation lease.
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
- POST `/orders` request idempotency is deferred; it is a documented follow-up, not silently assumed.
