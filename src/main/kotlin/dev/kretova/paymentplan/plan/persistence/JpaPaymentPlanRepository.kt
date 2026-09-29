package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.OrderPlansWithTarget
import org.springframework.stereotype.Repository
import java.time.LocalDate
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

	override fun getById(id: PaymentPlanId): PaymentPlan =
		findById(id) ?: throw planNotFound(id)

	override fun requireById(id: PaymentPlanId): PaymentPlan =
		findById(id) ?: throw NoSuchElementException("Payment plan ${id.value} referenced by an internal operation does not exist")

	override fun getOrderIdByPlanId(id: PaymentPlanId): OrderId =
		planRepository.findOrderIdByPlanId(id.value)?.let(::OrderId) ?: throw planNotFound(id)

	override fun requireByInstallmentId(id: InstallmentId): PaymentPlan {
		val planId = installmentRepository.findPlanIdByInstallmentId(id.value)
			?: throw NoSuchElementException("Payment plan for installment ${id.value} does not exist")
		return requireById(PaymentPlanId(planId))
	}

	override fun getAllByOrderIdWithTarget(orderId: OrderId, targetId: PaymentPlanId): OrderPlansWithTarget {
		val plans = findAllByOrderId(orderId)
		val target = plans.firstOrNull { plan -> plan.id == targetId } ?: throw planNotFound(targetId)
		return OrderPlansWithTarget(plans, target)
	}

	override fun findAllByOrderId(orderId: OrderId): List<PaymentPlan> {
		val entities = planRepository.findAllByOrderId(orderId.value)
		val installmentsByPlanId = installmentRepository
			.findAllByPlanIdIn(entities.map(PaymentPlanEntity::id))
			.groupBy(InstallmentEntity::planId)

		return entities
			.map { entity -> entity.toDomain(installmentsByPlanId[entity.id].orEmpty()) }
			.sortedBy { plan -> plan.scheduleType.ordinal }
	}

	override fun findDueInstallmentIdsForCollection(
		throughDate: LocalDate,
		batchSize: Int,
	): List<InstallmentId> = installmentRepository
		.findDueForCollection(throughDate, batchSize)
		.map { installment -> InstallmentId(installment.id) }

	private fun PaymentPlanEntity.toDomain(installments: List<InstallmentEntity>): PaymentPlan =
		PaymentPlan.restore(
			id = PaymentPlanId(id),
			orderId = OrderId(orderId),
			scheduleType = scheduleType,
			status = status,
			paymentMethodId = paymentMethodId,
			installments = installments
				.sortedBy(InstallmentEntity::sequenceNumber)
				.map(InstallmentEntity::toDomain),
		)

	private fun planNotFound(id: PaymentPlanId) = DomainNotFoundException(
		code = "PAYMENT_PLAN_NOT_FOUND",
		message = "Payment plan ${id.value} was not found",
	)
}
