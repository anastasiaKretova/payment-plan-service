package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.ExternalOrderId
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PaymentPlanFactoryTest {
	private val factory = PaymentPlanFactory(ZoneId.of("Europe/Moscow"))

	@Test
	fun `creates all three draft policies`() {
		val plans = factory.createDrafts(order(BigDecimal("100.00")))

		assertEquals(SchedulePolicy.entries.toList(), plans.map(PaymentPlan::scheduleType))
		assertTrue(plans.all { plan -> plan.status == PaymentPlanStatus.DRAFT })
		assertTrue(plans.flatMap(PaymentPlan::installments).all { it.status == InstallmentStatus.SCHEDULED })
	}

	@Test
	fun `first installment uses Moscow purchase date and later dates use fixed intervals`() {
		val plans = factory.createDrafts(order(BigDecimal("100.00")))
		val purchaseDate = LocalDate.of(2026, 9, 21)

		plans.forEach { plan ->
			val expectedDates = (0..<plan.scheduleType.installmentCount).map { index ->
				purchaseDate.plusDays(index * plan.scheduleType.intervalDays)
			}
			assertEquals(expectedDates, plan.installments.map(Installment::dueDate))
		}
	}

	@Test
	fun `splits minor units exactly and makes last installment smaller`() {
		val sixPartPlan = factory.createDrafts(order(BigDecimal("100.00")))
			.single { plan -> plan.scheduleType == SchedulePolicy.PAY_IN_6_FOUR_WEEKLY }

		assertEquals(listOf(1667L, 1667L, 1667L, 1667L, 1667L, 1665L), sixPartPlan.installments.map { it.money.minorUnits })
		assertEquals(10_000L, sixPartPlan.installments.sumOf { it.money.minorUnits })
	}

	@Test
	fun `activates selected plan by paying first installment`() {
		val selected = factory.createDrafts(order(BigDecimal("100.00"))).first().select()

		val active = selected.activateAfterFirstPayment("payment-method-42")

		assertEquals(PaymentPlanStatus.ACTIVE, active.status)
		assertEquals("payment-method-42", active.paymentMethodId)
		assertEquals(InstallmentStatus.PAID, active.installments.first().status)
		assertTrue(active.installments.drop(1).all { installment -> installment.status == InstallmentStatus.SCHEDULED })
	}

	@Test
	fun `completes plan only after its last installment is paid`() {
		var plan = factory.createDrafts(order(BigDecimal("100.00"))).first().select()
			.activateAfterFirstPayment("payment-method-42")

		plan.installments.drop(1).forEachIndexed { index, installment ->
			plan = plan.recordLaterPayment(installment.id, succeeded = true)
			assertEquals(
				if (index == plan.installments.size - 2) PaymentPlanStatus.COMPLETED else PaymentPlanStatus.ACTIVE,
				plan.status,
			)
		}
		assertTrue(plan.installments.all { it.status == InstallmentStatus.PAID })
		assertEquals("payment-method-42", plan.paymentMethodId)
	}

	@Test
	fun `rejects unselected draft plan`() {
		val draft = factory.createDrafts(order(BigDecimal("100.00"))).first()

		assertEquals(PaymentPlanStatus.REJECTED, draft.reject().status)
	}

	@Test
	fun `rejects installment dates outside policy interval`() {
		val installments = installmentsFor(SchedulePolicy.PAY_IN_4_BIWEEKLY).toMutableList()
		installments[2] = Installment.scheduled(
			id = InstallmentId.new(),
			sequenceNumber = 3,
			money = Money.of(BigDecimal("25.00"), "RUB"),
			dueDate = LocalDate.of(2026, 10, 1),
		)

		val error = assertFailsWith<DomainValidationException> {
			PaymentPlan.draft(PaymentPlanId.new(), OrderId.new(), SchedulePolicy.PAY_IN_4_BIWEEKLY, installments)
		}

		assertEquals("INVALID_INSTALLMENT_DATES", error.code)
	}

	@Test
	fun `rejects mixed installment currencies`() {
		val installments = installmentsFor(SchedulePolicy.PAY_IN_4_BIWEEKLY).toMutableList()
		installments[3] = Installment.scheduled(
			id = InstallmentId.new(),
			sequenceNumber = 4,
			money = Money.of(BigDecimal("25.00"), "USD"),
			dueDate = installments[3].dueDate,
		)

		val error = assertFailsWith<DomainValidationException> {
			PaymentPlan.draft(PaymentPlanId.new(), OrderId.new(), SchedulePolicy.PAY_IN_4_BIWEEKLY, installments)
		}

		assertEquals("INSTALLMENT_CURRENCY_MISMATCH", error.code)
	}

	private fun order(amount: BigDecimal): Order = Order.create(
		id = OrderId.new(),
		externalId = ExternalOrderId("shop-order-42"),
		customerId = CustomerId("customer-42"),
		money = Money.of(amount, "RUB"),
		createdAt = Instant.parse("2026-09-20T21:30:00Z"),
	)

	private fun installmentsFor(scheduleType: SchedulePolicy): List<Installment> =
		(1..scheduleType.installmentCount).map { sequenceNumber ->
			Installment.scheduled(
				id = InstallmentId.new(),
				sequenceNumber = sequenceNumber,
				money = Money.of(BigDecimal("25.00"), "RUB"),
				dueDate = LocalDate.of(2026, 9, 21).plusDays((sequenceNumber - 1) * scheduleType.intervalDays),
			)
		}
}
