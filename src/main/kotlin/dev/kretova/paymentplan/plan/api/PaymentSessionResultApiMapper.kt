package dev.kretova.paymentplan.plan.api

import dev.kretova.paymentplan.generated.model.PaymentSessionResultResponse
import dev.kretova.paymentplan.generated.model.PaymentSessionResultStatus
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.RecordedPaymentResult
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus

internal fun PaymentSessionResultStatus.toDomain(): PaymentResult = when (this) {
	PaymentSessionResultStatus.SUCCEEDED -> PaymentResult.SUCCEEDED
	PaymentSessionResultStatus.DECLINED -> PaymentResult.DECLINED
}

internal fun RecordedPaymentResult.toApiResponse(): PaymentSessionResultResponse = PaymentSessionResultResponse(
	transactionId = transactionId,
	status = when (status) {
		PaymentSessionStatus.SUCCEEDED -> PaymentSessionResultStatus.SUCCEEDED
		PaymentSessionStatus.DECLINED -> PaymentSessionResultStatus.DECLINED
		PaymentSessionStatus.CREATED, PaymentSessionStatus.PENDING ->
			error("Only a terminal payment session status can be returned from result processing")
	},
)
