package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals

class HttpPaymentSessionGatewayTest {
	@Test
	fun `starts idempotent payment session with neighboring service`() {
		val installmentId = InstallmentId.new()
		val sessionId = PaymentSessionId.new()
		val restClientBuilder = RestClient.builder()
		val server = MockRestServiceServer.bindTo(restClientBuilder).build()
		val gateway = HttpPaymentSessionGateway(restClientBuilder, "http://payments.test")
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
}
