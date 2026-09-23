# Style Guide

- Kotlin idioms: data/value classes for domain values; typed ids live beside their owning aggregate, not in a global id package. Avoid Java-style anemic beans where a domain type is enough.
- Amounts go through `Money` (amount + currency) in `common/`, not raw `BigDecimal` at aggregate boundaries.
- Prefer explicit names (`PaymentPlan`, `Installment`) over vague `Entity` / `Dto` suffixes in domain.
- Keep Spring annotations at the edges (web, persistence); domain should be testable without a context.
- JPA entities/adapters stay in `…/persistence`; domain types are not annotated as the public model if that fights Kotlin value objects — map at the adapter.
- One language in public API later; discussion and Memory Bank may stay in Russian if that is how we think.
