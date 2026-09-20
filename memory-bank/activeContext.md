# Active Context

## Current Focus
**CREATIVE complete**: architecture and algorithms are approved. Next: BUILD Phase 1 — platform dependencies, PostgreSQL configuration, Flyway baseline, and Testcontainers context test.

## Status
Level 3. PLAN and CREATIVE complete. Ready to enter BUILD.

## Latest Changes
- Wrote implementation plan: 6 phases, tables, REST sketch, Testcontainers, no refunds in v1.
- Locked three fixed-day schedule policies: 4×14 days, 4×28 days, 6×28 days; first installment is due on the purchase/order date.
- Locked activation semantics: first collection happens immediately while Order is NEW and the plan remains DRAFT; only success produces Order APPROVED, chosen plan ACTIVE, and sibling plans REJECTED. Failure is retryable for 30 minutes; timeout changes only Order to EXPIRED. No plan-level waiting/expiry status.
- Locked two-decimal ISO currencies, Moscow business time, and daily collection at 02:00 Europe/Moscow.
- Locked safe collection flow: conditional `PENDING` claim, stable idempotency key, call outside DB transaction, and stale-PENDING recovery.
- Removed cancellation from v1: an ACTIVE plan can only complete; cancellation will be introduced with refunds in a later phase.
- Kept `PaymentPlanServiceApplication` in the root package for component scanning.
- Tech validation: `./gradlew test` passed on the generated skeleton on 2026-09-03.
- Completed CREATIVE architecture and algorithm documents covering API, persistence, activation lease, first payment, expiry, idempotent collection, jobs, completion, and tests.
- Initialized Git and published the current project to the private GitHub repository `anastasiaKretova/payment-plan-service`; local `main` tracks `origin/main`.
