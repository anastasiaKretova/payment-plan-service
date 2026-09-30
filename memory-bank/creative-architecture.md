# Creative Architecture

## Scope and boundary

`payment-plan-service` owns a checkout Order snapshot, alternative payment schedules, installment obligations, and their statuses. A neighboring payment service owns the actual money movement and card details. This service sends collection commands and stores PaymentSession history with neighbor transaction ids; after first-payment success it stores an opaque neighbor-owned card reference for later charges, not a local Payment ledger.

## Lifecycle

### Order

`NEW → APPROVED | EXPIRED`

- Order is created as NEW. `expiresAt` is derived from persisted `createdAt + 30 minutes`; it is not stored separately.
- APPROVED means the first installment of the selected plan was collected successfully.
- EXPIRED means the checkout window ended with no successful or still-in-progress first-payment session.
- A collection attempt that started before expiry may finish after the deadline. At the deadline, the one-shot expiry task hands responsibility to an in-progress session. Its eventual success approves the Order; its eventual decline expires the Order.
- APPROVED and EXPIRED are terminal in v1. Completing the later plan does not rewrite Order history.

### PaymentPlan

`DRAFT → SELECTED | REJECTED`; `SELECTED → ACTIVE`; `ACTIVE → COMPLETED`

- All three proposed schedules start as DRAFT.
- The activate command first persists the chosen plan as SELECTED. Only a SELECTED plan may create its first-payment session.
- Successful asynchronous first-payment completion makes the selected plan ACTIVE and sibling plans REJECTED.
- Order expiry leaves plans in their existing historical states (usually DRAFT, or SELECTED after failed first-payment attempts), but application rules make them non-actionable.
- Post-v1, `DRAFT → CANCELLED` may represent anti-fraud/business rejection and `ACTIVE → CANCELLED` may represent a refund/reversal outcome. Neither transition is part of the v1 state machine.

### Installment and PaymentSession

- Installment is the obligation/schedule row; PaymentSession is one request/session in the neighboring payment service.
- One Installment has many sessions. A first-payment decline leaves its installment SCHEDULED while the plan is SELECTED. For later automatic payments on an ACTIVE plan, a definite decline will mark the installment OVERDUE; only a successful session changes SCHEDULED/OVERDUE to PAID.
- PaymentSession lifecycle: `CREATED → PENDING → SUCCEEDED | DECLINED`. Unknown external outcomes remain PENDING and reuse that session's UUID/idempotency key.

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
- `PaymentSessionGateway` is an outbound port in the plan application boundary. Local stub and HTTP implementations are integration adapters.

## Public REST API

| Method | Path | Result |
|---|---|---|
| POST | `/orders/create` | Create NEW Order from shop `externalId` and three DRAFT schedules; return `201` with expiry and plan summaries |
| GET | `/orders/{orderId}` | Order state, computed expiry, and money; selected plan is derived from plan data when needed |
| GET | `/orders/{orderId}/plans` | All offered plans, including DRAFT history below an expired Order |
| GET | `/plans/{planId}` | Full schedule and installment statuses |
| POST | `/plans/{planId}/activate` | Phase 5: persist plan selection, create the neighbor-owned first-payment session, and return it immediately without waiting for completion |

The activate request synchronously creates a session with the neighbor and returns its transaction/session projection (`transactionId`, current local status at recording time, and confirmation URL or equivalent client token). It does not wait for the payment outcome. Usually the local status is PENDING, but a callback may finish a repeated activation before its response is recorded; then the API returns SUCCEEDED or DECLINED. The frontend opens the neighbor's payment-method selection flow only while the returned status is PENDING; this service does not own or reproduce the list of payment methods. A callback/event consumer, with reconciliation fallback, applies the result. The merchant polls `GET /plans/{planId}` for the final plan/installment state.

API errors use a stable body: `code`, `message`, `timestamp`, optional `details`.

The REST layer is contract-first. `src/main/openapi/payment-plan-service.yaml` is the source of truth; OpenAPI Generator creates request/response models and server interfaces under ignored `build/generated/openapi`, and handwritten controllers implement those interfaces and map generated API types to the domain. Generated sources are build output and are never edited manually. Generation guarantees structural agreement with the contract; business semantics remain protected by domain rules and tests.

## First-payment neighbor contract

```text
PaymentSessionGateway.start(
  attemptId,
  customerId,
  orderId,
  planId,
  installmentId,
  money
) -> transactionId, PENDING, redirectUrl
```

