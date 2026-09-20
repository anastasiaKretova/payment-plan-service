package dev.kretova.paymentplan.common.id

import dev.kretova.paymentplan.common.error.DomainValidationException
import java.util.UUID

@JvmInline
value class OrderId(val value: UUID) {
	companion object {
		fun new(): OrderId = OrderId(UUID.randomUUID())

		fun parse(value: String): OrderId = OrderId(parseUuid(value, "orderId"))
	}
}

@JvmInline
value class PaymentPlanId(val value: UUID) {
	companion object {
		fun new(): PaymentPlanId = PaymentPlanId(UUID.randomUUID())

		fun parse(value: String): PaymentPlanId = PaymentPlanId(parseUuid(value, "paymentPlanId"))
	}
}

@JvmInline
value class InstallmentId(val value: UUID) {
	companion object {
		fun new(): InstallmentId = InstallmentId(UUID.randomUUID())

		fun parse(value: String): InstallmentId = InstallmentId(parseUuid(value, "installmentId"))
	}
}

@JvmInline
value class CustomerId(val value: String) {
	init {
		if (value.isBlank()) {
			throw DomainValidationException(
				code = "INVALID_CUSTOMER_ID",
				message = "customerId must not be blank",
			)
		}
	}
}

private fun parseUuid(value: String, fieldName: String): UUID =
	try {
		UUID.fromString(value)
	} catch (exception: IllegalArgumentException) {
		throw DomainValidationException(
			code = "INVALID_ID",
			message = "$fieldName must be a valid UUID",
			cause = exception,
		)
	}
