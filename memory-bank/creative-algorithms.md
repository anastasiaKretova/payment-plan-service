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

1. Lock the order. Replaying a PENDING payment remains valid after the deadline. Otherwise require NEW and an unexpired offer.
2. Reload all plans after the lock.
3. If this plan is already SELECTED, permit only another attempt on this same plan. Otherwise require it to be DRAFT and require no sibling SELECTED/ACTIVE plan.
4. Reuse an existing CREATED session and key. Otherwise persist SELECTED and create a new CREATED session with a fresh UUID. Commit before the provider call.

### External call (implemented)

Call `PaymentSessionGateway.start` outside the transaction. The HTTP adapter sends `POST /payment-sessions` with local PaymentSession UUID as `Idempotency-Key`. Repeating delivery returns the same neighbor session; retrying after DECLINED creates another local session UUID and another redirect.

### Session-recording transaction (implemented)

1. Lock the parent Order and reload the selected plan and CREATED attempt.
2. Before moving a first session from CREATED to PENDING, require SELECTED and recheck the order deadline. If it has passed, withhold the redirect.
3. Persist the returned transaction id and change the session CREATED → PENDING. Installment #1 remains SCHEDULED.
4. Return `202 Accepted` with the current plan status, the neighbor's `transactionId` and `redirectUrl`, and the local PaymentSession status observed in the recording transaction. Usually these are SELECTED/PENDING, but a callback can win a repeated-activation race and produce ACTIVE/SUCCEEDED or SELECTED/DECLINED.

The redirect URL is not persisted. Retrying the endpoint requests the same idempotent session from the neighbor and returns its current redirect URL.

### Result finalization (implemented)

- An authenticated callback is the primary result path. Reconciliation checks PENDING and restarts only automatic CREATED sessions.
- Both paths call the same conditional finalizer so duplicate and out-of-order results are harmless.
- If an activation retry receives the neighbor's original creation response after the callback has already finalized that same PaymentSession, recording the matching `transactionId` is a no-op and returns the current plan. The Order lock serializes recording with finalization; an already terminal session must never be changed back to PENDING.
- Success atomically marks installment #1 PAID, Order APPROVED, selected plan ACTIVE, and siblings REJECTED. Expiry-task deletion remains owned by the expiry worker to keep lock ordering consistent.
- Definite decline changes the session to DECLINED and leaves installment #1 SCHEDULED and the plan SELECTED. Before expiry, a retry creates a new session. At or after expiry, the same transaction also changes a still-NEW Order to EXPIRED.

## 5. Order expiry

Expiry will have two guards:

- Every activation command checks derived `createdAt + offerTtl` transactionally, so cleanup delay cannot allow a late attempt.
- A minute scheduler consumes each due task once. Only PENDING defers order expiry to the payment result. A first CREATED remains historical when the order expires.

Commands derive actionability from the parent Order: only NEW and unexpired Orders can start a new payment session. Once a session has started, crossing the deadline does not invalidate its eventual success or decline.

## 6. Later scheduled collection

The chosen flow is implemented:

1. Checkout obtains the user's consent to charge the card chosen for the first payment automatically later. The neighbor binds that card and returns an opaque `paymentMethodId` only after first-payment success; callback and status lookup must both expose it so reconciliation can recover a lost callback.
2. Save that reference on the selected plan when first-payment success makes it ACTIVE. Do not save card number/CVV or a separate mandate id.
3. At or after 02:00 Europe/Moscow, a minute worker finds a bounded batch of due SCHEDULED or OVERDUE installments on ACTIVE plans. A row lock with `SKIP LOCKED` and a partial due index prevent overlapping claims. Create one durable CREATED PaymentSession per attempt, commit, and send the stored card reference to the neighbor outside the database transaction.
4. PaymentSession, not Installment, owns CREATED/PENDING/DECLINED/SUCCEEDED attempt state. A definite automatic decline changes SCHEDULED → OVERDUE or leaves an already OVERDUE installment there. A later success changes SCHEDULED/OVERDUE → PAID. An unknown outcome leaves the installment unchanged until reconciliation resolves the session.
5. After a decline, permit another new session only on the next Moscow date. The due query checks the stored `automaticAttemptDate` and terminal `completedAt` to skip already-attempted days and late declines. A partial unique index on `(installment_id, automatic_attempt_date)` guarantees no second new automatic session on the same Moscow date even when workers race; interactive first-payment sessions have a null automatic date and can be retried separately. An unfinished CREATED/PENDING session is recovered with its existing key instead of creating another. Repeat daily without a cap until PAID; additional debtor handling is deferred.
6. After every later success, if all plan installments are PAID, change ACTIVE → COMPLETED in the same transaction as the final PAID result.

## 7. PENDING recovery

A periodic worker selects PENDING sessions and automatic CREATED attempts via a partial (created_at, id) index. A fixed createdBefore cutoff and a keyset cursor bound each scan. At the end, reset the cursor and refresh the cutoff so older unfinished sessions get revisited despite continuous arrivals.

- Automatic CREATED retries use the original idempotency key. A first CREATED can only be retried by the user before the order deadline.
- PENDING asks the neighbor for its current status using the external transaction id.
- Success and definite decline follow the same finalization service as the authenticated callback.
- Repeated PENDING or a transient error leaves the session unfinished, so it remains in the partial index for a later check.
- A terminal result changes session status, automatically removing it from the partial index.

The order-expiration task table is separate from payment reconciliation; unfinished PaymentSessions themselves provide durable recovery state.

## 8. Complete

- After collection success, if every installment is PAID, change plan ACTIVE → COMPLETED.
- v1 has no cancellation transition. Post-v1, DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through a refund/reversal flow.

## 9. Required algorithm tests

- All three policies start on the Moscow purchase date and use exact 14/28-day gaps.
- Every schedule sum equals Order Money, including uneven division.
- Invalid currency precision and Order amounts below `1.00` of the selected currency are rejected.
- A first-payment failure leaves the plan SELECTED. A timeout allows a manual retry with the same key before expiry. A confirmed decline allows a fresh attempt within the checkout window. Only PENDING defers expiration at the deadline.
- First success atomically produces Order APPROVED, one ACTIVE plan, siblings REJECTED, and installment #1 PAID.
- Expiry leaves plans DRAFT but prevents activation.
- Two plans cannot collect first installments concurrently for one Order.
- Lost responses reuse the same collection key.
- Overlapping due jobs do not double-claim an installment.
- ACTIVE plans cannot be cancelled in v1.
