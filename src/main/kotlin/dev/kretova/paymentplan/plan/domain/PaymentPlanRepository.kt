package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.order.domain.OrderId

interface PaymentPlanRepository {
	fun saveAll(plans: List<PaymentPlan>)

	fun findById(id: PaymentPlanId): PaymentPlan?

	fun findAllByOrderId(orderId: OrderId): List<PaymentPlan>
}
