package dev.kretova.paymentplan.order.domain

import dev.kretova.paymentplan.common.error.DomainValidationException

@JvmInline
value class ExternalOrderId(val value: String) {
	init {
		if (value.isBlank()) {
			throw DomainValidationException(
				code = "INVALID_EXTERNAL_ORDER_ID",
				message = "externalId must not be blank",
			)
		}
	}
}
