package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.order.domain.Order
import java.time.ZoneId

class PaymentPlanFactory(
	private val businessZone: ZoneId,
) {
	fun createDrafts(order: Order): List<PaymentPlan> =
		SchedulePolicy.entries.map { scheduleType -> createDraft(order, scheduleType) }

	private fun createDraft(order: Order, scheduleType: SchedulePolicy): PaymentPlan {
		val purchaseDate = order.createdAt.atZone(businessZone).toLocalDate()
		val baseMinorUnits = order.money.minorUnits / scheduleType.installmentCount
		val remainder = order.money.minorUnits % scheduleType.installmentCount
		val regularMinorUnits = baseMinorUnits + if (remainder > 0) 1 else 0
		val lastMinorUnits = order.money.minorUnits - regularMinorUnits * (scheduleType.installmentCount - 1)

		val installments = (1..scheduleType.installmentCount).map { sequenceNumber ->
			val isLast = sequenceNumber == scheduleType.installmentCount
			val minorUnits = if (isLast) lastMinorUnits else regularMinorUnits

			Installment.scheduled(
				id = InstallmentId.new(),
				sequenceNumber = sequenceNumber,
				money = Money.fromMinorUnits(minorUnits, order.money.currencyCode),
				dueDate = purchaseDate.plusDays((sequenceNumber - 1) * scheduleType.intervalDays),
			)
		}

		return PaymentPlan.draft(
			id = PaymentPlanId.new(),
			orderId = order.id,
			scheduleType = scheduleType,
			installments = installments,
		)
	}
}
