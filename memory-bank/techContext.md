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
- Plan/Installment domain, persistence, schedule factory, and query services are committed in Phase 4A
- Phase 4B REST is implemented locally: OpenAPI Generator 7.25.0 generates Boot 4 Kotlin models and API interfaces from `src/main/openapi/payment-plan-service.yaml`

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
- Activation locks a NEW order, records SELECTED and CREATED, calls the provider outside the transaction and checks the order deadline again under lock before recording PENDING. Only PENDING may be replayed after the deadline.
- Callback endpoint: generated `POST /internal/payment-sessions/result`, required `X-Payment-Callback-Token` from `PAYMENT_CALLBACK_TOKEN`, and terminal SUCCEEDED/DECLINED result body.
- Payment recovery uses a partial index on (created_at, id) for PENDING and automatic CREATED sessions. HTTP timeout defaults to two seconds. Only automatic charges have an immediate transport retry and background start recovery. The provider must require interactive confirmation for the first payment.
- JPA layer uses ordinary amount/currency columns and maps them to domain Money; domain types remain persistence-agnostic.
- Repository lookup boundary: optional `find…` returns null, public `get…` throws a domain not-found error, and internal `require…` throws for a broken FK-backed invariant; the JPA adapter owns both errors. Aggregate-owned accessors enforce their own non-null invariants without repeating checks in application services.
- Collector: HTTP RestClient adapter plus configurable local stub; no internal job-trigger HTTP endpoint in v1.
- Concurrency: parent-Order lock plus unique SELECTED/ACTIVE/COMPLETED plan index, one CREATED/PENDING PaymentSession per installment, and no open DB transaction during network calls.
- Expiry uses the order creation time plus 30 minutes. The worker claims due tasks with FOR UPDATE SKIP LOCKED. It expires NEW orders unless the first payment is PENDING. The payment result then decides whether to approve or expire the order.
- Existing skeleton: Boot 4.1.1, Kotlin 2.3.21, Java 21, webmvc, validation, actuator
- Source control: private GitHub repository `https://github.com/anastasiaKretova/payment-plan-service`, default branch `main`
- Colima compatibility: Gradle tests use its local Docker socket as a fallback only when `DOCKER_HOST` is absent and the socket exists
- Future-only status semantics: DRAFT may transition to CANCELLED after anti-fraud/business rejection; ACTIVE may transition to CANCELLED only through refund/reversal. v1 implements neither cancellation path.
- Money construction is the only normalization boundary: accepted values are stored at scale 2 and input with scale above 2 is rejected. No arithmetic API exists until a concrete domain use-case needs it.
- Money accepts positive amounts from one minor unit up to the Long minor-unit limit. Order creation requires at least `1.00` of the selected two-decimal currency (100 minor units).
- Money's maximum is `92233720368547758.07` in supported two-decimal currencies, exactly `Long.MAX_VALUE` minor units; larger values are rejected as `AMOUNT_TOO_LARGE` before Long conversion. The OpenAPI amount description documents this bound.
- UUID aggregate ids are Kotlin value classes defined next to their aggregate: OrderId, PaymentPlanId, and InstallmentId. CustomerId is a non-blank external string id beside Order.
- `CustomerId` is limited to 255 characters in the OpenAPI create contract and domain value object, matching `orders.customer_id VARCHAR(255)`; invalid requests return 400 before persistence.
- Domain code reads time through `common.time.Clock`; `SystemClock` is the production implementation.
- Git policy: keep completed changes uncommitted until the user explicitly approves commit/push.
- Applied Flyway migrations stay unchanged. V2 adds automatic attempt dates and uniqueness. V3 narrows the reconciliation index and restores missing expiration tasks for NEW orders with interactive CREATED sessions.
- Order has no speculative optimistic-lock version. Revisit locking when concurrent approval/expiry is implemented.
- Phase 4 persistence is intentionally minimal: plan stores id/order/status/schedule type; installment stores id/plan/sequence/money/due-date/status. No derived count/interval/timestamps or future collection fields.
- V1 includes the implemented plan and installment transitions through Phase 5; later schema changes belong in new migrations.
- Public create request uses nested Money. The REST contract is OpenAPI-first: Gradle generates DTOs and server interfaces, while handwritten adapters map them to the domain. Activation is not exposed until first collection exists.
- Order keeps two identities separate: service `OrderId` is a UUID and shop `ExternalOrderId` is a required string. `external_id` is not globally unique without a merchant/shop identifier; no premature uniqueness constraint is added.
- Generated API sources live only under ignored `build/generated/openapi` and are recreated before `compileKotlin`; only the YAML, Gradle configuration, controllers, mappers, handlers, and tests belong in Git.
- Generated contract enums are mapped explicitly with exhaustive Kotlin `when` expressions instead of name-based string conversion, so domain enum expansion requires a conscious API decision.
