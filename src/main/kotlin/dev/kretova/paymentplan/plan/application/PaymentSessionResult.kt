package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus

sealed interface PaymentResult {
	data class Succeeded(val paymentMethodId: String) : PaymentResult {
		init {
			if (paymentMethodId.isBlank() || paymentMethodId.length > 255) {
				throw DomainValidationException(
					code = "INVALID_PAYMENT_METHOD_ID",
					message = "A successful payment must include a non-blank payment method id of at most 255 characters",
				)
			}
		}
	}

	data object Declined : PaymentResult
}

data class RecordedPaymentResult(
	val transactionId: String,
	val status: PaymentSessionStatus,
)
