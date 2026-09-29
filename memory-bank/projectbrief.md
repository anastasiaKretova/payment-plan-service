# Project Brief

## What this is
A home educational Kotlin service (`payment-plan-service`) that models a simplified BNPL flow: a customer buys now, the service builds a payment schedule, and then tracks whether each installment is paid on time.

## Goal of the current phase
BUILD Phases 1–5 are complete. Phase 6 hardening is next; the review bug allowing two automatic payment sessions for one installment on the same Moscow date is fixed.

The initial schema is in `V1__initial_schema.sql`. New schema changes use append-only Flyway migrations; `V2__automatic_attempt_date.sql` backfills existing automatic sessions and adds a uniqueness guard.

## Non-goals (v1, unless we reopen them)
- Real acquiring / card charging
- Credit scoring / underwriting
- Multi-tenant SaaS
- Public API for merchants at production quality
- Accounting / ledger completeness
- Deleting offered draft plans (history of proposals is required)
- Customer profile / CRM entity
- Local payment ledger / Payment aggregate (collection is outsourced; we only track obligation status)
- Refunds / REFUNDED / PARTIALLY_REFUNDED (later overlay)
- Cancelling any plan in v1. Future `DRAFT → CANCELLED` may represent anti-fraud/business rejection; future `ACTIVE → CANCELLED` requires refund/reversal
