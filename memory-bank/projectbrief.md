# Project Brief

## What this is
A home educational Kotlin service (`payment-plan-service`) that models a simplified BNPL flow: a customer buys now, the service builds a payment schedule, and then tracks whether each installment is paid on time.

## Goal of the current phase
BUILD Phase 4A plan domain/persistence is being prepared as a standalone first commit. Phase 4B REST will be a separate contract-first change using OpenAPI-generated DTOs and server interfaces. Nothing is committed without explicit confirmation.

The pre-release `V1__initial_schema.sql` is the evolving base schema and will include the remaining core tables before its first shared deployment.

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
