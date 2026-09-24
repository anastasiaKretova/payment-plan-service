# Creative Algorithms

## 1. Money validation

1. Parse the three-letter code with `java.util.Currency`.
2. Accept it only when `defaultFractionDigits == 2`.
3. Require amount `> 0` and `scale <= 2`; reject excessive precision instead of rounding it.
4. Normalize accepted amounts to scale 2.
5. Convert to exact integer minor units for schedule splitting.
6. `Money` itself accepts any positive amount from one minor unit. Order creation separately requires at least `1.00` of the chosen currency (100 minor units), which is comfortably enough for all v1 schedules.

`Money` exposes exact minor units for schedule calculations but no generic arithmetic operators yet. Any future arithmetic API must require identical currencies.

## 2. Schedule generation

Fixed policies:

| Code | Count | Interval |
|---|---:|---:|
| `PAY_IN_4_BIWEEKLY` | 4 | 14 days |
| `PAY_IN_4_FOUR_WEEKLY` | 4 | 28 days |
| `PAY_IN_6_FOUR_WEEKLY` | 6 | 28 days |

For each policy:

1. Order creation has already required at least 100 minor units; therefore all six-installment parts can be positive.
2. Convert order creation instant to `LocalDate` in `Europe/Moscow`; this is installment #1 due date.
3. For zero-based index `i`, calculate `dueDate = purchaseDate + i * intervalDays`.
4. Calculate `regular = ceil(totalMinor / count)` in integer minor units.
5. Give `regular` to every installment except the last.
6. Give `totalMinor - regular * (count - 1)` to the last installment, so it is equal to or slightly smaller than the earlier payments.
7. Assert every installment is positive and their sum equals Order Money exactly.

Example: `100.00 / 6` becomes `16.67 × 5 + 16.65`.

## 3. Create Order and offers

One transaction:

1. Validate the shop-supplied external order id, customer id, and Money.
2. Read `now` from injected `Clock`.
3. Create Order NEW with `createdAt = now`; expose `expiresAt` as the derived value `createdAt + 30 minutes`.
4. Generate all three immutable DRAFT plans and their installment rows.
5. Save Order and plans.
6. Return Order plus plan summaries.

## 4. Select plan and start first-payment session

### Selection transaction (implemented)

1. Resolve the parent Order id, lock the Order, and require Order NEW with `now < expiresAt`.
2. Reload all plans after the lock.
3. If this plan is already SELECTED, permit only another attempt on this same plan. Otherwise require it to be DRAFT and require no sibling SELECTED/ACTIVE plan.
4. Persist DRAFT → SELECTED when needed, create a new local PaymentSession in CREATED with a new UUID, and commit. A partial unique index prevents more than one non-terminal session for the installment.

### External call (implemented)

Call `PaymentSessionGateway.start` outside the transaction. The HTTP adapter sends `POST /payment-sessions` with local PaymentSession UUID as `Idempotency-Key`. Repeating delivery returns the same neighbor session; retrying after DECLINED creates another local session UUID and another redirect.

### Session-recording transaction (implemented)

1. Lock the parent Order and reload the selected plan and CREATED attempt.
2. Require the plan still SELECTED and attempt still CREATED.
3. Persist the returned transaction id and change the session CREATED → PENDING. Installment #1 remains SCHEDULED.
4. Return `202 Accepted` with plan SELECTED and the neighbor's `transactionId`, PENDING status, and `redirectUrl`.

The redirect URL is not persisted. Retrying the endpoint requests the same idempotent session from the neighbor and returns its current redirect URL.

### Result finalization (implemented)

- A signed callback/event is the primary result path. A durable PostgreSQL reconciliation task is the fallback when callbacks are missing.
- Both paths call the same conditional finalizer so duplicate and out-of-order results are harmless.
- Success atomically marks installment #1 PAID, Order APPROVED, selected plan ACTIVE, and siblings REJECTED. Expiry-task deletion remains owned by the expiry worker to keep lock ordering consistent.
- Definite decline changes the session to DECLINED and leaves installment #1 SCHEDULED and the plan SELECTED. Before expiry, a retry creates a new session. At or after expiry, the same transaction also changes a still-NEW Order to EXPIRED.

## 5. Order expiry

Expiry will have two guards:

- Every activation command checks derived `createdAt + offerTtl` transactionally, so cleanup delay cannot allow a late attempt.
- A minute scheduler consumes each due durable expiry task once. Without a CREATED/PENDING first-payment session it changes an eligible NEW Order to EXPIRED. With an in-progress session it deletes the task and transfers responsibility to callback/reconciliation.

Commands derive actionability from the parent Order: only NEW and unexpired Orders can start a new payment session. Once a session has started, crossing the deadline does not invalidate its eventual success or decline.

## 6. Later scheduled collection

At 02:00 Europe/Moscow:

1. Find a bounded batch of installments belonging to ACTIVE plans where status is SCHEDULED/OVERDUE and `dueDate <= today`.
2. Claim rows conditionally as PENDING and commit; overlapping workers skip already claimed rows.
3. For each claimed row, call the neighbor outside a transaction using its stable collection key.
4. Success: PENDING → PAID, store external result.
5. Definite failure: PENDING → OVERDUE.
6. Unknown: keep PENDING for the recovery scheduler.
7. After every success, if all plan installments are PAID, change ACTIVE → COMPLETED.

## 7. PENDING recovery

For the first payment, recording the session will create a durable reconciliation task with `executeAt`. A periodic worker claims only a bounded due batch, asks the neighbor for each stored transaction status outside a database transaction, and then uses the same result finalizer as the callback.

- Success follows normal success finalization.
- Definite decline follows the agreed SELECTED-first-payment or ACTIVE-later-payment failure rule.
- Repeated PENDING moves the task's `executeAt` forward with bounded backoff.
- A terminal result deletes the reconciliation task.

The task table supplies timing and restart safety without adding a redundant activation timestamp to Order or scanning the full installment table.

## 8. Complete

- After collection success, if every installment is PAID, change plan ACTIVE → COMPLETED.
- v1 has no cancellation transition. Post-v1, DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through a refund/reversal flow.

## 9. Required algorithm tests

- All three policies start on the Moscow purchase date and use exact 14/28-day gaps.
- Every schedule sum equals Order Money, including uneven division.
- Invalid currency precision and Order amounts below `1.00` of the selected currency are rejected.
- First-payment failure never returns the plan to DRAFT: before expiry it permits another attempt on the same SELECTED plan. At the deadline, the worker either expires Order immediately or hands responsibility to an in-progress session; a later decline then expires Order. The plan remains historical SELECTED.
- First success atomically produces Order APPROVED, one ACTIVE plan, siblings REJECTED, and installment #1 PAID.
- Expiry leaves plans DRAFT but prevents activation.
- Two plans cannot collect first installments concurrently for one Order.
- Lost responses reuse the same collection key.
- Overlapping due jobs do not double-claim an installment.
- ACTIVE plans cannot be cancelled in v1.
