package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.common.error.ExternalServiceException
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.test.web.client.response.MockRestResponseCreators.withException
import org.springframework.web.client.RestClient
import java.io.IOException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class HttpPaymentSessionGatewayTest {
	@Test
	fun `starts idempotent payment session with neighboring service`() {
		val installmentId = InstallmentId.new()
		val sessionId = PaymentSessionId.new()
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header("Idempotency-Key", sessionId.value.toString()))
			.andRespond(
				withSuccess(
					"""
					{
					  "transactionId": "transaction-42",
					  "status": "PENDING",
					  "redirectUrl": "https://payments.test/checkout/transaction-42"
					}
					""".trimIndent(),
					MediaType.APPLICATION_JSON,
				),
			)

		val session = gateway.start(
			StartPaymentSessionCommand(
				sessionId = sessionId,
				orderId = OrderId.new(),
				planId = PaymentPlanId.new(),
				installmentId = installmentId,
				customerId = CustomerId("customer-42"),
				money = Money.of(BigDecimal("25.00"), "RUB"),
			),
		)

		assertEquals("transaction-42", session.transactionId)
		assertEquals("https://payments.test/checkout/transaction-42", session.redirectUrl.toString())
		server.verify()
	}

	@Test
	fun `rejects NUL in payment method returned during reconciliation`() {
		val builder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(builder).build()
		val gateway = HttpPaymentSessionGateway(builder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions/tx"))
			.andRespond(withSuccess("""{"status":"SUCCEEDED","paymentMethodId":"card\u0000id"}""", MediaType.APPLICATION_JSON))

		val error = assertFailsWith<ExternalServiceException> { gateway.getResult("tx") }
		assertEquals("INVALID_PAYMENT_SERVICE_RESPONSE", error.code)
		server.verify()
	}

	@Test
	fun `reads terminal payment result from neighboring service`() {
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions/transaction-42"))
			.andExpect(method(HttpMethod.GET))
			.andRespond(
				withSuccess(
					"""{"status":"SUCCEEDED","paymentMethodId":"payment-method-42"}""",
					MediaType.APPLICATION_JSON,
				),
			)

		assertEquals(PaymentResult.Succeeded("payment-method-42"), gateway.getResult("transaction-42"))
		server.verify()
	}

	@Test
	fun `starts automatic collection with saved payment method and no redirect`() {
		val sessionId = PaymentSessionId.new()
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions"))
			.andExpect(method(HttpMethod.POST))
			.andExpect(header("Idempotency-Key", sessionId.value.toString()))
			.andExpect(content().json("""{"paymentMethodId":"payment-method-42"}"""))
			.andRespond(
				withSuccess(
					"""{"transactionId":"automatic-42","status":"PENDING"}""",
					MediaType.APPLICATION_JSON,
				),
			)

		val started = gateway.start(
			StartPaymentSessionCommand(
				sessionId = sessionId,
				orderId = OrderId.new(),
				planId = PaymentPlanId.new(),
				installmentId = InstallmentId.new(),
				customerId = CustomerId("customer-42"),
				money = Money.of(BigDecimal("25.00"), "RUB"),
				paymentMethodId = "payment-method-42",
			),
		)
		assertEquals("automatic-42", started.transactionId)
		assertNull(started.redirectUrl)
		server.verify()
	}

	@Test
	fun `does not accept success status without payment method id`() {
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions/transaction-42"))
			.andExpect(method(HttpMethod.GET))
			.andRespond(withSuccess("""{"status":"SUCCEEDED"}""", MediaType.APPLICATION_JSON))

		val error = assertFailsWith<ExternalServiceException> { gateway.getResult("transaction-42") }
		assertEquals("INVALID_PAYMENT_SERVICE_RESPONSE", error.code)
		server.verify()
	}

	@Test
	fun `first payment transport failure waits for a manual retry`() {
		val builder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(builder).build()
		val gateway = HttpPaymentSessionGateway(builder, "http://payments.test", startRetries = 1)
		server.expect(requestTo("http://payments.test/payment-sessions"))
			.andRespond(withException(IOException("response timeout")))

		val error = assertFailsWith<ExternalServiceException> {
			gateway.start(
				StartPaymentSessionCommand(
					sessionId = PaymentSessionId.new(),
					orderId = OrderId.new(),
					planId = PaymentPlanId.new(),
					installmentId = InstallmentId.new(),
					customerId = CustomerId("customer-timeout"),
					money = Money.of(BigDecimal("25.00"), "RUB"),
				),
			)
		}
		assertEquals("PAYMENT_SERVICE_UNAVAILABLE", error.code)
		server.verify()
	}

	@Test
	fun `retries automatic payment once with the same idempotency key after transport failure`() {
		val sessionId = PaymentSessionId.new()
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test", startRetries = 1)
		repeat(2) {
			server.expect(requestTo("http://payments.test/payment-sessions"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("Idempotency-Key", sessionId.value.toString()))
				.andRespond(
					if (it == 0) {
						withException(IOException("response timeout"))
					} else {
						withSuccess(
							"""
							{
							  "transactionId": "transaction-retried",
							  "status": "PENDING",
							  "redirectUrl": "https://payments.test/checkout/transaction-retried"
							}
							""".trimIndent(),
							MediaType.APPLICATION_JSON,
						)
					},
				)
		}

		val result = gateway.start(
			StartPaymentSessionCommand(
				sessionId = sessionId,
				orderId = OrderId.new(),
				planId = PaymentPlanId.new(),
				installmentId = InstallmentId.new(),
				customerId = CustomerId("customer-retry"),
				money = Money.of(BigDecimal("25.00"), "RUB"),
				paymentMethodId = "card-retry",
			),
		)

		assertEquals("transaction-retried", result.transactionId)
		server.verify()
	}
}
