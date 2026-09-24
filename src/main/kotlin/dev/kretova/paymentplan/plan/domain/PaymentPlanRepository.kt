package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.order.domain.OrderId

interface PaymentPlanRepository {
	fun saveAll(plans: List<PaymentPlan>)

	fun save(plan: PaymentPlan) = saveAll(listOf(plan))

	fun findById(id: PaymentPlanId): PaymentPlan?

	fun findOrderIdByPlanId(id: PaymentPlanId): OrderId? = findById(id)?.orderId

	fun findPlanIdByInstallmentId(id: InstallmentId): PaymentPlanId?

	fun findAllByOrderId(orderId: OrderId): List<PaymentPlan>
}
