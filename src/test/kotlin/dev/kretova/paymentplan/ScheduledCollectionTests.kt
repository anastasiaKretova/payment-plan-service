package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.plan.application.ActivatePaymentPlanService
import dev.kretova.paymentplan.plan.application.CollectDueInstallmentsService
import dev.kretova.paymentplan.plan.application.PaymentResult
import dev.kretova.paymentplan.plan.application.RecordPaymentSessionResultService
import dev.kretova.paymentplan.plan.domain.InstallmentStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.annotation.Primary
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

@SpringBootTest(properties = ["payment.collection.scheduler-initial-delay=PT1H"])
@AutoConfigureMockMvc
@Testcontainers
@Import(ScheduledCollectionClockConfiguration::class)
class ScheduledCollectionTests {
	@Autowired private lateinit var clock: ScheduledCollectionClock
	@Autowired private lateinit var createOrderService: CreateOrderService
	@Autowired private lateinit var activatePaymentPlanService: ActivatePaymentPlanService
	@Autowired private lateinit var recordPaymentSessionResultService: RecordPaymentSessionResultService
	@Autowired private lateinit var collectDueInstallmentsService: CollectDueInstallmentsService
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

class ScheduledCollectionClock : Clock {
	var current: Instant = Instant.parse("2026-09-29T10:00:00Z")
	override fun now(): Instant = current
}

@TestConfiguration(proxyBeanMethods = false)
class ScheduledCollectionClockConfiguration {
	@Bean
	@Primary
	fun scheduledCollectionClock(): ScheduledCollectionClock = ScheduledCollectionClock()
}
