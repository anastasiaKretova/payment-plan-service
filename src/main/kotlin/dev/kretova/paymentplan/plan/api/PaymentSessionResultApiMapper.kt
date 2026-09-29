package dev.kretova.paymentplan.plan.api

import dev.kretova.paymentplan.generated.model.PaymentSessionResultResponse
import dev.kretova.paymentplan.generated.model.PaymentSessionResultRequest
import dev.kretova.paymentplan.generated.model.PaymentSessionResultStatus
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.RecordedPaymentResult
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus

internal fun PaymentSessionResultRequest.toDomain(): PaymentResult = when (status) {
	PaymentSessionResultStatus.SUCCEEDED -> PaymentResult.Succeeded(paymentMethodId.orEmpty())
	PaymentSessionResultStatus.DECLINED -> {
		if (paymentMethodId != null) {
			throw DomainValidationException(
				code = "UNEXPECTED_PAYMENT_METHOD_ID",
				message = "A declined payment must not include a payment method id",
			)
		}
		PaymentResult.Declined
	}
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
