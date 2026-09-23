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
	}
}
