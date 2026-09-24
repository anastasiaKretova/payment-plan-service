package dev.kretova.paymentplan.plan.api

import dev.kretova.paymentplan.generated.api.InternalApi
import dev.kretova.paymentplan.generated.model.PaymentSessionResultRequest
import dev.kretova.paymentplan.generated.model.PaymentSessionResultResponse
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import org.springframework.web.bind.annotation.RestController

@RestController
class PaymentSessionResultController(
	private val recordPaymentSessionResultService: RecordPaymentSessionResultService,
) : InternalApi {
	override fun recordPaymentSessionResult(
		xPaymentCallbackToken: String,
		paymentSessionResultRequest: PaymentSessionResultRequest,
	): PaymentSessionResultResponse = recordPaymentSessionResultService.execute(
		token = xPaymentCallbackToken,
		transactionId = paymentSessionResultRequest.transactionId,
		result = paymentSessionResultRequest.status.toDomain(),
	).toApiResponse()
}
