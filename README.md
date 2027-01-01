# Payment Plan Service

A Kotlin/Spring Boot installment payment service. It creates orders and payment
schedules, selects a plan, requests payment from an external payment provider,
and manages subsequent collections. The provider handles payments and card data.

## Getting started

Requirements: JDK 21 and a running Docker engine (Docker Desktop or Colima).
The project includes the Gradle wrapper; no separate Gradle installation is required.

```sh
docker compose up -d --wait postgres
./gradlew bootRun
```

The API runs at `http://localhost:8080` by default; PostgreSQL uses port 5432.
In IntelliJ IDEA, select JDK 21 for the project SDK and Gradle JVM, start the
database through Compose, and run `PaymentPlanServiceApplication`.

```sh
curl http://localhost:8080/actuator/health
./gradlew test
```

Health returns HTTP `200` with `UP` when the database is available and HTTP `503`
with `DOWN` when it is unavailable. Component states, including `db`, are exposed
without connection details. The endpoint checks local infrastructure, not the provider.

Tests start temporary PostgreSQL containers independently of the Compose database.
Docker must be running. Gradle automatically uses the standard Colima socket
when available and `DOCKER_HOST` is not set.

`docker compose stop` stops the database while preserving data in the named
volume `payment-plan-postgres`. Flyway applies migrations at startup; Hibernate
validates the schema without creating it. Keep applied migrations unchanged and
add subsequent changes as new `V…__….sql` files. If an existing database contains
duplicate automatic attempts for the same day, the V2 unique-index migration
fails; investigate the data instead of deleting it automatically.

### Upgrading from V2 to V3

Stop all older application instances and let in-flight requests finish before
starting the new version. Keep PostgreSQL running. Start one updated instance
and let Flyway apply V3 before starting any other updated instances.

V3 restores missing expiration tasks for `NEW` orders with a first payment in
`CREATED`. An older worker could remove those tasks again. An older activation
handler could also record a late payment start after the new worker expired
the order. Use the same application version on all instances sharing the database.

## Local payment walkthrough

The default `stub` gateway returns a transaction ID and a placeholder redirect
URL, not a real checkout. It does not complete payments or return terminal results
during status polling; simulate results through callbacks.

Create an order:

```sh
curl -X POST http://localhost:8080/orders/create \
  -H 'Content-Type: application/json' \
  -d '{"externalId":"shop-order-1","customerId":"customer-1","money":{"amount":1200.00,"currency":"RUB"}}'
```

The response contains the order and three `DRAFT` plans. Copy the selected plan's `id`:

```sh
curl -X POST http://localhost:8080/plans/PLAN_ID/activate
```

The plan becomes `SELECTED`. The response includes `payment.transactionId`,
`payment.status`, and `payment.redirectUrl`. The status may already be terminal
if a callback arrives during the request. Switching plans after selection is not
allowed. If the provider times out, retry activation on the same plan within
the checkout window. This reuses the same session and idempotency key.
A confirmed decline allows a new attempt with a new key.

Simulate a successful provider callback using the returned `transactionId`:

```sh
curl -X POST http://localhost:8080/internal/payment-sessions/result \
  -H 'Content-Type: application/json' \
  -H 'X-Payment-Callback-Token: local-callback-token' \
  -d '{"transactionId":"TRANSACTION_ID","status":"SUCCEEDED","paymentMethodId":"card-reference-1"}'

curl http://localhost:8080/plans/PLAN_ID
```

After success, the order is `APPROVED`, the plan is `ACTIVE`, and the first
installment is `PAID`. `paymentMethodId` is an opaque provider-side card reference
used for subsequent automatic collections. To simulate a decline, send
`status: DECLINED` without `paymentMethodId`. The callback handles both first
and subsequent payments.

The complete API contract is in `src/main/openapi/payment-plan-service.yaml`.
Models and server interfaces are generated during the build into
`build/generated/openapi`. Do not edit or commit generated files.

## Schedules and lifecycle

Order creation atomically creates all three options. The first payment is due
on the purchase date; intervals use fixed days rather than calendar months.

