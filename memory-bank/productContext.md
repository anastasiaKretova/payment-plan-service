# Product Context

## User-facing idea
Someone starts a **NEW Order** and receives several DRAFT payment plans for 30 minutes. Selecting a draft persists SELECTED and starts a first-payment session while Order stays NEW. Only successful collection changes Order to `APPROVED`, activates the selected plan, and rejects sibling offers. Failed first payment leaves the Order NEW and the selected plan retryable until the deadline. If time runs out, Order becomes `EXPIRED`; its plans remain as non-actionable history. An ACTIVE plan becomes `COMPLETED` after all installments are paid; a daily job will handle later due installments.

## Core vocabulary
- **Order** — own aggregate in `order/`: purchase attempt to be paid in parts (amount, currency, `customerId`, `createdAt`). `expiresAt` is derived as `createdAt + 30 minutes`, not stored. `NEW → APPROVED` only after the first collection succeeds; otherwise `NEW → EXPIRED`. Plan points at `orderId`; selected plan is derived from plan data. No Customer entity in v1.
- **PaymentPlan** — one proposed or selected schedule. Many per order; at most one SELECTED/ACTIVE. Selection is persisted before the neighbor-owned first-payment session starts; only a later successful result changes SELECTED → ACTIVE and rejects sibling offers. In v1, ACTIVE → COMPLETED; cancellation is deferred. Future DRAFT cancellation may come from anti-fraud, while ACTIVE cancellation requires refund/reversal. Lives in `plan/`.
- **Installment** — one row of a plan’s schedule: amount, due date, status. Obligation, not a money movement. The later-collection step will mark a definitively declined due installment OVERDUE and keep retrying daily; success changes SCHEDULED/OVERDUE to PAID. External transaction history belongs to PaymentSession.
- **Payment neighbor** — external service we **call** to collect N; it reports success/failure and owns the card chosen at first payment. With checkout consent for automatic later charges, it returns an opaque payment-method id after first success for us to use on later collections. No raw card data or local Payment entity.
- **SchedulePolicy** — one of three fixed v1 offers: 4 payments every 14 days, 4 payments every 28 days, or 6 payments every 28 days. The first payment is due on the purchase date. “2/4/6 months” are product labels; the domain uses fixed-day intervals and the final payment therefore occurs one interval before the nominal period count ends.
- **Money** — shared value object: positive amount + ISO 4217 currency (`common/`). v1 supports currencies with two fraction digits and rejects excessive input precision.
- **Customer** — deferred; only `customerId` on the order.

## Success for the learning project
Clear domain boundaries, testable rules (e.g. sum of installments equals order amount on every draft), history of offers, and a package layout that can grow without a rewrite.

## Time convention
- Due dates are calculated using the `Europe/Moscow` business zone.
- The automatic collection scan runs daily at 02:00 Moscow time, chosen as a low-activity window for this learning scenario.
- Schedule intervals are exactly 14 or 28 days; calendar-month arithmetic is intentionally out of v1.
