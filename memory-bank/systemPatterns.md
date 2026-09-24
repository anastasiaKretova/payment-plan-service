# System Patterns

## Current state
Kotlin/Spring Boot service with Order and PaymentPlan domain models, PostgreSQL/Flyway persistence, generated contract-first REST, and the first-payment session activation flow.

## Decided
- Schedule row is **Installment** (obligation). Incoming money is a separate concept.
- **PaymentPlan aggregate:** root `PaymentPlan`; `Installment` lives in feature package `plan/`.
- **Order aggregate:** own feature package `order/`. Plan references the service-owned UUID `orderId`; Order also stores the shop-supplied `externalId` as a separate typed value. `externalId` is not globally unique until a shop/merchant identity exists. Order owns the 30-minute checkout lifetime and has statuses `NEW → APPROVED | EXPIRED`. Only `createdAt` is persisted; `expiresAt` is derived as `createdAt + 30 minutes`.
- **Cardinality:** one order → many plans. Drafts are offered for choice; **at most one SELECTED/ACTIVE** per order. Offers are kept (not deleted).
- **Selection and activation:** while the Order is `NEW` and not timed out, `POST /plans/{planId}/activate` first persists the chosen plan as `SELECTED`. Only then may the service create the first-payment session with the neighboring payment service. The endpoint returns the neighbor-owned transaction/session immediately; it does not wait for payment completion. An external callback/reconciliation process later changes a successful plan to `ACTIVE`, approves the Order, marks installment #1 `PAID`, and rejects sibling drafts. The merchant polls the plan resource for the result.
- **Order timeout:** `expiresAt` is a computed domain property (`createdAt + 30 minutes`), not a database column or constructor parameter. A payment session may start only while Order is NEW and `now < expiresAt`. If the selected plan's first payment is definitively declined after the deadline, only Order becomes EXPIRED; the plan remains SELECTED as history and is no longer actionable through its parent Order.
- **First collection:** selecting a draft commits DRAFT → SELECTED before the neighbor is called. Each user retry creates a separate PaymentSession with its own UUID/idempotency key and redirect. The installment represents the obligation and is not itself the external transaction. A later successful session atomically marks installment #1 PAID, Order APPROVED, the selected plan ACTIVE, and sibling drafts REJECTED.
- Drafts already contain a full installment schedule (the offer *is* the schedule).
- **Customer:** no `customer/` package in v1. `customerId` on **Order** is enough.
- **Payment sessions:** one Installment has many PaymentSessions (`DECLINED`, `DECLINED`, `SUCCEEDED` is valid). Session UUID is the per-request neighbor idempotency key; external transaction id belongs to the session. This is external-session history, not a local money ledger or full Payment aggregate.
- **Collection trigger:** automatic **daily scan at 02:00 Europe/Moscow**. It selects due `SCHEDULED`/`OVERDUE` installments on ACTIVE plans and creates a PaymentSession; installment itself never becomes PENDING. A partial unique index permits only one CREATED/PENDING session per installment. The network call is outside the DB transaction and stale sessions reuse their own idempotency keys.
- Package style: **package-by-feature** under `dev.kretova.paymentplan`, plus a small shared kernel (`common` / money / errors). Outbound **port** for the payment neighbor lives next to `plan/` (interface), adapter later — not a `payment/` domain package. Scheduler lives at the application edge (e.g. `application/` or `plan` infrastructure), not as a domain entity.
- **Money:** value object in `common/` — amount + ISO 4217 currency code. v1 accepts currencies whose default fraction digits equal 2, requires a positive amount with at most two decimal places, and normalizes it to scale 2 without silently rounding input. Money can represent any positive value from one minor unit, while an Order must be at least `1.00` of its selected currency. Order, installment, and the collect request to the neighbor all use this type.
- **Persistence:** real store from day one — **PostgreSQL**, **Flyway** migrations, **Spring Data JPA**. Repositories are adapters behind domain ports. Tests against Postgres (Testcontainers), not a fake in-memory store as the product path. A partial unique index enforces at most one SELECTED/ACTIVE plan per `order_id`.
- **Plan statuses (v1):** `DRAFT → SELECTED | REJECTED`; `SELECTED → ACTIVE`; `ACTIVE → COMPLETED`. `SELECTED` means the plan was chosen and its first-payment flow may start; `ACTIVE` is reached only after successful collection of installment #1. `REJECTED` means a sibling offer was not selected. Order expiry handling for a SELECTED plan and a failed first-payment outcome will be finalized with the Phase 5 callback/recovery design. `CANCELLED` is reserved for post-v1 flows.
- **Installment statuses (v1):** session state does not belong on Installment. The first installment remains SCHEDULED through CREATED/PENDING/DECLINED sessions and becomes PAID only on a successful session. Later, due unpaid obligations may become OVERDUE or REFUNDED in future phases. A definite decline before expiry permits another session only for the same SELECTED plan.
- **Schedule policies (v1):** three fixed policies, configured in code: 4 installments every 14 days (“2-month plan”), 4 installments every 28 days (“4-month plan”), and 6 installments every 28 days (“6-month plan”). These are fixed-day intervals, not calendar months. The first installment is due on the order creation date; subsequent due dates are `orderDate + sequence * intervalDays`, so the four biweekly due dates are day 0/14/28/42. Product term labels describe the number of payment periods and are not the elapsed time to the final payment. Draft schedules are immutable after creation.
- **Business time:** installment due dates are `LocalDate` values calculated in `Europe/Moscow`. Operational timestamps are stored as instants; the collector job runs daily at 02:00 Moscow time.

## Open
- Define callback authentication and terminal PaymentSession transitions before implementing the result handler.
- Decide the neighbor's callback authentication/signature and status-query contract before implementing background result handling.
- Refunds (`REFUNDED` / `PARTIALLY_REFUNDED`) — **post-v1**.

## Constraints we care about
- Amounts must not drift (cents, rounding on last installment) **for each** proposed plan.
- Unique rule: ≤1 SELECTED/ACTIVE PaymentPlan per order.
- Activation requires Order `NEW` and not timed out. Order `EXPIRED` is terminal; its DRAFT plans can be read but never activated.
- Regular scheduled collecting / overdue applies to ACTIVE plans only; first-payment PENDING belongs to a SELECTED plan.
- All plan cancellation is out of v1; do not model `CANCELLED` transitions yet. Later, a DRAFT may be cancelled by anti-fraud/business rules, while cancelling an ACTIVE plan requires refund/reversal.
- Installments belong to a plan and are not loaded/saved independently in v1.
- Status transitions should be explicit (enums + small state machine), not scattered booleans.
- This service owns the schedule and obligation status, not the money ledger.
- Idempotency: every retry for the same installment reuses the same stable `collectionKey`; store the neighbor's `externalPaymentId` on success.
- Do not delete offered plans: history of proposals is a product requirement.
