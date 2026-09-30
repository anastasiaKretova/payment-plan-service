package dev.kretova.paymentplan

import com.jayway.jsonpath.JsonPath
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import dev.kretova.paymentplan.plan.integration.StubPaymentSessionGateway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.util.UUID

@SpringBootTest(properties = ["payment.reconciliation.scheduler-initial-delay=PT1H"])
@AutoConfigureMockMvc
@Testcontainers
@Import(CallbackDuringActivationGatewayConfiguration::class)
class PaymentPlanActivationResponseTests {
	@Autowired private lateinit var createOrderService: CreateOrderService
	@Autowired private lateinit var mockMvc: MockMvc
	@Autowired private lateinit var gateway: CallbackDuringActivationGateway

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `activation response reports succeeded when callback wins the retry race`() {
		val (planId, transactionId) = activateFirstPayment("success")
		gateway.callbackOnNextStart = PaymentResult.Succeeded("card-activation-response")

		mockMvc.post("/plans/$planId/activate").andExpect {
			status { isAccepted() }
			jsonPath("$.planStatus") { value("ACTIVE") }
			jsonPath("$.payment.transactionId") { value(transactionId) }
			jsonPath("$.payment.status") { value("SUCCEEDED") }
		}
	}

	@Test
	fun `activation response reports declined when callback wins the retry race`() {
		val (planId, transactionId) = activateFirstPayment("decline")
		gateway.callbackOnNextStart = PaymentResult.Declined

		mockMvc.post("/plans/$planId/activate").andExpect {
			status { isAccepted() }
			jsonPath("$.planStatus") { value("SELECTED") }
			jsonPath("$.payment.transactionId") { value(transactionId) }
			jsonPath("$.payment.status") { value("DECLINED") }
		}
	}

	private fun activateFirstPayment(suffix: String): Pair<UUID, String> {
		val order = createOrderService.execute(
			CreateOrderCommand("shop-order-activation-response-$suffix", "customer-$suffix", BigDecimal("100.00"), "RUB"),
		)
		val planId = order.plans.first().id.value
		val response = mockMvc.post("/plans/$planId/activate").andExpect {
			status { isAccepted() }
			jsonPath("$.payment.status") { value("PENDING") }
		}.andReturn()
		return planId to JsonPath.read<String>(response.response.contentAsString, "$.payment.transactionId")
	}
}

class CallbackDuringActivationGateway(
	private val recordPaymentSessionResultService: RecordPaymentSessionResultService,
) : PaymentSessionGateway {
	private val delegate = StubPaymentSessionGateway()
	var callbackOnNextStart: PaymentResult? = null

	override fun start(command: StartPaymentSessionCommand): StartedPaymentSession = delegate.start(command).also { started ->
		callbackOnNextStart?.let { result ->
			callbackOnNextStart = null
			recordPaymentSessionResultService.execute("local-callback-token", started.transactionId, result)
		}
	}

	override fun getResult(transactionId: String): PaymentResult? = delegate.getResult(transactionId)
}

@TestConfiguration(proxyBeanMethods = false)
class CallbackDuringActivationGatewayConfiguration {
	@Bean
	@Primary
	fun callbackDuringActivationGateway(
		recordPaymentSessionResultService: RecordPaymentSessionResultService,
	): CallbackDuringActivationGateway = CallbackDuringActivationGateway(recordPaymentSessionResultService)
}
