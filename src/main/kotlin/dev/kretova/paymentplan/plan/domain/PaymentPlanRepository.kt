package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.order.domain.OrderId
import java.time.LocalDate

interface PaymentPlanRepository {
	fun saveAll(plans: List<PaymentPlan>)

	fun save(plan: PaymentPlan) = saveAll(listOf(plan))

	fun findById(id: PaymentPlanId): PaymentPlan?

	fun getById(id: PaymentPlanId): PaymentPlan

	fun requireById(id: PaymentPlanId): PaymentPlan

	fun getOrderIdByPlanId(id: PaymentPlanId): OrderId

	fun requireByInstallmentId(id: InstallmentId): PaymentPlan

	fun findAllByOrderId(orderId: OrderId): List<PaymentPlan>

	fun getAllByOrderIdWithTarget(orderId: OrderId, targetId: PaymentPlanId): OrderPlansWithTarget

	fun findDueInstallmentIdsForCollection(
		throughDate: LocalDate,
		batchSize: Int,
	): List<InstallmentId>
}

data class OrderPlansWithTarget(
	val plans: List<PaymentPlan>,
	val target: PaymentPlan,
)