- We define the neighbor contract ourselves in v1; it is not an already published external API. The HTTP adapter synchronously calls `POST /payment-sessions`; `Idempotency-Key` is the stable UUID of one local PaymentSession. The response contains `transactionId`, `status: PENDING`, and `redirectUrl`.
- Repeating `POST` with the same key and request body returns the original creation response with the same transaction id and redirect URL, without creating another session. The creation response remains `PENDING` even if the payment has since completed; the current result comes from the status endpoint. This covers a lost response to the synchronous call or a failure between the external call and local persistence. A new user payment attempt after a definite decline uses a new local session and key.
- `GET /payment-sessions/{transactionId}` returns the current `status: PENDING | SUCCEEDED | DECLINED`; `PENDING` means there is no terminal result to apply yet. On first-payment success, both callback and status response include the opaque neighbor-owned `paymentMethodId` of the card the user selected after redirect. The shared finalizer requires it, so a lost callback can be recovered by status lookup.
- For later automatic charges, `POST /payment-sessions` carries the saved `paymentMethodId` and the same per-session idempotency key but has no redirect URL in its `PENDING` response. Every success result includes the same `paymentMethodId`, allowing mismatch detection; a decline has none.
- At session creation, only `externalTransactionId` is persisted locally; `redirectUrl` is returned to the frontend but is not business state and is not stored. After first-payment success, the selected plan retains the opaque `paymentMethodId` for later automatic charges. Raw card details remain exclusively with the neighbor.
- v1 includes an HTTP `RestClient` adapter selected with `PAYMENT_SERVICE_MODE=http` and a deterministic local stub used by default.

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

`id`, `order_id`, `status`, `schedule_type`, `payment_method_id`

- Foreign key to orders.
- Installment count and interval are derived from `schedule_type`; plan creation time is the parent Order time.
- Implemented states are DRAFT, SELECTED, ACTIVE, COMPLETED, and REJECTED. A partial unique index on `order_id` for SELECTED/ACTIVE/COMPLETED rows is the database backstop.

### `installments`

`id`, `plan_id`, `sequence_number`, `amount NUMERIC(19,2)`, `currency VARCHAR(3)`, `due_date DATE`, `status`

- Unique `(plan_id, sequence)`.
- Attempt/session state is not stored here. SCHEDULED describes an unpaid obligation before a definite later-payment refusal; OVERDUE makes an unpaid declined later installment visible while daily attempts continue. PAID is applied only after a successful attempt.
- Plans are aggregate roots; installments are not exposed through an independent repository API.

### `payment_sessions`

Fields: `id`, `installment_id`, `external_transaction_id`, `status`, `created_at`, `completed_at`, nullable `automatic_attempt_date`.

- `id` is generated and persisted before the network call and is also the neighbor idempotency key.
- `external_transaction_id` is nullable until the create-session response is recorded and later identifies callbacks.
- Keep at most one non-terminal CREATED/PENDING attempt per installment with a partial unique index.
- A separate partial unique index on `(installment_id, automatic_attempt_date)` where the date is non-null protects one automatic attempt per Moscow date even after the earlier session becomes DECLINED. First-payment sessions have a null automatic date and retain same-day user retries.
- A first-payment retry after DECLINED creates a new row and new redirect; an automatic later retry creates a new row without redirect. Previous sessions remain as history. `completed_at` is required for terminal rows and prevents a late decline from triggering another charge on that same Moscow date.

JPA records store amount and currency as ordinary columns and map them to/from domain `Money`. Do not annotate the domain `Money` value object as a JPA entity or expose JPA records through REST.

### `order_expiration_tasks` (Phase 5)

`order_id`, `execute_at`

- This is a PostgreSQL-backed work queue, not Order business state. `execute_at` is the persisted operational deadline even though the public `expiresAt` value remains derived from Order creation time.
- Insert the task in the same transaction as the Order. Only the expiry worker locks and deletes expiry tasks; callbacks lock Order but never the task, avoiding opposite lock order and deadlocks.
- Index `execute_at`; workers claim only due rows in bounded batches with `FOR UPDATE SKIP LOCKED`.
- If no first-payment session is CREATED/PENDING, expiry uses a conditional `NEW → EXPIRED` update and removes the task.
- If a first-payment session is in progress, remove the expiry task without expiring Order. Responsibility moves to callback/reconciliation: late success approves Order and late decline expires it.
- Do not scan a large portion of `orders`, and do not add an Order expiry-scan index before this worker exists.
- An external delayed-message broker is unnecessary in v1: it would additionally require transaction-outbox delivery and idempotent handling, while reliable cancellation of an already published delayed message cannot be assumed.

## Transaction and concurrency boundaries

