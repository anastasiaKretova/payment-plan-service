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
4. Calculate `base = totalMinor / count` and `remainder = totalMinor % count`.
5. Give `base` to every installment except the last.
6. Give `base + remainder` to the last installment.
7. Assert every installment is positive and their sum equals Order Money exactly.

Example: `100.00 / 6` becomes `16.66 × 5 + 16.70`.

## 3. Create Order and offers

One transaction:

1. Validate the shop-supplied external order id, customer id, and Money.
2. Read `now` from injected `Clock`.
3. Create Order NEW with `createdAt = now`; expose `expiresAt` as the derived value `createdAt + 30 minutes`.
4. Generate all three immutable DRAFT plans and their installment rows.
5. Save Order and plans.
6. Return Order plus plan summaries.

## 4. Start activation and first collection

### Claim transaction

1. Lock Order or use an equivalent conditional update.
2. Require Order NEW.
3. If `now >= createdAt + offerTtl` and there is no in-flight first-installment attempt, mark Order EXPIRED and return `ORDER_EXPIRED`.
4. Require selected plan belongs to the Order and is DRAFT.
5. Claim selected installment #1 as `PENDING`; set its stable `collectionKey` and `collectionStartedAt`.
6. Commit.

Before this flow is implemented, choose a minimal database mechanism that prevents two sibling plans from being claimed concurrently. No reservation fields are pre-created on Order in Phase 3.

### External call

Call `PaymentCollector` outside the transaction.

### Collected finalization transaction

1. Lock Order, selected plan, sibling DRAFT plans, and installment #1.
2. Verify the collection key still matches this attempt.
3. Mark installment #1 PAID and store `externalPaymentId`, `paidAt`.
4. Change selected plan DRAFT → ACTIVE.
5. Change sibling plans DRAFT → REJECTED.
6. Change Order NEW → APPROVED. Approval time and selected-plan id are not duplicated on Order.
7. Commit all changes atomically.

An attempt claimed before `expiresAt` is allowed to approve after the deadline.

### Definite decline transaction

1. Verify the collection key.
2. Return installment #1 PENDING → SCHEDULED and clear collection start time.
3. If current time is already past derived `expiresAt`, mark Order EXPIRED; otherwise leave it NEW for another attempt.

### Unknown result

Leave Order NEW and installment #1 PENDING. Return `202 Accepted`. Recovery retries or reconciles with the same collection key; it never generates a new charge identity.

## 5. Order expiry

Expiry has two guards:

- Every activation command checks derived `createdAt + offerTtl` transactionally, so cleanup delay cannot allow a late attempt.
- A minute scheduler updates expired NEW Orders that have no in-flight first-installment attempt to EXPIRED.

DRAFT plans are not rewritten. Commands and API availability derive actionability from the parent Order: only NEW and unexpired Orders can start activation.

## 6. Later scheduled collection

At 02:00 Europe/Moscow:

1. Find a bounded batch of installments belonging to ACTIVE plans where status is SCHEDULED/OVERDUE and `dueDate <= today`.
2. Claim rows conditionally as PENDING and commit; overlapping workers skip already claimed rows.
3. For each claimed row, call the neighbor outside a transaction using its stable collection key.
4. Success: PENDING → PAID, store external result.
5. Definite failure: PENDING → OVERDUE.
6. Unknown: keep PENDING for the recovery scheduler.
7. After every success, if all plan installments are PAID, change ACTIVE → COMPLETED.

## 7. Stale PENDING recovery

Every minute, find PENDING rows whose `collectionStartedAt` is older than two minutes. Reissue/reconcile the external request with the same collection key.

- Success follows normal success finalization.
- Definite decline follows DRAFT-first-payment or ACTIVE-later-payment failure rules.
- Repeated unknown remains PENDING and is observable through logs/metrics; production-grade dead-letter handling is out of v1.

For a DRAFT activation attempt, recovery is driven by the installment PENDING state.

## 8. Complete

- After collection success, if every installment is PAID, change plan ACTIVE → COMPLETED.
- v1 has no cancellation transition. Post-v1, DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through a refund/reversal flow.

## 9. Required algorithm tests

- All three policies start on the Moscow purchase date and use exact 14/28-day gaps.
- Every schedule sum equals Order Money, including uneven division.
- Invalid currency precision and Order amounts below `1.00` of the selected currency are rejected.
- First decline keeps Order NEW/plan DRAFT and permits retry before expiry.
- First success atomically produces Order APPROVED, one ACTIVE plan, siblings REJECTED, and installment #1 PAID.
- Expiry leaves plans DRAFT but prevents activation.
- Two plans cannot collect first installments concurrently for one Order.
- Lost responses reuse the same collection key.
- Overlapping due jobs do not double-claim an installment.
- ACTIVE plans cannot be cancelled in v1.
