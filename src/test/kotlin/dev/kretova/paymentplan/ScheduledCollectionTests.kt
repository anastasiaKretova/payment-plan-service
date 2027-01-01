package dev.kretova.paymentplan

import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.application.ClaimDueInstallmentsService
import dev.kretova.paymentplan.plan.application.CollectDueInstallmentsService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.ReconcilePaymentSessionsService
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import dev.kretova.paymentplan.plan.application.SelectPaymentPlanService
import dev.kretova.paymentplan.plan.domain.InstallmentStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionCursor
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Import
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.sql.Timestamp
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertFailsWith

@SpringBootTest(properties = [
	"payment.collection.scheduler-initial-delay=PT1H",
	"payment.reconciliation.scheduler-initial-delay=PT1H",
	"order.expiration.initial-delay=PT1H",
])
@AutoConfigureMockMvc
@Testcontainers
@Import(TestClockConfiguration::class)
class ScheduledCollectionTests {
	@Autowired private lateinit var clock: TestClock
	@Autowired private lateinit var selectPaymentPlanService: SelectPaymentPlanService
	@Autowired private lateinit var createOrderService: CreateOrderService
	@Autowired private lateinit var activatePaymentPlanService: ActivatePaymentPlanService
	@Autowired private lateinit var recordPaymentSessionResultService: RecordPaymentSessionResultService
	@Autowired private lateinit var collectDueInstallmentsService: CollectDueInstallmentsService
	@Autowired private lateinit var claimDueInstallmentsService: ClaimDueInstallmentsService
	@Autowired private lateinit var reconciliation: ReconcilePaymentSessionsService
	@Autowired private lateinit var paymentPlanRepository: PaymentPlanRepository
	@Autowired private lateinit var paymentSessionRepository: PaymentSessionRepository
	@Autowired private lateinit var jdbcTemplate: JdbcTemplate
	@Autowired private lateinit var mockMvc: MockMvc

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@BeforeEach
	fun clearPreviousScenario() {
		jdbcTemplate.execute("TRUNCATE TABLE orders CASCADE")
	}

