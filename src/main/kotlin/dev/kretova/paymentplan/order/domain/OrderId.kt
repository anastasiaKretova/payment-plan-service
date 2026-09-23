package dev.kretova.paymentplan.order.domain

import dev.kretova.paymentplan.common.error.DomainValidationException
import java.util.UUID

@JvmInline
value class OrderId(val value: UUID) {
	companion object {
		fun new(): OrderId = OrderId(UUID.randomUUID())

		fun parse(value: String): OrderId =
			try {
				OrderId(UUID.fromString(value))
			} catch (exception: IllegalArgumentException) {
				throw DomainValidationException(
					code = "INVALID_ORDER_ID",
					message = "orderId must be a valid UUID",
					cause = exception,
				)
			}
	}
}
