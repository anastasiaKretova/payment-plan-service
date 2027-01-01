package dev.kretova.paymentplan

import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.hibernate.SessionEventListener
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals

@SpringBootTest(properties = [
	"spring.jpa.properties.hibernate.session.events.auto=dev.kretova.paymentplan.PlanReadListener",
])
@AutoConfigureMockMvc
@Testcontainers
class PaymentPlanReadTests {
	@Autowired private lateinit var createOrder: CreateOrderService
	@Autowired private lateinit var activate: ActivatePaymentPlanService
	@Autowired private lateinit var plans: PaymentPlanRepository
	@Autowired private lateinit var mockMvc: MockMvc

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `one plan and all order plans each load ordered installments in one statement`() {
		val created = order("schedules")
		val expected = created.plans.map { plan -> plan.installments.map { it.id } }

		val single = readInOneStatement { plans.getById(created.plans.first().id) }
		assertEquals(expected.first(), single.installments.map { it.id })
		val byInstallment = readInOneStatement { plans.requireByInstallmentId(expected.last().last()) }
		assertEquals(expected.last(), byInstallment.installments.map { it.id })
		val all = readInOneStatement { plans.findAllByOrderId(created.order.id) }
		assertEquals(expected, all.map { plan -> plan.installments.map { it.id } })
	}

	@Test
	fun `GET keeps its original snapshot when a callback commits after the first query`() {
		val planId = order("callback").plans.first().id
		val transactionId = activate.execute(planId).transactionId
		val path = "/plans/${planId.value}"

		// Commit on another connection after PostgreSQL has executed the GET's first SELECT.
		PlanReadListener.afterStatement.set {
			PlanReadListener.afterStatement.remove()
			CompletableFuture.runAsync {
				mockMvc.post("/internal/payment-sessions/result") {
					header("X-Payment-Callback-Token", "local-callback-token")
					contentType = MediaType.APPLICATION_JSON
					content = """{"transactionId":"$transactionId","status":"SUCCEEDED","paymentMethodId":"card-1"}"""
				}.andExpect { status { isOk() } }
			}.get(10, TimeUnit.SECONDS)
		}
		try {
			mockMvc.get(path).andExpect {
				status { isOk() }
				jsonPath("$.status") { value("SELECTED") }
				jsonPath("$.installments[0].status") { value("SCHEDULED") }
			}
		} finally {
			PlanReadListener.afterStatement.remove()
		}
		mockMvc.get(path).andExpect {
			status { isOk() }
			jsonPath("$.status") { value("ACTIVE") }
			jsonPath("$.installments[0].status") { value("PAID") }
		}
	}

	private fun order(id: String) = createOrder.execute(
		CreateOrderCommand(id, "customer", BigDecimal("100.00"), "RUB"),
	)

	private fun <T> readInOneStatement(read: () -> T): T {
		var count = 0
		PlanReadListener.afterStatement.set { count++ }
		try {
			return read().also { assertEquals(1, count) }
		} finally {
			PlanReadListener.afterStatement.remove()
		}
	}
}

class PlanReadListener : SessionEventListener {
	override fun jdbcExecuteStatementEnd() {
		afterStatement.get()?.invoke()
	}

	companion object {
		val afterStatement = ThreadLocal<() -> Unit>()
	}
}