	@Test
	fun `collects due installment at 2am Moscow and retries next day after decline`() {
		clock.current = Instant.parse("2026-09-29T10:00:00Z")
		val created = createOrderService.execute(
			CreateOrderCommand("shop-order-scheduled", "customer-scheduled", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val secondInstallmentId = created.plans.first().installments[1].id
		val first = activatePaymentPlanService.execute(planId)
		recordPaymentSessionResultService.execute(
			"local-callback-token",
			first.transactionId,
			PaymentResult.Succeeded("payment-method-scheduled"),
		)

		clock.current = Instant.parse("2026-10-12T22:59:00Z")
		assertEquals(0, collectDueInstallmentsService.execute(100))
		clock.current = Instant.parse("2026-10-12T23:00:00Z")
		assertEquals(1, collectDueInstallmentsService.execute(100))
		val firstAttempt = assertNotNull(paymentSessionRepository.findInProgressByInstallmentId(secondInstallmentId))
		assertEquals(PaymentSessionStatus.PENDING, firstAttempt.status)
		assertEquals(0, collectDueInstallmentsService.execute(100))

		clock.current = Instant.parse("2026-10-13T23:00:00Z")
		recordPaymentSessionResultService.execute(
			"local-callback-token",
			firstAttempt.transactionId,
			PaymentResult.Declined,
		)
		assertEquals(InstallmentStatus.OVERDUE, paymentPlanRepository.getById(planId).installments[1].status)
		assertEquals(clock.current, paymentSessionRepository.requireById(firstAttempt.id).completedAt)
		assertEquals(0, collectDueInstallmentsService.execute(100))

		clock.current = Instant.parse("2026-10-14T23:00:00Z")
		assertEquals(1, collectDueInstallmentsService.execute(100))
		val retry = assertNotNull(paymentSessionRepository.findInProgressByInstallmentId(secondInstallmentId))
		assertNotEquals(firstAttempt.id, retry.id)
		recordPaymentSessionResultService.execute(
			"local-callback-token",
			retry.transactionId,
			PaymentResult.Succeeded("payment-method-scheduled"),
		)
		assertEquals(InstallmentStatus.PAID, paymentPlanRepository.getById(planId).installments[1].status)
		assertEquals(PaymentPlanStatus.ACTIVE, paymentPlanRepository.getById(planId).status)
		assertEquals(0, collectDueInstallmentsService.execute(100))

		val laterDueTimes = listOf("2026-10-26T23:00:00Z", "2026-11-09T23:00:00Z")
		laterDueTimes.forEachIndexed { index, dueTime ->
			clock.current = Instant.parse(dueTime)
			assertEquals(1, collectDueInstallmentsService.execute(100))
			val installmentId = created.plans.first().installments[index + 2].id
			val attempt = assertNotNull(paymentSessionRepository.findInProgressByInstallmentId(installmentId))
			recordPaymentSessionResultService.execute(
				"local-callback-token",
				attempt.transactionId,
				PaymentResult.Succeeded("payment-method-scheduled"),
			)
			assertEquals(
				if (index == laterDueTimes.lastIndex) PaymentPlanStatus.COMPLETED else PaymentPlanStatus.ACTIVE,
				paymentPlanRepository.getById(planId).status,
			)
			if (index == laterDueTimes.lastIndex) {
				recordPaymentSessionResultService.execute(
					"local-callback-token",
					attempt.transactionId,
					PaymentResult.Succeeded("payment-method-scheduled"),
				)
				assertEquals(PaymentPlanStatus.COMPLETED, paymentPlanRepository.getById(planId).status)
			}
		}
		assertEquals(0, collectDueInstallmentsService.execute(100))
		mockMvc.get("/plans/${planId.value}").andExpect {
			status { isOk() }
			jsonPath("$.status") { value("COMPLETED") }
			jsonPath("$.installments[3].status") { value("PAID") }
		}
	}

	@Test
	fun `reconciliation skips manual created sessions before and after the cursor`() {
		fun newPlan(shopId: String) = createOrderService.execute(
			CreateOrderCommand(shopId, "customer", BigDecimal("100.00"), "RUB"),
		).plans.first().id

		clock.current = Instant.parse("2026-09-29T10:00:00Z")
		val first = activatePaymentPlanService.execute(newPlan("automatic"))
		recordPaymentSessionResultService.execute(
			"local-callback-token", first.transactionId, PaymentResult.Succeeded("card"),
		)
		clock.current = Instant.parse("2026-10-12T23:00:00Z")
		selectPaymentPlanService.execute(newPlan("manual-before"))
		clock.current = clock.current.plusSeconds(1)
		val automatic = claimDueInstallmentsService.execute(1).single()
		clock.current = clock.current.plusSeconds(1)
		selectPaymentPlanService.execute(newPlan("manual-between"))
		clock.current = clock.current.plusSeconds(1)
		val pending = activatePaymentPlanService.execute(newPlan("pending"))

		val cutoff = clock.current.plusSeconds(60)
		fun page(after: PaymentSessionCursor?) =
			paymentSessionRepository.findForReconciliation(cutoff, batchSize = 1, after = after)

		val firstPage = page(null).single()
		assertEquals(automatic.sessionId, firstPage.id)
		assertEquals(PaymentSessionStatus.CREATED, firstPage.status)
		val secondPage = page(PaymentSessionCursor(firstPage.createdAt, firstPage.id)).single()
		assertEquals(pending.transactionId, secondPage.transactionId)
		assertEquals(PaymentSessionStatus.PENDING, secondPage.status)
		assertEquals(emptyList(), page(PaymentSessionCursor(secondPage.createdAt, secondPage.id)))
	}

	@Test
	fun `reconciliation pages through automatic attempts interrupted before provider response`() {
		clock.current = Instant.parse("2026-09-29T10:00:00Z")
		repeat(3) { index ->
			val created = createOrderService.execute(
				CreateOrderCommand("shop-recover-$index", "customer-recover", BigDecimal("100.00"), "RUB"),
			)
			val first = activatePaymentPlanService.execute(created.plans.first().id)
			recordPaymentSessionResultService.execute(
				"local-callback-token", first.transactionId, PaymentResult.Succeeded("card-recover"),
			)
		}
		clock.current = Instant.parse("2026-10-12T23:00:00Z")
		val claims = claimDueInstallmentsService.execute(100)
		assertEquals(3, claims.size)
		clock.current = clock.current.plusSeconds(60)
		repeat(3) { assertEquals(1, reconciliation.execute(batchSize = 1)) }
		for (claim in claims) {
			assertEquals(PaymentSessionStatus.PENDING, paymentSessionRepository.requireById(claim.sessionId).status)
		}
	}

	@Test
	fun `collects an unpaid installment after its due date`() {
		clock.current = Instant.parse("2026-09-29T10:00:00Z")
		val created = createOrderService.execute(
			CreateOrderCommand("shop-order-past-due", "customer-past-due", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val secondInstallmentId = created.plans.first().installments[1].id
		val first = activatePaymentPlanService.execute(planId)
		recordPaymentSessionResultService.execute(
			"local-callback-token",
			first.transactionId,
			PaymentResult.Succeeded("payment-method-past-due"),
		)

		clock.current = Instant.parse("2026-10-14T23:00:00Z")
		assertEquals(1, collectDueInstallmentsService.execute(100))
		assertNotNull(paymentSessionRepository.findInProgressByInstallmentId(secondInstallmentId))
		assertEquals(0, collectDueInstallmentsService.execute(100))
	}

	@Test
	fun `database rejects a second automatic attempt on the same Moscow date`() {
		clock.current = Instant.parse("2026-09-29T10:00:00Z")
		val created = createOrderService.execute(
			CreateOrderCommand("shop-order-daily-unique", "customer-daily-unique", BigDecimal("100.00"), "RUB"),
		)
		val planId = created.plans.first().id
		val installmentId = created.plans.first().installments[1].id
		val first = activatePaymentPlanService.execute(planId)
		recordPaymentSessionResultService.execute(
			"local-callback-token",
			first.transactionId,
			PaymentResult.Succeeded("payment-method-daily-unique"),
		)

		clock.current = Instant.parse("2026-10-12T23:00:00Z")
		assertEquals(1, collectDueInstallmentsService.execute(100))
		val attempt = assertNotNull(paymentSessionRepository.findInProgressByInstallmentId(installmentId))
		assertEquals(LocalDate.parse("2026-10-13"), attempt.automaticAttemptDate)
		clock.current = Instant.parse("2026-10-13T10:00:00Z")
		recordPaymentSessionResultService.execute("local-callback-token", attempt.transactionId, PaymentResult.Declined)
		assertEquals(0, collectDueInstallmentsService.execute(100))

		assertFailsWith<DataIntegrityViolationException> {
			jdbcTemplate.update(
				"""INSERT INTO payment_sessions (id, installment_id, status, created_at, automatic_attempt_date)
				   VALUES (?, ?, 'CREATED', ?, ?)""",
				UUID.randomUUID(),
				installmentId.value,
				Timestamp.from(clock.current),
				java.sql.Date.valueOf(LocalDate.parse("2026-10-13")),
			)
		}
	}
}
