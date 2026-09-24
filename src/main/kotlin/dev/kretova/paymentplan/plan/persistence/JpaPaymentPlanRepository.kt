package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.springframework.stereotype.Repository
import java.util.UUID

@Repository
class JpaPaymentPlanRepository(
	private val planRepository: SpringDataPaymentPlanRepository,
	private val installmentRepository: SpringDataInstallmentRepository,
) : PaymentPlanRepository {
	override fun saveAll(plans: List<PaymentPlan>) {
		planRepository.saveAll(plans.map(PaymentPlanEntity::from))
		installmentRepository.saveAll(
			plans.flatMap { plan ->
				plan.installments.map { installment -> InstallmentEntity.from(plan.id, installment) }
			},
		)
	}

	override fun findById(id: PaymentPlanId): PaymentPlan? {
		val entity = planRepository.findById(id.value).orElse(null) ?: return null
		val installments = installmentRepository.findAllByPlanIdIn(listOf(entity.id))
		return entity.toDomain(installments)
	}

	override fun findOrderIdByPlanId(id: PaymentPlanId): OrderId? =
		planRepository.findOrderIdByPlanId(id.value)?.let(::OrderId)

	override fun findPlanIdByInstallmentId(id: InstallmentId): PaymentPlanId? =
		installmentRepository.findPlanIdByInstallmentId(id.value)?.let(::PaymentPlanId)

	override fun findAllByOrderId(orderId: OrderId): List<PaymentPlan> {
		val entities = planRepository.findAllByOrderId(orderId.value)
		val installmentsByPlanId = installmentRepository
			.findAllByPlanIdIn(entities.map(PaymentPlanEntity::id))
			.groupBy(InstallmentEntity::planId)

		return entities
			.map { entity -> entity.toDomain(installmentsByPlanId[entity.id].orEmpty()) }
			.sortedBy { plan -> plan.scheduleType.ordinal }
	}

	private fun PaymentPlanEntity.toDomain(installments: List<InstallmentEntity>): PaymentPlan =
		PaymentPlan.restore(
			id = PaymentPlanId(id),
			orderId = OrderId(orderId),
			scheduleType = scheduleType,
			status = status,
			installments = installments
				.sortedBy(InstallmentEntity::sequenceNumber)
				.map(InstallmentEntity::toDomain),
		)
}
