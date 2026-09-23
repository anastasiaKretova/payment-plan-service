package dev.kretova.paymentplan

import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.order.application.GetOrderService
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.plan.application.GetPaymentPlanService
import dev.kretova.paymentplan.plan.application.ListOrderPlansService
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import kotlin.test.assertEquals

@SpringBootTest
@Testcontainers
class PaymentPlanServiceApplicationTests {
	@Autowired
	private lateinit var jdbcTemplate: JdbcTemplate

	@Autowired
	private lateinit var createOrderService: CreateOrderService

	@Autowired
	private lateinit var getOrderService: GetOrderService

	@Autowired
	private lateinit var listOrderPlansService: ListOrderPlansService

	@Autowired
	private lateinit var getPaymentPlanService: GetPaymentPlanService

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `context starts with PostgreSQL and applies all Flyway migrations`() {
		val latestMigration = jdbcTemplate.queryForObject(
			"SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank DESC LIMIT 1",
			String::class.java,
		)

		assertEquals("1", latestMigration)
	}

	@Test
	fun `creates and reads order through PostgreSQL adapter`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-integration-test",
				customerId = "customer-integration-test",
				amount = BigDecimal("1200.00"),
				currency = "RUB",
			),
		)

		val loaded = getOrderService.execute(created.order.id)
		val plans = listOrderPlansService.execute(created.order.id)
		val loadedPlan = getPaymentPlanService.execute(plans.first().id)

		assertEquals(created.order.id, loaded.id)
		assertEquals("shop-order-integration-test", loaded.externalId.value)
		assertEquals("customer-integration-test", loaded.customerId.value)
		assertEquals(BigDecimal("1200.00"), loaded.money.amount)
		assertEquals(OrderStatus.NEW, loaded.status)
		assertEquals(created.order.createdAt, loaded.createdAt)
		assertEquals(created.order.expiresAt, loaded.expiresAt)
		assertEquals(3, plans.size)
		assertEquals(plans.first().id, loadedPlan.id)
		assertEquals(plans.first().scheduleType.installmentCount, loadedPlan.installments.size)
	}

}
