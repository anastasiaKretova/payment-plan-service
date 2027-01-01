package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.common.error.ExternalServiceException
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import com.fasterxml.jackson.annotation.JsonInclude
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.http.client.JdkClientHttpRequestFactory
import org.springframework.stereotype.Component
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.client.ResourceAccessException
import java.math.BigDecimal
import java.net.URI
import java.net.http.HttpClient
import java.time.Duration
import java.util.UUID

@Component
@ConditionalOnProperty(prefix = "payment.service", name = ["mode"], havingValue = "http")
class HttpPaymentSessionGateway private constructor(
	private val restClient: RestClient,
	private val startRetries: Int,
) : PaymentSessionGateway {
	@Autowired
	constructor(
		restClientBuilder: RestClient.Builder,
		@Value("\${payment.service.base-url}") baseUrl: String,
		@Value("\${payment.service.request-timeout}") requestTimeout: Duration,
		@Value("\${payment.service.start-retries}") startRetries: Int,
	) : this(
		restClient = restClientBuilder
			.baseUrl(baseUrl)
			.requestFactory(createRequestFactory(requestTimeout))
			.build(),
		startRetries = startRetries,
	)

	internal constructor(
		restClientBuilder: RestClient.Builder,
		baseUrl: String,
		startRetries: Int,
	) : this(restClientBuilder.baseUrl(baseUrl).build(), startRetries)

	init {
		require(startRetries >= 0) { "Payment session start retries must not be negative" }
	}

	override fun start(command: StartPaymentSessionCommand): StartedPaymentSession {
		val retryLimit = if (command.paymentMethodId == null) 0 else startRetries
		var retriesUsed = 0
		while (true) {
			try {
				return startOnce(command)
			} catch (exception: ResourceAccessException) {
				if (retriesUsed >= retryLimit) {
					throw unavailable(exception)
				}
				retriesUsed += 1
			} catch (exception: RestClientException) {
				throw unavailable(exception)
			}
		}
	}

	override fun getResult(transactionId: String): PaymentResult? {
		try {
			val response = restClient.get()
				.uri("/payment-sessions/{transactionId}", transactionId)
				.retrieve()
				.body(PaymentSessionStatusHttpResponse::class.java)
				?: throw invalidResponse("Payment service returned an empty response")

			return when (response.status) {
				"PENDING" -> null
				"SUCCEEDED" -> {
					val paymentMethodId = response.paymentMethodId
					if (paymentMethodId == null || !paymentMethodId.isValidProviderId()) {
						throw invalidResponse("Successful payment status is missing a valid payment method id")
					}
					PaymentResult.Succeeded(paymentMethodId)
				}
				"DECLINED" -> PaymentResult.Declined
				else -> throw invalidResponse("Payment service returned unsupported status ${response.status}")
			}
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

	private fun startOnce(command: StartPaymentSessionCommand): StartedPaymentSession {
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
					paymentMethodId = command.paymentMethodId,
				),
			)
			.retrieve()
			.body(PaymentSessionHttpResponse::class.java)
			?: throw invalidResponse("Payment service returned an empty response")

		if (response.status != "PENDING") {
			throw invalidResponse("Payment service returned unsupported status ${response.status}")
		}
		if (!response.transactionId.isValidProviderId()) {
			throw invalidResponse("Payment service returned an invalid transaction id")
		}

		val redirectUrl = if (command.paymentMethodId == null) {
			val value = response.redirectUrl ?: throw invalidResponse("Payment service returned no redirect URL")
			runCatching { URI.create(value) }
				.getOrElse { cause -> throw invalidResponse("Payment service returned an invalid redirect URL", cause) }
				.also { uri ->
					if (!uri.isAbsolute || uri.scheme !in setOf("http", "https")) {
						throw invalidResponse("Payment service returned an invalid redirect URL")
					}
				}
		} else {
			null
		}

		return StartedPaymentSession(response.transactionId, redirectUrl)
	}

	private fun String.isValidProviderId(): Boolean = isNotBlank() && length <= 255 && '\u0000' !in this

	private fun unavailable(cause: RestClientException) = ExternalServiceException(
		code = "PAYMENT_SERVICE_UNAVAILABLE",
		message = "Payment service is unavailable",
		cause = cause,
	)

	private companion object {
		fun createRequestFactory(timeout: Duration): JdkClientHttpRequestFactory {
			val httpClient = HttpClient.newBuilder()
				.connectTimeout(timeout)
				.build()
			return JdkClientHttpRequestFactory(httpClient).apply {
				setReadTimeout(timeout)
			}
		}
	}
}

@JsonInclude(JsonInclude.Include.NON_NULL)
private data class CreatePaymentSessionRequest(
	val orderId: UUID,
	val planId: UUID,
	val installmentId: UUID,
	val customerId: String,
	val amount: BigDecimal,
	val currency: String,
	val paymentMethodId: String?,
)

private data class PaymentSessionHttpResponse(
	val transactionId: String,
	val status: String,
	val redirectUrl: String? = null,
)

private data class PaymentSessionStatusHttpResponse(
	val status: String,
	val paymentMethodId: String? = null,
)
