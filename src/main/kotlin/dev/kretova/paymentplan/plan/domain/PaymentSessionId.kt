package dev.kretova.paymentplan.plan.domain

import java.util.UUID

@JvmInline
value class PaymentSessionId(val value: UUID) {
	companion object {
		fun new(): PaymentSessionId = PaymentSessionId(UUID.randomUUID())
	}
}
