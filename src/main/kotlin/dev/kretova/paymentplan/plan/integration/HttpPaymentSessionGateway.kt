package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.common.error.ExternalServiceException
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.math.BigDecimal
import java.net.URI
import java.util.UUID

@Component
@ConditionalOnProperty(prefix = "payment.service", name = ["mode"], havingValue = "http")
class HttpPaymentSessionGateway(
	restClientBuilder: RestClient.Builder,
	@Value("\${payment.service.base-url}") baseUrl: String,
) : PaymentSessionGateway {
	private val restClient = restClientBuilder.baseUrl(baseUrl).build()

	override fun start(command: StartPaymentSessionCommand): StartedPaymentSession {
		try {
			val response = restClient.post()
				.uri("/payment-sessions")
				.header("Idempotency-Key", command.sessionId.value.toString())
				.body(
					CreatePaymentSessionRequest(
						orderId = command.orderId.value,
						planId = command.planId.value,
						installmentId = command.installmentId.value,
						customerId = command.customerId.value,
						amount = command.money.amount,
						currency = command.money.currencyCode,
					),
				)
				.retrieve()
				.body(PaymentSessionHttpResponse::class.java)
				?: throw invalidResponse("Payment service returned an empty response")

			if (response.status != "PENDING") {
				throw invalidResponse("Payment service returned unsupported status ${response.status}")
			}
			if (response.transactionId.isBlank()) {
				throw invalidResponse("Payment service returned an empty transaction id")
			}

			val redirectUrl = runCatching { URI.create(response.redirectUrl) }
				.getOrElse { cause -> throw invalidResponse("Payment service returned an invalid redirect URL", cause) }
			if (!redirectUrl.isAbsolute || redirectUrl.scheme !in setOf("http", "https")) {
				throw invalidResponse("Payment service returned an invalid redirect URL")
			}

			return StartedPaymentSession(response.transactionId, redirectUrl)
		} catch (exception: RestClientException) {
			throw ExternalServiceException(
				code = "PAYMENT_SERVICE_UNAVAILABLE",
				message = "Payment service is unavailable",
				cause = exception,
			)
		}
	}

	private fun invalidResponse(message: String, cause: Throwable? = null) = ExternalServiceException(
		code = "INVALID_PAYMENT_SERVICE_RESPONSE",
		message = message,
		cause = cause,
	)
}

private data class CreatePaymentSessionRequest(
	val orderId: UUID,
	val planId: UUID,
	val installmentId: UUID,
	val customerId: String,
	val amount: BigDecimal,
	val currency: String,
)

private data class PaymentSessionHttpResponse(
	val transactionId: String,
	val status: String,
	val redirectUrl: String,
)
