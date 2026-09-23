package dev.kretova.paymentplan

import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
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

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PaymentPlanRestApiTests {
	@Autowired
	private lateinit var createOrderService: CreateOrderService

	@Autowired
	private lateinit var mockMvc: MockMvc

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `POST orders create accepts shop id and nested money and returns three draft plans`() {
		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-rest-test",
				  "customerId": "customer-rest-test",
				  "money": {
				    "amount": 1200.00,
				    "currency": "RUB"
				  }
				}
			""".trimIndent()
		}.andExpect {
			status { isCreated() }
			jsonPath("$.order.externalId") { value("shop-order-rest-test") }
			jsonPath("$.order.customerId") { value("customer-rest-test") }
			jsonPath("$.order.money.amount") { value(1200.0) }
			jsonPath("$.order.money.currency") { value("RUB") }
			jsonPath("$.order.status") { value("NEW") }
			jsonPath("$.plans.length()") { value(3) }
			jsonPath("$.plans[0].scheduleType") { value("PAY_IN_4_BIWEEKLY") }
			jsonPath("$.plans[0].status") { value("DRAFT") }
		}
	}

	@Test
	fun `REST reads order plan history and full schedule`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-rest-read",
				customerId = "customer-rest-read",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val plan = created.plans.first()

		mockMvc.get("/orders/${created.order.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.id") { value(created.order.id.value.toString()) }
				jsonPath("$.externalId") { value("shop-order-rest-read") }
				jsonPath("$.expiresAt") { exists() }
			}

		mockMvc.get("/orders/${created.order.id.value}/plans")
			.andExpect {
				status { isOk() }
				jsonPath("$.length()") { value(3) }
			}

		mockMvc.get("/plans/${plan.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.id") { value(plan.id.value.toString()) }
				jsonPath("$.installments.length()") { value(plan.scheduleType.installmentCount) }
				jsonPath("$.installments[0].status") { value("SCHEDULED") }
			}
	}

	@Test
	fun `REST returns stable validation error for order below minimum`() {
		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-rest-invalid",
				  "customerId": "customer-rest-invalid",
				  "money": {
				    "amount": 0.99,
				    "currency": "RUB"
				  }
				}
			""".trimIndent()
		}.andExpect {
			status { isBadRequest() }
			jsonPath("$.code") { value("ORDER_AMOUNT_TOO_SMALL") }
		}
	}

	@Test
	fun `REST applies validation generated from OpenAPI schema`() {
		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-rest-validation",
				  "customerId": "",
				  "money": {
				    "amount": 100.00,
				    "currency": "RUB"
				  }
				}
			""".trimIndent()
		}.andExpect {
			status { isBadRequest() }
			jsonPath("$.code") { value("VALIDATION_ERROR") }
		}
	}

	@Test
	fun `REST returns stable error for malformed UUID path parameter`() {
		mockMvc.get("/orders/not-a-uuid")
			.andExpect {
				status { isBadRequest() }
				jsonPath("$.code") { value("INVALID_PATH_PARAMETER") }
			}
	}
}
