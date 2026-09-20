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
- BUILD Phase 1: local PostgreSQL Compose service and Flyway V1 baseline
- BUILD Phase 1: full Spring context verified against temporary PostgreSQL with `./gradlew test` on 2026-09-20

## In progress
- BUILD; ready to start Phase 2 shared kernel

## Not started
- BUILD Phases 2–6 (domain kernel, order, plans/API, collection job, hardening)

## Next
Start BUILD Phase 2: implement `Money` with unit tests, domain errors/ids, and the time port.
