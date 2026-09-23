# Tech Context

## Already in the repo
- Kotlin JVM 2.3.21, Spring Boot 4.1.1, Gradle
- Java 21 toolchain
- Starters: webmvc, validation, actuator
- Jackson Kotlin module
- Spring Data JPA, Flyway PostgreSQL, PostgreSQL JDBC driver
- Spring Boot Testcontainers and Testcontainers PostgreSQL/JUnit Jupiter
- Package: `dev.kretova.paymentplan`
- Datasource defaults to local PostgreSQL at `localhost:5432/payment_plan`; `DB_URL`, `DB_USER`, and `DB_PASSWORD` override it
- `compose.yaml` provides local PostgreSQL 17; Testcontainers provides isolated PostgreSQL 17 for integration tests
- Flyway owns the schema; Hibernate is configured with `ddl-auto=validate`
- Shared kernel implemented without framework annotations: Money, domain errors, and Clock
- Order implemented as a framework-free aggregate; its ids live in `order/domain`, while JPA mapping stays in `order/persistence`
- The evolving pre-release Flyway V1 initial schema creates `orders`; transactional create/get services use the Order repository port and JPA adapter
- Plan domain and application implementation have not started yet

## Platform
- OS: macOS (darwin 25.3.0)
- Path separator: `/`
- Shell: zsh

## Open technical choices (CREATIVE)
- None. CREATIVE decisions are approved and do not block BUILD.

## Decided technical choices
- Money: value object `Money` (amount + currency) in `common/`
- Persistence: PostgreSQL + Flyway + Spring Data JPA from the start
- Integration tests: Testcontainers with Postgres
- Payment neighbor: outbound port; not a domain package
- Scheduling: daily scan via Spring scheduling at 02:00 `Europe/Moscow`
- Schedule policies: fixed in code for v1 — `(4, 14 days)`, `(4, 28 days)`, `(6, 28 days)`; first due on the order creation date
- Currency: ISO 4217 codes with exactly two fraction digits; amount scale greater than 2 is invalid
- Main application class stays in root package `dev.kretova.paymentplan`; application-edge jobs/config live under `application/`
- Activation uses no extra plan status: while Order is NEW, claim installment #1 as PENDING while the plan remains DRAFT; call the neighbor; on success atomically set installment PAID + Order APPROVED + chosen plan ACTIVE + sibling plans REJECTED. Failed attempts remain retryable until `order.expiresAt`; on timeout only Order becomes EXPIRED and historical plans remain DRAFT/non-actionable.
- JPA layer uses ordinary amount/currency columns and maps them to domain Money; domain types remain persistence-agnostic.
- Collector: HTTP RestClient adapter plus configurable local stub; no internal job-trigger HTTP endpoint in v1.
- Concurrency: conditional installment claims, two-minute stale-PENDING recovery, and no open DB transaction during network calls. Cross-plan first-payment concurrency is intentionally unresolved until Phase 5; do not add speculative Order columns.
- Expiry: `expiresAt` is derived from `createdAt + 30 minutes`; activation checks it transactionally and cleanup uses `created_at` plus the fixed TTL.
- Existing skeleton: Boot 4.1.1, Kotlin 2.3.21, Java 21, webmvc, validation, actuator
- Source control: private GitHub repository `https://github.com/anastasiaKretova/payment-plan-service`, default branch `main`
- Colima compatibility: Gradle tests use its local Docker socket as a fallback only when `DOCKER_HOST` is absent and the socket exists
- Future-only status semantics: DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through refund/reversal. v1 implements neither cancellation path.
- Money construction is the only normalization boundary: accepted values are stored at scale 2 and input with scale above 2 is rejected. No arithmetic API exists until a concrete domain use-case needs it.
- Money accepts any positive amount from one minor unit. Order creation requires at least `1.00` of the selected two-decimal currency (100 minor units).
- UUID aggregate ids are Kotlin value classes defined next to their aggregate. OrderId exists now; PaymentPlanId and InstallmentId will appear with their Phase 4 classes. CustomerId is a non-blank external string id beside Order.
- Domain code reads time through `common.time.Clock`; `SystemClock` is the production implementation.
- Git policy: keep completed changes uncommitted until the user explicitly approves commit/push.
- During pre-release development, `V1__initial_schema.sql` is intentionally evolving and will collect the remaining base tables. Freeze V1 at the first shared/long-lived deployment; only then do migrations become append-only. A migration may contain several related tables.
- Order has no speculative optimistic-lock version. Revisit locking when concurrent approval/expiry is implemented.
