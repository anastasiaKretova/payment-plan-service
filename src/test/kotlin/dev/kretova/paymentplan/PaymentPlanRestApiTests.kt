package dev.kretova.paymentplan

import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.MediaType
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.springframework.test.web.servlet.post
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class PaymentPlanRestApiTests {
	@Autowired
	private lateinit var createOrderService: CreateOrderService

	@Autowired
	private lateinit var mockMvc: MockMvc

	@Autowired
	private lateinit var jdbcTemplate: JdbcTemplate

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
	fun `POST plan activate selects plan and starts first payment`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-rest-activate",
				customerId = "customer-rest-activate",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selectedPlan = created.plans.first()
		val otherPlan = created.plans[1]

		val firstActivation = mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect {
				status { isAccepted() }
				jsonPath("$.planId") { value(selectedPlan.id.value.toString()) }
				jsonPath("$.planStatus") { value("SELECTED") }
				jsonPath("$.payment.transactionId") { isNotEmpty() }
				jsonPath("$.payment.status") { value("PENDING") }
				jsonPath("$.payment.redirectUrl") { isNotEmpty() }
			}
			.andReturn()
		val expectedTransactionId = com.jayway.jsonpath.JsonPath.read<String>(
			firstActivation.response.contentAsString,
			"$.payment.transactionId",
		)

		mockMvc.get("/plans/${selectedPlan.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.status") { value("SELECTED") }
				jsonPath("$.installments[0].status") { value("SCHEDULED") }
				jsonPath("$.installments[1].status") { value("SCHEDULED") }
			}
		kotlin.test.assertEquals(
			1,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM payment_sessions WHERE installment_id = ?",
				Int::class.java,
				selectedPlan.installments.first().id.value,
			),
		)

		mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect {
				status { isAccepted() }
				jsonPath("$.payment.transactionId") { value(expectedTransactionId) }
			}
		assertFailsWith<DataIntegrityViolationException> {
			jdbcTemplate.update(
				"""
				INSERT INTO payment_sessions (id, installment_id, status, created_at)
				VALUES (?, ?, 'CREATED', NOW())
				""".trimIndent(),
				UUID.randomUUID(),
				selectedPlan.installments.first().id.value,
			)
		}

		mockMvc.post("/internal/payment-sessions/result") {
			header("X-Payment-Callback-Token", "local-callback-token")
			contentType = MediaType.APPLICATION_JSON
			content = """{"transactionId":"$expectedTransactionId","status":"DECLINED"}"""
		}.andExpect {
			status { isOk() }
			jsonPath("$.status") { value("DECLINED") }
		}
		val retryActivation = mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect {
				status { isAccepted() }
				jsonPath("$.planStatus") { value("SELECTED") }
			}
			.andReturn()
		val retryTransactionId = com.jayway.jsonpath.JsonPath.read<String>(
			retryActivation.response.contentAsString,
			"$.payment.transactionId",
		)
		assertNotEquals(expectedTransactionId, retryTransactionId)
		kotlin.test.assertEquals(
			2,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM payment_sessions WHERE installment_id = ?",
				Int::class.java,
				selectedPlan.installments.first().id.value,
			),
		)

		mockMvc.post("/plans/${otherPlan.id.value}/activate")
			.andExpect {
				status { isConflict() }
				jsonPath("$.code") { value("PAYMENT_PLAN_ALREADY_SELECTED") }
			}
	}

	@Test
	fun `activation retry after deadline reuses payment session started before deadline`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-late-activation-retry",
				customerId = "customer-late-activation-retry",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selectedPlan = created.plans.first()
		val firstActivation = mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect { status { isAccepted() } }
			.andReturn()
		val transactionId = com.jayway.jsonpath.JsonPath.read<String>(
			firstActivation.response.contentAsString,
			"$.payment.transactionId",
		)
		jdbcTemplate.update(
			"UPDATE orders SET created_at = NOW() - INTERVAL '31 minutes' WHERE id = ?",
			created.order.id.value,
		)

		mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect {
				status { isAccepted() }
				jsonPath("$.payment.transactionId") { value(transactionId) }
			}
		kotlin.test.assertEquals(
			1,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM payment_sessions WHERE installment_id = ?",
				Int::class.java,
				selectedPlan.installments.first().id.value,
			),
		)
	}

	@Test
	fun `successful callback approves order activates selected plan and rejects siblings`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-callback-success",
				customerId = "customer-callback-success",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selectedPlan = created.plans.first()
		val activation = mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect { status { isAccepted() } }
			.andReturn()
		val transactionId = com.jayway.jsonpath.JsonPath.read<String>(
			activation.response.contentAsString,
			"$.payment.transactionId",
		)

		mockMvc.post("/internal/payment-sessions/result") {
			header("X-Payment-Callback-Token", "wrong-token")
			contentType = MediaType.APPLICATION_JSON
			content = """{"transactionId":"$transactionId","status":"SUCCEEDED","paymentMethodId":"payment-method-42"}"""
		}.andExpect {
			status { isUnauthorized() }
			jsonPath("$.code") { value("INVALID_PAYMENT_CALLBACK_TOKEN") }
		}

		mockMvc.post("/internal/payment-sessions/result") {
			header("X-Payment-Callback-Token", "local-callback-token")
			contentType = MediaType.APPLICATION_JSON
			content = """{"transactionId":"$transactionId","status":"SUCCEEDED"}"""
		}.andExpect {
			status { isBadRequest() }
			jsonPath("$.code") { value("INVALID_PAYMENT_METHOD_ID") }
		}
		kotlin.test.assertEquals(
			"NEW",
			jdbcTemplate.queryForObject("SELECT status FROM orders WHERE id = ?", String::class.java, created.order.id.value),
		)

		repeat(2) {
			mockMvc.post("/internal/payment-sessions/result") {
				header("X-Payment-Callback-Token", "local-callback-token")
				contentType = MediaType.APPLICATION_JSON
				content = """{"transactionId":"$transactionId","status":"SUCCEEDED","paymentMethodId":"payment-method-42"}"""
			}.andExpect {
				status { isOk() }
				jsonPath("$.transactionId") { value(transactionId) }
				jsonPath("$.status") { value("SUCCEEDED") }
			}
		}

		mockMvc.post("/internal/payment-sessions/result") {
			header("X-Payment-Callback-Token", "local-callback-token")
			contentType = MediaType.APPLICATION_JSON
			content = """{"transactionId":"$transactionId","status":"SUCCEEDED","paymentMethodId":"another-method"}"""
		}.andExpect {
			status { isConflict() }
			jsonPath("$.code") { value("PAYMENT_METHOD_ID_CONFLICT") }
		}
		kotlin.test.assertEquals(
			"payment-method-42",
			jdbcTemplate.queryForObject(
				"SELECT payment_method_id FROM payment_plans WHERE id = ?",
				String::class.java,
				selectedPlan.id.value,
			),
		)

		mockMvc.get("/orders/${created.order.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.status") { value("APPROVED") }
			}
		mockMvc.get("/plans/${selectedPlan.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.status") { value("ACTIVE") }
				jsonPath("$.installments[0].status") { value("PAID") }
			}
		created.plans.drop(1).forEach { sibling ->
			mockMvc.get("/plans/${sibling.id.value}")
				.andExpect {
					status { isOk() }
					jsonPath("$.status") { value("REJECTED") }
				}
		}
	}

	@Test
	fun `declined callback after offer deadline expires order`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-callback-expired",
				customerId = "customer-callback-expired",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selectedPlan = created.plans.first()
		val activation = mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect { status { isAccepted() } }
			.andReturn()
		val transactionId = com.jayway.jsonpath.JsonPath.read<String>(
			activation.response.contentAsString,
			"$.payment.transactionId",
		)
		jdbcTemplate.update(
			"UPDATE orders SET created_at = NOW() - INTERVAL '31 minutes' WHERE id = ?",
			created.order.id.value,
		)

		mockMvc.post("/internal/payment-sessions/result") {
			header("X-Payment-Callback-Token", "local-callback-token")
			contentType = MediaType.APPLICATION_JSON
			content = """{"transactionId":"$transactionId","status":"DECLINED"}"""
		}.andExpect {
			status { isOk() }
			jsonPath("$.status") { value("DECLINED") }
		}

		mockMvc.get("/orders/${created.order.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.status") { value("EXPIRED") }
			}
		mockMvc.get("/plans/${selectedPlan.id.value}")
			.andExpect {
				status { isOk() }
				jsonPath("$.status") { value("SELECTED") }
				jsonPath("$.installments[0].status") { value("SCHEDULED") }
			}
	}

	@Test
	fun `database rejects a second selected plan for the same order`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-index-check",
				customerId = "customer-index-check",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selectedPlan = created.plans.first()
		val otherPlan = created.plans[1]
		mockMvc.post("/plans/${selectedPlan.id.value}/activate")
			.andExpect { status { isAccepted() } }

		assertFailsWith<DataIntegrityViolationException> {
			jdbcTemplate.update(
				"UPDATE payment_plans SET status = 'SELECTED' WHERE id = ?",
				otherPlan.id.value,
			)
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
	fun `REST accepts near-limit amount and rejects minor-unit overflow`() {
		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-near-limit",
				  "customerId": "customer-near-limit",
				  "money": {"amount": 92233720368547758.0, "currency": "RUB"}
				}
			""".trimIndent()
		}.andExpect {
			status { isCreated() }
		}

		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-overflow",
				  "customerId": "customer-overflow",
				  "money": {"amount": 92233720368547758.08, "currency": "RUB"}
				}
			""".trimIndent()
		}.andExpect {
			status { isBadRequest() }
			jsonPath("$.code") { value("AMOUNT_TOO_LARGE") }
		}
		assertEquals(
			0,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM orders WHERE external_id = 'shop-order-overflow'",
				Int::class.java,
			),
		)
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
	fun `REST rejects a NUL in either order identifier before persistence`() {
		val invalid = "id\\u0000test"
		for ((externalId, customerId) in listOf(invalid to "customer", "shop" to invalid)) {
			mockMvc.post("/orders/create") {
				contentType = MediaType.APPLICATION_JSON
				content = """
					{"externalId":"$externalId","customerId":"$customerId","money":{"amount":100,"currency":"RUB"}}
				""".trimIndent()
			}.andExpect {
				status { isBadRequest() }
				jsonPath("$.code") { value("VALIDATION_ERROR") }
				jsonPath("$.message") { isNotEmpty() }
			}
		}
	}

	@Test
	fun `missing empty and incorrect callback tokens return the same unauthorized error`() {
		for (token in listOf(null, "", "wrong-token")) {
			mockMvc.post("/internal/payment-sessions/result") {
				if (token != null) header("X-Payment-Callback-Token", token)
				contentType = MediaType.APPLICATION_JSON
				content = """{"transactionId":"tx-42","status":"DECLINED"}"""
			}.andExpect {
				status { isUnauthorized() }
				jsonPath("$.code") { value("INVALID_PAYMENT_CALLBACK_TOKEN") }
				jsonPath("$.message") { value("Payment callback token is invalid") }
				jsonPath("$.timestamp") { isNotEmpty() }
			}
		}
	}

	@Test
	fun `callback rejects invalid identifiers before transaction lookup`() {
		val tooLong = "x".repeat(256)
		for (body in listOf(
			"""{"transactionId":"$tooLong","status":"DECLINED"}""",
			"""{"transactionId":"tx\u0000id","status":"DECLINED"}""",
			"""{"transactionId":"tx","status":"SUCCEEDED","paymentMethodId":"card\u0000id"}""",
		)) {
			mockMvc.post("/internal/payment-sessions/result") {
				header("X-Payment-Callback-Token", "local-callback-token")
				contentType = MediaType.APPLICATION_JSON
				content = body
			}.andExpect {
				status { isBadRequest() }
				jsonPath("$.code") { value("VALIDATION_ERROR") }
			}
		}
	}

	@Test
	fun `REST rejects customer id longer than database column`() {
		val validCustomerId = "c".repeat(255)
		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-customer-id-255",
				  "customerId": "$validCustomerId",
				  "money": {"amount": 100.00, "currency": "RUB"}
				}
			""".trimIndent()
		}.andExpect {
			status { isCreated() }
			jsonPath("$.order.customerId") { value(validCustomerId) }
		}

		mockMvc.post("/orders/create") {
			contentType = MediaType.APPLICATION_JSON
			content = """
				{
				  "externalId": "shop-order-customer-id-256",
				  "customerId": "${"c".repeat(256)}",
				  "money": {"amount": 100.00, "currency": "RUB"}
				}
			""".trimIndent()
		}.andExpect {
			status { isBadRequest() }
			jsonPath("$.code") { value("VALIDATION_ERROR") }
		}
		assertEquals(
			0,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM orders WHERE external_id = 'shop-order-customer-id-256'",
				Int::class.java,
			),
		)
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
