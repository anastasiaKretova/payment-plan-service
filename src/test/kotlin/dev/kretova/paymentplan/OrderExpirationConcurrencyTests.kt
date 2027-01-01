package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.order.application.ExpireOrdersService
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.application.ApplyPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionService
import dev.kretova.paymentplan.plan.application.SelectPaymentPlanService
import dev.kretova.paymentplan.plan.application.SelectedPaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.time.Instant
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

@SpringBootTest(properties = [
	"order.expiration.initial-delay=PT1H",
	"payment.collection.scheduler-initial-delay=PT1H",
	"payment.reconciliation.scheduler-initial-delay=PT1H",
])
@Testcontainers
@Import(TestClockConfiguration::class)
class OrderExpirationConcurrencyTests {
	@Autowired private lateinit var clock: TestClock
	@Autowired private lateinit var transactions: TransactionTemplate
	@Autowired private lateinit var jdbc: JdbcTemplate
	@Autowired private lateinit var createOrder: CreateOrderService
	@Autowired private lateinit var select: SelectPaymentPlanService
	@Autowired private lateinit var activate: ActivatePaymentPlanService
	@Autowired private lateinit var record: RecordPaymentSessionService
	@Autowired private lateinit var expire: ExpireOrdersService
	@Autowired private lateinit var applyResult: ApplyPaymentSessionResultService
	@Autowired private lateinit var orders: OrderRepository
	@Autowired private lateinit var sessions: PaymentSessionRepository
	private lateinit var checkout: SelectedPaymentPlan

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@BeforeEach
	fun startCheckout() {
		jdbc.execute("TRUNCATE TABLE orders CASCADE")
		clock.current = Instant.parse("2026-10-12T10:00:00Z")
		val created = createOrder.execute(CreateOrderCommand("shop", "customer", BigDecimal("100.00"), "RUB"))
		checkout = select.execute(created.plans.first().id)
	}

	@Test
	fun `expiry wins against a late provider response`() {
		clock.current = checkout.order.expiresAt
		overlap(::processExpiry) {
			val error = assertFailsWith<DomainConflictException> { recordStart() }
			assertEquals("ORDER_NOT_NEW", error.code)
		}
		assertOutcome(OrderStatus.EXPIRED, PaymentSessionStatus.CREATED)
	}

	@Test
	fun `expiry wins against manual retry`() {
		clock.current = checkout.order.expiresAt
		overlap(::processExpiry) {
			val error = assertFailsWith<DomainConflictException> { activate.execute(checkout.plan.id) }
			assertEquals("ORDER_NOT_NEW", error.code)
		}
		assertOutcome(OrderStatus.EXPIRED, PaymentSessionStatus.CREATED)
	}

	@Test
	fun `expiry waits for an uncommitted payment start and sees pending`() {
		clock.current = checkout.order.expiresAt.minusMillis(1)
		overlap(first = {
			recordStart()
			clock.current = checkout.order.expiresAt
		}, second = ::processExpiry)
		assertOutcome(OrderStatus.NEW, PaymentSessionStatus.PENDING)
		applyResult.execute("tx", PaymentResult.Succeeded("card"))
		assertOutcome(OrderStatus.APPROVED, PaymentSessionStatus.SUCCEEDED)
	}

	@Test
	fun `a first start response at the exact deadline is too late even before the worker runs`() {
		clock.current = checkout.order.expiresAt
		val error = assertFailsWith<DomainConflictException> { recordStart() }
		assertEquals("ORDER_OFFER_EXPIRED", error.code)
		processExpiry()
		assertOutcome(OrderStatus.EXPIRED, PaymentSessionStatus.CREATED)
	}

	@ParameterizedTest
	@ValueSource(booleans = [true, false])
	fun `success and expiry always approve a pending payment`(expiryFirst: Boolean) {
		raceResultWithExpiry(PaymentResult.Succeeded("card"), expiryFirst)
		assertOutcome(OrderStatus.APPROVED, PaymentSessionStatus.SUCCEEDED)
	}

	@ParameterizedTest
	@ValueSource(booleans = [true, false])
	fun `decline and expiry always expire a pending payment at the deadline`(expiryFirst: Boolean) {
		raceResultWithExpiry(PaymentResult.Declined, expiryFirst)
		assertOutcome(OrderStatus.EXPIRED, PaymentSessionStatus.DECLINED)
	}

	private fun raceResultWithExpiry(result: PaymentResult, expiryFirst: Boolean) {
		recordStart()
		clock.current = checkout.order.expiresAt
		val callback: () -> Unit = { applyResult.execute("tx", result) }
		if (expiryFirst) overlap(::processExpiry, callback) else overlap(callback, ::processExpiry)
	}

	private fun recordStart() {
		record.execute(checkout.plan.id, checkout.session.id, "tx")
	}

	private fun processExpiry() {
		assertEquals(1, expire.execute(batchSize = 1))
	}

	private fun assertOutcome(order: OrderStatus, session: PaymentSessionStatus) {
		assertEquals(order, orders.getById(checkout.order.id).status)
		assertEquals(session, sessions.requireById(checkout.session.id).status)
		assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM order_expiration_tasks", Int::class.java))
	}

	// Keep the first transaction open until PostgreSQL confirms the second is waiting on it.
	private fun overlap(first: () -> Unit, second: () -> Unit) {
		Executors.newSingleThreadExecutor().use { executor ->
			lateinit var competingAction: Future<*>
			transactions.executeWithoutResult {
				first()
				val blocker = jdbc.queryForObject("SELECT pg_backend_pid()", Int::class.java)
				competingAction = executor.submit(Runnable { second() })
				await().pollInSameThread().pollInterval(10, MILLISECONDS).atMost(5, SECONDS).until {
					if (competingAction.isDone) {
						competingAction.get()
						error("Second action finished without waiting for the order lock")
					}
					jdbc.queryForObject(
						"SELECT EXISTS (SELECT 1 FROM pg_locks WHERE NOT granted AND ? = ANY(pg_blocking_pids(pid)))",
						Boolean::class.java, blocker,
					) == true
				}
			}
			competingAction.get(10, SECONDS)
		}
	}
}
