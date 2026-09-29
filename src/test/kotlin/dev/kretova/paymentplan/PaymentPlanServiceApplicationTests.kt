package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.order.application.ExpireOrdersService
import dev.kretova.paymentplan.order.application.GetOrderService
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.application.GetPaymentPlanService
import dev.kretova.paymentplan.plan.application.ListOrderPlansService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.ReconcilePaymentSessionsService
import dev.kretova.paymentplan.plan.application.SelectPaymentPlanService
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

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
	private lateinit var expireOrdersService: ExpireOrdersService

	@Autowired
	private lateinit var listOrderPlansService: ListOrderPlansService

	@Autowired
	private lateinit var getPaymentPlanService: GetPaymentPlanService

	@Autowired
	private lateinit var activatePaymentPlanService: ActivatePaymentPlanService

	@Autowired
	private lateinit var recordPaymentSessionResultService: RecordPaymentSessionResultService

	@Autowired
	private lateinit var selectPaymentPlanService: SelectPaymentPlanService

	@Autowired
	private lateinit var reconcilePaymentSessionsService: ReconcilePaymentSessionsService

	@Autowired
	private lateinit var orderRepository: OrderRepository

	@Autowired
	private lateinit var paymentPlanRepository: PaymentPlanRepository

	@Autowired
	private lateinit var paymentSessionRepository: PaymentSessionRepository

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

		assertEquals("2", latestMigration)
	}

	@Test
	fun `nullable lookups stay distinct from required internal lookups`() {
		val missingOrderId = OrderId.new()
		assertNull(orderRepository.findById(missingOrderId))
		assertFailsWith<DomainNotFoundException> { orderRepository.getById(missingOrderId) }
		assertFailsWith<NoSuchElementException> { orderRepository.requireById(missingOrderId) }
		assertFailsWith<DomainNotFoundException> { paymentPlanRepository.getOrderIdByPlanId(PaymentPlanId.new()) }
		assertFailsWith<NoSuchElementException> { paymentPlanRepository.requireByInstallmentId(InstallmentId.new()) }
		assertFailsWith<DomainNotFoundException> { paymentSessionRepository.getByExternalTransactionId("missing") }
		assertFailsWith<NoSuchElementException> { paymentSessionRepository.requireById(PaymentSessionId.new()) }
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
		assertEquals(
			created.order.expiresAt,
			jdbcTemplate.queryForObject(
				"SELECT execute_at FROM order_expiration_tasks WHERE order_id = ?",
				Instant::class.java,
				created.order.id.value,
			),
		)
		assertEquals(3, plans.size)
		assertEquals(plans.first().id, loadedPlan.id)
		assertEquals(plans.first().scheduleType.installmentCount, loadedPlan.installments.size)
	}

	@Test
	fun `expires due order without an in-progress payment`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-expiry",
				customerId = "customer-expiry",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		makeExpirationDue(created.order.id.value)

		expireOrdersService.execute(batchSize = 100)

		assertEquals(OrderStatus.EXPIRED, getOrderService.execute(created.order.id).status)
		assertEquals(0, expirationTaskCount(created.order.id.value))
	}

	@Test
	fun `hands due order to in-progress payment and consumes expiration task once`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-expiry-handoff",
				customerId = "customer-expiry-handoff",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val activation = activatePaymentPlanService.execute(created.plans.first().id)
		makeExpirationDue(created.order.id.value)

		expireOrdersService.execute(batchSize = 100)

		assertEquals(OrderStatus.NEW, getOrderService.execute(created.order.id).status)
		assertEquals(0, expirationTaskCount(created.order.id.value))

		recordPaymentSessionResultService.execute(
			token = "local-callback-token",
			transactionId = activation.transactionId,
			result = PaymentResult.Succeeded("payment-method-integration"),
		)

		assertEquals(OrderStatus.APPROVED, getOrderService.execute(created.order.id).status)
		assertEquals("payment-method-integration", paymentPlanRepository.getById(created.plans.first().id).paymentMethodId)
	}

	@Test
	fun `reconciliation restarts old created session and checks pending session`() {
		val created = createOrderService.execute(
			CreateOrderCommand(
				externalId = "shop-order-reconciliation",
				customerId = "customer-reconciliation",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)
		val selected = selectPaymentPlanService.execute(created.plans.first().id)
		makeSessionOldEnoughForReconciliation(selected.session.id.value)

		reconcilePaymentSessionsService.execute(batchSize = 100)

		assertEquals(
			PaymentSessionStatus.PENDING.name,
			jdbcTemplate.queryForObject(
				"SELECT status FROM payment_sessions WHERE id = ?",
				String::class.java,
				selected.session.id.value,
			),
		)

		reconcilePaymentSessionsService.execute(batchSize = 100)

		assertEquals(
			PaymentSessionStatus.PENDING.name,
			jdbcTemplate.queryForObject(
				"SELECT status FROM payment_sessions WHERE id = ?",
				String::class.java,
				selected.session.id.value,
			),
		)
	}

	@Test
	fun `reconciliation advances past pending sessions when a batch is full`() {
		val sessionIds = (1..3).map { number ->
			val created = createOrderService.execute(
				CreateOrderCommand(
					externalId = "shop-order-reconciliation-page-$number",
					customerId = "customer-reconciliation-page-$number",
					amount = BigDecimal("100.00"),
					currency = "RUB",
				),
			)
			val selected = selectPaymentPlanService.execute(created.plans.first().id)
			jdbcTemplate.update(
				"UPDATE payment_sessions SET created_at = NOW() - INTERVAL '3 hours' WHERE id = ?",
				selected.session.id.value,
			)
			selected.session.id.value
		}

		repeat(3) { reconcilePaymentSessionsService.execute(batchSize = 1) }

		assertEquals(
			3,
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM payment_sessions WHERE id IN (?, ?, ?) AND status = 'PENDING'",
				Int::class.java,
				*sessionIds.toTypedArray(),
			),
		)
	}

	private fun makeExpirationDue(orderId: java.util.UUID) {
		jdbcTemplate.update(
			"UPDATE orders SET created_at = NOW() - INTERVAL '31 minutes' WHERE id = ?",
			orderId,
		)
		jdbcTemplate.update(
			"UPDATE order_expiration_tasks SET execute_at = NOW() - INTERVAL '1 minute' WHERE order_id = ?",
			orderId,
		)
	}

	private fun expirationTaskCount(orderId: java.util.UUID): Int =
		requireNotNull(
			jdbcTemplate.queryForObject(
				"SELECT COUNT(*) FROM order_expiration_tasks WHERE order_id = ?",
				Int::class.java,
				orderId,
			),
		)

	private fun makeSessionOldEnoughForReconciliation(sessionId: java.util.UUID) {
		jdbcTemplate.update(
			"UPDATE payment_sessions SET created_at = NOW() - INTERVAL '1 minute' WHERE id = ?",
			sessionId,
		)
	}

}
