package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.error.DomainConflictException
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
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionService
import dev.kretova.paymentplan.plan.application.ReconcilePaymentSessionsService
import dev.kretova.paymentplan.plan.application.SelectPaymentPlanService
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.integration.StubPaymentSessionGateway
import jakarta.persistence.EntityManager
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.core.io.ClassPathResource
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator
import org.springframework.transaction.annotation.Transactional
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
	private lateinit var recordPaymentSessionService: RecordPaymentSessionService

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

		assertEquals("3", latestMigration)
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
	fun `successful callback during repeated activation does not fail recording the same session`() {
		val created = createOrderService.execute(
			CreateOrderCommand("shop-order-activation-race", "customer-activation-race", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val first = activatePaymentPlanService.execute(planId)
		val stub = StubPaymentSessionGateway()
		val gateway = object : PaymentSessionGateway {
			override fun start(command: StartPaymentSessionCommand): StartedPaymentSession = stub.start(command).also { started ->
				assertEquals(first.transactionId, started.transactionId)
				recordPaymentSessionResultService.execute(
					"local-callback-token",
					started.transactionId,
					PaymentResult.Succeeded("payment-method-activation-race"),
				)
			}

			override fun getResult(transactionId: String): PaymentResult? = stub.getResult(transactionId)
		}

		val repeated = ActivatePaymentPlanService(
			selectPaymentPlanService,
			recordPaymentSessionService,
			gateway,
		).execute(planId)

		assertEquals(first.transactionId, repeated.transactionId)
		assertEquals(PaymentPlanStatus.ACTIVE, repeated.planStatus)
		assertEquals(PaymentSessionStatus.SUCCEEDED, repeated.paymentStatus)
		assertEquals(OrderStatus.APPROVED, getOrderService.execute(created.order.id).status)
		assertEquals(
			PaymentSessionStatus.SUCCEEDED,
			paymentSessionRepository.getByExternalTransactionId(first.transactionId).status,
		)
	}

	@Test
	@Transactional
	fun `V3 restores a consumed expiry task for a stalled first payment at its original deadline`(
		@Autowired entityManager: EntityManager,
	) {
		val created = createOrderService.execute(
			CreateOrderCommand("shop-migration", "customer-migration", BigDecimal("100.00"), "RUB"),
		)
		selectPaymentPlanService.execute(created.plans.first().id)
		val orderId = created.order.id.value
		entityManager.flush()
		makeExpirationDue(orderId)
		assertEquals(1, jdbcTemplate.update("DELETE FROM order_expiration_tasks WHERE order_id = ?", orderId))

		ResourceDatabasePopulator(ClassPathResource("db/migration/V3__manual_first_payment_retries.sql"))
			.execute(checkNotNull(jdbcTemplate.dataSource))

		assertEquals(
			true,
			jdbcTemplate.queryForObject(
				"""SELECT t.execute_at = o.created_at + INTERVAL '30 minutes'
				   FROM order_expiration_tasks t JOIN orders o ON o.id = t.order_id WHERE o.id = ?""",
				Boolean::class.java, orderId,
			),
		)
	}

	@Test
	fun `first payment stays created until the customer retries with the same key`() {
		val created = createOrderService.execute(
			CreateOrderCommand("shop-manual", "customer-manual", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val session = selectPaymentPlanService.execute(planId).session
		makeSessionOldEnoughForReconciliation(session.id.value)

		reconcilePaymentSessionsService.execute(batchSize = 100)
		assertEquals(PaymentSessionStatus.CREATED, paymentSessionRepository.requireById(session.id).status)

		val retry = activatePaymentPlanService.execute(planId)
		assertEquals(session.id, paymentSessionRepository.getByExternalTransactionId(retry.transactionId).id)
		assertEquals(PaymentSessionStatus.PENDING, retry.paymentStatus)
	}

	@Test
	fun `created first payment cannot be retried or recorded after the deadline and does not block expiry`() {
		val created = createOrderService.execute(
			CreateOrderCommand("shop-expired", "customer-expired", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val session = selectPaymentPlanService.execute(planId).session
		makeExpirationDue(created.order.id.value)
		makeSessionOldEnoughForReconciliation(session.id.value)

		val retry = assertFailsWith<DomainConflictException> { selectPaymentPlanService.execute(planId) }
		assertEquals("ORDER_OFFER_EXPIRED", retry.code)
		val lateResponse = assertFailsWith<DomainConflictException> {
			recordPaymentSessionService.execute(planId, session.id, "late-response")
		}
		assertEquals("ORDER_OFFER_EXPIRED", lateResponse.code)

		expireOrdersService.execute(batchSize = 100)
		assertEquals(OrderStatus.EXPIRED, getOrderService.execute(created.order.id).status)
		assertEquals(0, expirationTaskCount(created.order.id.value))
		assertFailsWith<DomainConflictException> { selectPaymentPlanService.execute(planId) }
		assertFailsWith<DomainConflictException> {
			recordPaymentSessionService.execute(planId, session.id, "late-response")
		}
		reconcilePaymentSessionsService.execute(batchSize = 100)
		assertEquals(PaymentSessionStatus.CREATED, paymentSessionRepository.requireById(session.id).status)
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
