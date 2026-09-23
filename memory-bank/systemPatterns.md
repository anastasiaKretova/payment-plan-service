# System Patterns

## Current state
Greenfield Spring Boot app. No domain packages, no persistence, no API beyond the framework default.

## Decided
- Schedule row is **Installment** (obligation). Incoming money is a separate concept.
- **PaymentPlan aggregate:** root `PaymentPlan`; `Installment` lives in feature package `plan/`.
- **Order aggregate:** own feature package `order/`. Plan references the service-owned UUID `orderId`; Order also stores the shop-supplied `externalId` as a separate typed value. `externalId` is not globally unique until a shop/merchant identity exists. Order owns the 30-minute checkout lifetime and has statuses `NEW → APPROVED | EXPIRED`. Only `createdAt` is persisted; `expiresAt` is derived as `createdAt + 30 minutes`.
- **Cardinality:** one order → many plans. Drafts offered for choice; **at most one ACTIVE** per order. Offers are kept (not deleted).
- **Selection and activation:** while the Order is `NEW` and not timed out, choosing a plan starts collection of its first installment while the plan remains `DRAFT`. The first installment's `PENDING` state prevents duplicate concurrent attempts; no plan-level waiting status is needed. Only a successful first collection changes the Order to `APPROVED`, the chosen plan to `ACTIVE`, and the other drafts to `REJECTED`. A definite failure returns the installment to `SCHEDULED`; Order stays NEW and all offers stay DRAFT, so the user may retry before expiry.
- **Order timeout:** `expiresAt` is a computed domain property (`createdAt + 30 minutes`), not a database column or constructor parameter. A first collection may start only while Order is NEW and `now < expiresAt`. When the window elapses without an in-flight attempt, Order becomes `EXPIRED`; its historical plans remain `DRAFT` but can no longer be selected. A `PENDING` attempt that began before the deadline may resolve after it: success approves the Order; failure expires it.
- **First collection:** selecting a draft immediately invokes the regular collection flow for installment #1, due on the purchase date. The installment claim commits before the neighbor is called. On success, one finalization transaction marks installment #1 `PAID`, Order `APPROVED`, the chosen plan `ACTIVE`, and its sibling drafts `REJECTED`. Later installments and retries are handled by the 02:00 daily job.
- Drafts already contain a full installment schedule (the offer *is* the schedule).
- **Customer:** no `customer/` package in v1. `customerId` on **Order** is enough.
- **Collection:** this service is the **initiator**. A neighboring payment service collects the installment and reports success/failure. There is no local `Payment` aggregate. Each installment has a stable `collectionKey` (derived from its id) that is reused on every retry; the neighbor must treat it as an idempotency key. Success stores `paidAt` and `externalPaymentId` and moves the installment to `PAID`.
- **Collection trigger:** automatic **daily scan at 02:00 Europe/Moscow**. It selects due `SCHEDULED` and `OVERDUE` installments on **ACTIVE** plans. A row is claimed with a conditional DB update to `PENDING`; the network call is made outside the DB transaction; the result is finalized in a second transaction. Stale `PENDING` rows are retried with the same `collectionKey`, so a crash or lost response cannot cause a second charge. No broker/table of upcoming payments; the installment list is the work list. The use-case is internal, not a public “pay now” API.
- Package style: **package-by-feature** under `dev.kretova.paymentplan`, plus a small shared kernel (`common` / money / errors). Outbound **port** for the payment neighbor lives next to `plan/` (interface), adapter later — not a `payment/` domain package. Scheduler lives at the application edge (e.g. `application/` or `plan` infrastructure), not as a domain entity.
- **Money:** value object in `common/` — amount + ISO 4217 currency code. v1 accepts currencies whose default fraction digits equal 2, requires a positive amount with at most two decimal places, and normalizes it to scale 2 without silently rounding input. Money can represent any positive value from one minor unit, while an Order must be at least `1.00` of its selected currency. Order, installment, and the collect request to the neighbor all use this type.
- **Persistence:** real store from day one — **PostgreSQL**, **Flyway** migrations, **Spring Data JPA**. Repositories are adapters behind domain ports. Tests against Postgres (Testcontainers), not a fake in-memory store as the product path. Unique constraint: at most one ACTIVE plan per `order_id`.
- **Plan statuses (v1):** `DRAFT → ACTIVE | REJECTED`; `ACTIVE → COMPLETED`. `ACTIVE` is reached only after successful collection of installment #1. `REJECTED` means a sibling offer was not selected. Order expiry does not mutate its plan statuses: DRAFT plans under an EXPIRED Order are historical offers and are not actionable. `CANCELLED` is reserved for post-v1 flows: `DRAFT → CANCELLED` may follow anti-fraud/business rejection, while `ACTIVE → CANCELLED` requires refund/reversal.
- **Installment statuses (v1):** for the first installment of a DRAFT plan, `SCHEDULED → PENDING → PAID | SCHEDULED` (a definite failure is retryable); for an ACTIVE plan, `SCHEDULED | OVERDUE → PENDING → PAID | OVERDUE`. An unknown external outcome stays/re-enters `PENDING` recovery and reuses the same idempotency key. There is no separate `DUE` status: due-ness is derived from the stored `dueDate`. `CANCELLED`/`REFUNDED` installment states belong to the future refund flow.
- **Schedule policies (v1):** three fixed policies, configured in code: 4 installments every 14 days (“2-month plan”), 4 installments every 28 days (“4-month plan”), and 6 installments every 28 days (“6-month plan”). These are fixed-day intervals, not calendar months. The first installment is due on the order creation date; subsequent due dates are `orderDate + sequence * intervalDays`, so the four biweekly due dates are day 0/14/28/42. Product term labels describe the number of payment periods and are not the elapsed time to the final payment. Draft schedules are immutable after creation.
- **Business time:** installment due dates are `LocalDate` values calculated in `Europe/Moscow`. Operational timestamps are stored as instants; the collector job runs daily at 02:00 Moscow time.

## Open
- Cross-plan activation concurrency must be redesigned before the external first-payment flow is implemented. The Order table must not gain speculative `selectedPlanId`, activation-id, or activation-timestamp columns; choose the smallest mechanism only when implementing the actual use-case.
- Refunds (`REFUNDED` / `PARTIALLY_REFUNDED`) — **post-v1**.

## Constraints we care about
- Amounts must not drift (cents, rounding on last installment) **for each** proposed plan.
- Unique rule: ≤1 ACTIVE PaymentPlan per order.
- Activation requires Order `NEW` and not timed out. Order `EXPIRED` is terminal; its DRAFT plans can be read but never activated.
- Regular scheduled collecting / overdue applies to ACTIVE plans only; the first-installment activation attempt is the explicit exception for a DRAFT plan.
- All plan cancellation is out of v1; do not model `CANCELLED` transitions yet. Later, a DRAFT may be cancelled by anti-fraud/business rules, while cancelling an ACTIVE plan requires refund/reversal.
- Installments belong to a plan and are not loaded/saved independently in v1.
- Status transitions should be explicit (enums + small state machine), not scattered booleans.
- This service owns the schedule and obligation status, not the money ledger.
- Idempotency: every retry for the same installment reuses the same stable `collectionKey`; store the neighbor's `externalPaymentId` on success.
- Do not delete offered plans: history of proposals is a product requirement.
