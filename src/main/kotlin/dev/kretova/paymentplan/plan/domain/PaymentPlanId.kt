package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainValidationException
import java.util.UUID

@JvmInline
value class PaymentPlanId(val value: UUID) {
	companion object {
		fun new(): PaymentPlanId = PaymentPlanId(UUID.randomUUID())

		fun parse(value: String): PaymentPlanId =
			try {
				PaymentPlanId(UUID.fromString(value))
			} catch (exception: IllegalArgumentException) {
				throw DomainValidationException(
					code = "INVALID_PAYMENT_PLAN_ID",
					message = "paymentPlanId must be a valid UUID",
					cause = exception,
				)
			}
	}
}
