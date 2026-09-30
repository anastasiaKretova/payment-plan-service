package dev.kretova.paymentplan.order.domain

import dev.kretova.paymentplan.common.error.DomainValidationException

@JvmInline
value class CustomerId(val value: String) {
	init {
		if (value.isBlank()) {
			throw DomainValidationException(
				code = "INVALID_CUSTOMER_ID",
				message = "customerId must not be blank",
			)
		}
		if (value.length > MAX_LENGTH) {
			throw DomainValidationException(
				code = "INVALID_CUSTOMER_ID",
				message = "customerId must be at most $MAX_LENGTH characters",
			)
		}
	}

	companion object {
		private const val MAX_LENGTH = 255
	}
}