| Type | Installments | Interval | Payment days after purchase |
|---|---:|---:|---|
| `PAY_IN_4_BIWEEKLY` | 4 | 14 days | 0, 14, 28, 42 |
| `PAY_IN_4_FOUR_WEEKLY` | 4 | 28 days | 0, 28, 56, 84 |
| `PAY_IN_6_FOUR_WEEKLY` | 6 | 28 days | 0, 28, 56, 84, 112, 140 |

Policies are defined in `SchedulePolicy` and `PaymentPlanFactory`, not through env.
To change draft options or the algorithm, update these classes and their tests,
and the OpenAPI enum when necessary. Regular installments are rounded up to the
smallest currency unit; the last receives the remainder and is equal to or smaller
than preceding installments. The total is preserved. Supported ISO currencies
have two fractional digits. The minimum order amount is `1.00` in the selected
currency; the maximum Money amount is `92233720368547758.07`.

The checkout window lasts 30 minutes from order creation. First payment requires
customer confirmation through a redirect. The service records `PENDING` before
returning the redirect. Until then the session stays `CREATED` and only the
customer can retry. If the deadline passes first, the service withholds the
redirect and the expiration worker marks the order `EXPIRED`. The plan stays
`SELECTED` and the session stays `CREATED` for history.

A `PENDING` first payment may finish after the deadline. The callback or status
check then approves the order on success or expires it on decline.

Subsequent installments are collected on their due date at or after 02:00 in
`Europe/Moscow`. A declined installment becomes `OVERDUE` and is retried on the
next Moscow date, without a limit on the number of retry days. At most one automatic
attempt per installment is allowed on a given date. Reconciliation recovers
missing responses and callbacks. Once all installments are `PAID`, the plan
becomes `COMPLETED`.

## Configuration

Set variables in the application environment or an IntelliJ IDEA Run Configuration.
Compose uses fixed local credentials; changing application `DB_*` variables does
not change the container's database or user.

| Variable | Default | Purpose |
|---|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/payment_plan` | JDBC URL |
| `DB_USER` | `payment_plan` | Database user |
| `DB_PASSWORD` | `payment_plan` | Database password |
| `PAYMENT_SERVICE_MODE` | `stub` | `stub` or `http` |
| `PAYMENT_SERVICE_BASE_URL` | `http://localhost:8090` | Provider URL in HTTP mode |
| `PAYMENT_SERVICE_REQUEST_TIMEOUT` | `PT2S` | Request timeout |
| `PAYMENT_SERVICE_START_RETRIES` | `1` | Immediate transport retries for automatic charges only, using the same idempotency key |
| `PAYMENT_CALLBACK_TOKEN` | `local-callback-token` | Incoming callback token |
| `ORDER_EXPIRATION_BATCH_SIZE` | `100` | Expiration task batch size |
| `ORDER_EXPIRATION_POLL_INTERVAL` | `PT1M` | Expiration polling interval |
| `ORDER_EXPIRATION_INITIAL_DELAY` | `PT1M` | Initial expiration worker delay |
| `PAYMENT_RECONCILIATION_MINIMUM_AGE` | `PT30S` | Minimum session age for reconciliation |
| `PAYMENT_RECONCILIATION_BATCH_SIZE` | `100` | Reconciliation batch size |
| `PAYMENT_RECONCILIATION_POLL_INTERVAL` | `PT1M` | Reconciliation interval |
| `PAYMENT_RECONCILIATION_SCHEDULER_INITIAL_DELAY` | `PT1M` | Initial reconciliation delay |
| `PAYMENT_COLLECTION_BATCH_SIZE` | `100` | Collection batch size |
| `PAYMENT_COLLECTION_POLL_INTERVAL` | `PT1M` | Collection polling interval |
| `PAYMENT_COLLECTION_SCHEDULER_INITIAL_DELAY` | `PT1M` | Initial collection worker delay |

Durations use ISO-8601 notation (`PT2S`, `PT1M`). In HTTP mode, the provider must
support `POST /payment-sessions` with an `Idempotency-Key` header and
`GET /payment-sessions/{transactionId}` for status lookup. Repeating a start request
with the same key must return the same transaction; a new payment attempt uses
a new key. See `HttpPaymentSessionGateway` for the expected provider contract.
