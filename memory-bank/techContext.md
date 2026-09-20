# Tech Context

## Already in the repo
- Kotlin JVM 2.3.21, Spring Boot 4.1.1, Gradle
- Java 21 toolchain
- Starters: webmvc, validation, actuator
- Jackson Kotlin module
- Package: `dev.kretova.paymentplan`
- No database starter yet (to add: JPA, Flyway, Postgres driver)
- Skeleton app only (`PaymentPlanServiceApplication`)

## Platform
- OS: macOS (darwin 25.3.0)
- Path separator: `/`
- Shell: zsh

## Open technical choices (CREATIVE)
- No unresolved technical choice is blocking BUILD; the drafted decisions await joint review.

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
- Concurrency: technical activation lease on Order, conditional installment claims, two-minute stale-PENDING recovery, and no open DB transaction during network calls.
- Expiry: transactional time check on every activation plus minute cleanup for NEW Orders without an activation lease.
- Existing skeleton: Boot 4.1.1, Kotlin 2.3.21, Java 21, webmvc, validation, actuator
- Source control: private GitHub repository `https://github.com/anastasiaKretova/payment-plan-service`, default branch `main`
