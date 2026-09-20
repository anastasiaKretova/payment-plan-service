# Active Context

## Current Focus
**CREATIVE review**: architecture and algorithm drafts are written in `creative-architecture.md` and `creative-algorithms.md`. Next: joint review, then mark CREATIVE complete and start BUILD.

## Status
Level 3. Planning done. CREATIVE documents drafted; BUILD waits for joint review.

## Latest Changes
- Wrote implementation plan: 6 phases, tables, REST sketch, Testcontainers, no refunds in v1.
- Locked three fixed-day schedule policies: 4×14 days, 4×28 days, 6×28 days; first installment is due on the purchase/order date.
- Locked activation semantics: first collection happens immediately while Order is NEW and the plan remains DRAFT; only success produces Order APPROVED, chosen plan ACTIVE, and sibling plans REJECTED. Failure is retryable for 30 minutes; timeout changes only Order to EXPIRED. No plan-level waiting/expiry status.
- Locked two-decimal ISO currencies, Moscow business time, and daily collection at 02:00 Europe/Moscow.
- Locked safe collection flow: conditional `PENDING` claim, stable idempotency key, call outside DB transaction, stale-PENDING recovery; cancellation is rejected while an installment is PENDING.
- Kept `PaymentPlanServiceApplication` in the root package for component scanning.
- Tech validation: `./gradlew test` passed on the generated skeleton on 2026-09-03.
- Added CREATIVE architecture and algorithm documents covering API, persistence, activation lease, first payment, expiry, idempotent collection, jobs, cancellation, and tests.
- Initialized Git and published the current project to the private GitHub repository `anastasiaKretova/payment-plan-service`; local `main` tracks `origin/main`.
