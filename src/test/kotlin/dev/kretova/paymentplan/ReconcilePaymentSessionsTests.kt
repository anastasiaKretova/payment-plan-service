package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.application.ApplyPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.ReconcilePaymentSessionsService
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionService
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import dev.kretova.paymentplan.plan.integration.StubPaymentSessionGateway
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.sql.Timestamp
import java.time.Duration
import java.time.Instant
import kotlin.test.assertEquals

@SpringBootTest(properties = ["payment.reconciliation.scheduler-initial-delay=PT1H"])
@Testcontainers
class ReconcilePaymentSessionsTests {
	@Autowired private lateinit var jdbcTemplate: JdbcTemplate
	@Autowired private lateinit var createOrderService: CreateOrderService
	@Autowired private lateinit var activatePaymentPlanService: ActivatePaymentPlanService
	@Autowired private lateinit var orderRepository: OrderRepository
	@Autowired private lateinit var paymentPlanRepository: PaymentPlanRepository
	@Autowired private lateinit var paymentSessionRepository: PaymentSessionRepository
	@Autowired private lateinit var recordPaymentSessionService: RecordPaymentSessionService
	@Autowired private lateinit var applyPaymentSessionResultService: ApplyPaymentSessionResultService

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `old pending payment is revisited while new sessions keep arriving`() {
		val startedAt = Instant.now()
		val oldestTransactionId = createPendingSession("oldest", startedAt.minus(Duration.ofDays(2)))
		createPendingSession("second", startedAt.minus(Duration.ofDays(1)))

		var currentTime = startedAt
		var oldestPolls = 0
		val stub = StubPaymentSessionGateway()
		val gateway = object : PaymentSessionGateway {
			override fun start(command: StartPaymentSessionCommand): StartedPaymentSession = stub.start(command)

			override fun getResult(transactionId: String): PaymentResult? {
				if (transactionId != oldestTransactionId) return null
				oldestPolls += 1
				return if (oldestPolls == 2) PaymentResult.Succeeded("card-from-reconciliation") else null
			}
		}
		val reconciliation = ReconcilePaymentSessionsService(
			orderRepository,
			paymentPlanRepository,
			paymentSessionRepository,
			gateway,
			recordPaymentSessionService,
			applyPaymentSessionResultService,
			Clock { currentTime },
			Duration.ofSeconds(30),
		)
		val initiallyEligibleCount = jdbcTemplate.queryForObject(
			"SELECT COUNT(*) FROM payment_sessions WHERE status IN ('CREATED', 'PENDING') AND created_at <= ?",
			Int::class.java,
			Timestamp.from(startedAt.minusSeconds(30)),
		)!!

		assertEquals(1, reconciliation.execute(batchSize = 1))
		assertEquals(1, oldestPolls)
		repeat(initiallyEligibleCount) { index ->
			val offsetSeconds = 1L + index * 2L
			createPendingSession("new-$index", startedAt.plusSeconds(offsetSeconds))
			currentTime = startedAt.plusSeconds(offsetSeconds + 30)
			assertEquals(1, reconciliation.execute(batchSize = 1))
		}

		assertEquals(2, oldestPolls)
		assertEquals(
			PaymentSessionStatus.SUCCEEDED.name,
			jdbcTemplate.queryForObject(
				"SELECT status FROM payment_sessions WHERE external_transaction_id = ?",
				String::class.java,
				oldestTransactionId,
			),
		)
	}

	private fun createPendingSession(suffix: String, createdAt: Instant): String {
		val order = createOrderService.execute(
			CreateOrderCommand("reconciliation-$suffix", "customer-$suffix", BigDecimal("100.00"), "RUB"),
		)
		val activated = activatePaymentPlanService.execute(order.plans.first().id)
		jdbcTemplate.update(
			"UPDATE payment_sessions SET created_at = ? WHERE external_transaction_id = ?",
			Timestamp.from(createdAt),
			activated.transactionId,
		)
		return activated.transactionId
	}
}
