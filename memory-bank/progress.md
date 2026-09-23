# Progress

## Done
- VAN: platform, Memory Bank, Level 3, domain/structure decisions
- PLAN: requirements, components, phases, REST/table sketch, creative flags
- Follow-up decisions: fixed schedules starting on purchase day, two-decimal currencies, Moscow time/02:00 job, and safe idempotent collection rules
- CREATIVE decision: Order lifecycle is NEW → APPROVED | EXPIRED; plans have no waiting/expiry status and become ACTIVE only after successful first collection
- CREATIVE architecture and algorithm documents drafted
- CREATIVE reviewed and completed; all cancellation transitions deferred from v1
- Generated skeleton verified with `./gradlew test` on 2026-09-03
- Git initialized; private GitHub repository published at `anastasiaKretova/payment-plan-service`
- Future cancellation semantics clarified: DRAFT may later be cancelled by anti-fraud; ACTIVE only by refund/reversal
- BUILD Phase 1: JPA/Flyway/PostgreSQL/Testcontainers dependencies and configuration
- BUILD Phase 1: local PostgreSQL Compose service and Flyway wiring
- BUILD Phase 1: full Spring context verified against temporary PostgreSQL with `./gradlew test` on 2026-09-20
- BUILD Phase 2: framework-free Money, typed ids, domain error hierarchy, and Clock port
- BUILD Phase 2: 11 kernel unit tests; full suite of 12 tests passes on 2026-09-20
- Design refinement: Money accepts any positive minor-unit value, while Order creation requires at least `1.00` of its currency
- Removed unused Money `plus`; aggregate ids now live beside their domain classes
- BUILD Phase 3 implemented locally: Order domain, feature-local ids, evolving Flyway V1 initial schema, repository adapter, create/get services
- Full Phase 3 suite: 17 tests pass, including PostgreSQL create/get and Hibernate schema validation
- Simplified Order persistence after review: expiry is derived; approval time, selected-plan id, and activation reservation fields were removed
- Removed Order version counter; locking will be revisited with real concurrent status transitions
- Kept CreateOrderService and GetOrderService separate as one-use-case classes; this is an architecture choice, not Kotlin-specific
- Replaced the empty V1 baseline and V2 first-table migration with a single pre-release `V1__initial_schema.sql`; remaining base tables will join V1 before it is frozen
- BUILD Phase 4A implemented locally: plan/installment domain, three schedule policies, exact split, minimal V1 tables, repositories, and read services
- POST `/orders` uses nested Money and atomically persists Order plus three DRAFT plans
- Removed the premature Order expiry-scan index; Phase 5 will use a dedicated PostgreSQL-backed expiration-task queue instead of scanning Orders
- Removed redundant plan/installment lookup indexes because their `(order_id, schedule_type)` and `(plan_id, sequence_number)` unique indexes already support those leading-column lookups
- Verified the exact REST-free Phase 4A snapshot: all 23 tests pass with `./gradlew clean test` on 2026-09-23

## In progress
- Preparing Phase 4A as a plan-core-only commit; it remains uncommitted pending explicit approval
- Phase 4B REST exists as a local draft but must be converted from handwritten DTOs to a committed OpenAPI contract with generated DTOs/server interfaces

## Not started
- BUILD Phase 4B contract-first REST and Phases 5–6 (activation/expiration/collection and hardening)

## Next
Verify the plan core independently, show the exact first-commit boundary, and wait for approval. Then build contract-first REST as a separate commit.