- Never keep a DB transaction open during a network call.
- Activation selection locks the parent Order. Creating any new PaymentSession requires it to be NEW/unexpired; replaying an already-created session remains valid after the deadline. Selecting a draft changes it to SELECTED before any payment session is created. A second plan cannot be selected while one is SELECTED/ACTIVE.
- A partial unique index on `payment_plans(order_id)` for SELECTED/ACTIVE/COMPLETED rows is the implemented database backstop. DRAFT inserts do not enter this index, so its write/storage cost is bounded to at most one small entry per selected order.
- Asynchronous successful-payment finalization must write PAID + APPROVED + ACTIVE + REJECTED atomically.
- The partial unique SELECTED/ACTIVE index is the final database guard; constraint violations become a domain conflict.
- A definite failure changes only its PaymentSession to DECLINED; the first installment already remains SCHEDULED and the plan remains SELECTED.
- An unknown result keeps the PaymentSession PENDING for recovery with the same key; Installment keeps its existing SCHEDULED or OVERDUE status.
- Later collection claims one non-terminal PaymentSession per installment under a row lock. The unique automatic-day index is the final database guard if overlapping job instances race across query snapshots.

## Scheduled work

### First-payment result processing

- Primary path is implemented as generated `POST /internal/payment-sessions/result`, authenticated by `X-Payment-Callback-Token`. Locate the PENDING PaymentSession by `external_transaction_id`, lock/reload its Order and plan, and apply a result only if the stored state still expects it.
- Success finalization is one short transaction: session PENDING → SUCCEEDED, installment SCHEDULED → PAID, Order NEW → APPROVED, and selected plan SELECTED → ACTIVE while sibling drafts become REJECTED. The expiry worker later consumes any task that has not already handed responsibility to this session.
- A definite failure always changes the session PENDING → DECLINED. Before the deadline, only the same SELECTED plan may create another session. At or after the deadline, the same transaction also changes a still-NEW Order to EXPIRED.
- Repeated identical terminal callbacks are idempotent; a different terminal result for an already completed session is a conflict.
- Recovery path: a partial index on `payment_sessions(created_at, id)` contains only CREATED/PENDING rows. A periodic worker reads a bounded batch older than the configured minimum age, using a `(created_at, id)` keyset cursor that advances after every inspected row and wraps at the end. A long-lived PENDING row or a failed neighbor call cannot monopolize the first batch. The cursor is process-local and resets on restart; session state remains durable in PostgreSQL. Network calls run without an open database transaction. CREATED repeats start with the same session idempotency key; PENDING queries status. Terminal rows automatically leave the partial index.
- A two-second HTTP timeout plus one immediate same-key retry handles short transport failures. The scheduled CREATED replay is still necessary for process crashes before the first call or after the neighbor accepted it but before the response was recorded. Duplicate background delivery is safe because start is idempotent, status GET is read-only, and result finalization is idempotent.

- Due collection: a minute worker acts at/after `02:00` in `Europe/Moscow` for ACTIVE-plan SCHEDULED/OVERDUE rows with `dueDate <= today`; it uses the card reference saved after the consented first payment. A definite automatic decline marks the installment OVERDUE, and the next new attempt waits until the next Moscow date; session history enforces at most one new automatic attempt per installment per date. A success marks SCHEDULED/OVERDUE as PAID; the final success also marks the plan COMPLETED. Keep trying daily without a cap until PAID; additional debtor handling is deferred.
- Order expiry: every minute, claim due rows from `order_expiration_tasks` in bounded batches. Each task is consumed once: expire a still-NEW Order if no first-payment session is CREATED/PENDING; otherwise delete the task and let callback/reconciliation finish the Order. Already terminal Orders simply have their due task removed.
- PaymentSession recovery: every minute read a bounded indexed batch of CREATED/PENDING sessions older than 30 seconds. Retry CREATED with the same PaymentSession UUID; query PENDING by external transaction id.
- No internal HTTP endpoint for manually running jobs in v1; tests invoke application use-cases directly.

## Configuration defaults

```text
offerTtl = 30 minutes
businessZone = Europe/Moscow
collectionCron = 0 0 2 * * *
expiryPollInterval = PT1M
reconciliationMinimumAge = 30 seconds
reconciliationPollInterval = 1 minute
paymentRequestTimeout = 2 seconds
paymentStartRetries = 1
collectionBatchSize = 100
collectorMode = stub (local), http (non-local)
```

## Explicit v1 limits

- The collector uses the customer's default payment instrument known to the neighboring service; this service does not accept or store card/payment-method data.
- No cancellation, refunds, partial payments, early payoff, scoring, ledger, broker, or public merchant-grade API. Future DRAFT cancellation belongs to anti-fraud/business rejection; future ACTIVE cancellation belongs to refund/reversal.
- POST `/orders/create` request idempotency is deferred; accepting `externalId` does not yet make creation idempotent.
