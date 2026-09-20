# Creative Algorithms

## 1. Money validation

1. Parse the three-letter code with `java.util.Currency`.
2. Accept it only when `defaultFractionDigits == 2`.
3. Require amount `> 0` and `scale <= 2`; reject excessive precision instead of rounding it.
4. Normalize accepted amounts to scale 2.
5. Convert to exact integer minor units for schedule splitting.
6. `Money` itself accepts any positive amount from one minor unit. The order-offer use-case separately requires at least six minor units because v1 always builds a six-installment offer and every installment must be positive.

All arithmetic between Money values requires identical currencies.

## 2. Schedule generation

Fixed policies:

| Code | Count | Interval |
|---|---:|---:|
| `PAY_IN_4_BIWEEKLY` | 4 | 14 days |
| `PAY_IN_4_FOUR_WEEKLY` | 4 | 28 days |
| `PAY_IN_6_FOUR_WEEKLY` | 6 | 28 days |

For each policy:

1. Before generating offers, require the total to contain at least six minor units (the largest installment count).
2. Convert order creation instant to `LocalDate` in `Europe/Moscow`; this is installment #1 due date.
3. For zero-based index `i`, calculate `dueDate = purchaseDate + i * intervalDays`.
4. Calculate `base = totalMinor / count` and `remainder = totalMinor % count`.
5. Give `base` to every installment except the last.
6. Give `base + remainder` to the last installment.
7. Assert every installment is positive and their sum equals Order Money exactly.

Example: `100.00 / 6` becomes `16.66 × 5 + 16.70`.

## 3. Create Order and offers

One transaction:

1. Validate customer id and Money.
2. Read `now` from injected `Clock`.
3. Create Order NEW with `createdAt = now`, `expiresAt = now + 30 minutes`.
4. Generate all three immutable DRAFT plans and their installment rows.
5. Save Order and plans.
6. Return Order plus plan summaries.

## 4. Start activation and first collection

### Claim transaction

1. Lock Order or use an equivalent conditional update.
2. Require Order NEW.
3. If `now >= expiresAt` and there is no activation lease, mark Order EXPIRED and return `ORDER_EXPIRED`.
4. Require selected plan belongs to the Order and is DRAFT.
5. If the Order already has an activation lease, return `ACTIVATION_IN_PROGRESS`; do not start a second charge for another plan.
6. Set `activationPlanId`, `activationStartedAt` on Order.
7. Change selected installment #1 `SCHEDULED → PENDING`; set its stable `collectionKey` and `collectionStartedAt`.
8. Commit.

### External call

Call `PaymentCollector` outside the transaction.

### Collected finalization transaction

1. Lock Order, selected plan, sibling DRAFT plans, and installment #1.
2. Verify the lease and collection key still match this attempt.
3. Mark installment #1 PAID and store `externalPaymentId`, `paidAt`.
4. Change selected plan DRAFT → ACTIVE.
5. Change sibling plans DRAFT → REJECTED.
6. Change Order NEW → APPROVED; set `approvedAt`, `selectedPlanId`; clear activation lease.
7. Commit all changes atomically.

An attempt claimed before `expiresAt` is allowed to approve after the deadline.

### Definite decline transaction

1. Verify the lease/key.
2. Return installment #1 PENDING → SCHEDULED and clear collection start time.
3. Clear the Order activation lease.
4. If current time is already past `expiresAt`, mark Order EXPIRED; otherwise leave it NEW for another attempt.

### Unknown result

Leave Order NEW with its activation lease and installment #1 PENDING. Return `202 Accepted`. Recovery retries or reconciles with the same collection key; it never generates a new charge identity.

## 5. Order expiry

Expiry has two guards:

- Every activation command checks `expiresAt` transactionally, so cleanup delay cannot allow a late attempt.
- A minute scheduler updates NEW Orders with expired time and no activation lease to EXPIRED.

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

For a DRAFT activation attempt, Order lease and installment PENDING state are recovered together.

## 8. Complete

- After collection success, if every installment is PAID, change plan ACTIVE → COMPLETED.
- v1 has no cancellation transition. Post-v1, DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through a refund/reversal flow.

## 9. Required algorithm tests

- All three policies start on the Moscow purchase date and use exact 14/28-day gaps.
- Every schedule sum equals Order Money, including uneven division.
- Invalid currency precision and amounts below six minor units are rejected.
- First decline keeps Order NEW/plan DRAFT and permits retry before expiry.
- First success atomically produces Order APPROVED, one ACTIVE plan, siblings REJECTED, and installment #1 PAID.
- Expiry leaves plans DRAFT but prevents activation.
- Two plans cannot collect first installments concurrently for one Order.
- Lost responses reuse the same collection key.
- Overlapping due jobs do not double-claim an installment.
- ACTIVE plans cannot be cancelled in v1.
