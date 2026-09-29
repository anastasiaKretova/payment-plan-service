package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus

enum class PaymentResult {
	SUCCEEDED,
	DECLINED,
}

data class RecordedPaymentResult(
	val transactionId: String,
	val status: PaymentSessionStatus,
)
