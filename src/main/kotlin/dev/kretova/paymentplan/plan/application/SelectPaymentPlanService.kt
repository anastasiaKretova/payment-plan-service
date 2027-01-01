package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class SelectedPaymentPlan(
	val order: Order,
	val plan: PaymentPlan,
	val session: PaymentSession,
)

@Service
class SelectPaymentPlanService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(planId: PaymentPlanId): SelectedPaymentPlan {
		val orderId = paymentPlanRepository.getOrderIdByPlanId(planId)
		val order = orderRepository.requireByIdForUpdate(orderId)

		val (plans, target) = paymentPlanRepository.getAllByOrderIdWithTarget(order.id, planId)
		val firstInstallment = target.installments.first()
		val inProgressSession = if (target.status == PaymentPlanStatus.SELECTED) {
			paymentSessionRepository.findInProgressByInstallmentId(firstInstallment.id)
		} else {
			null
		}
		val now = clock.now()
		if (inProgressSession?.status != PaymentSessionStatus.PENDING) {
			order.requirePaymentCanStart(now)
		}
		if (inProgressSession != null) {
			return SelectedPaymentPlan(order, target, inProgressSession)
		}

		val selected = if (target.status == PaymentPlanStatus.SELECTED) {
			target
		} else {
			if (plans.any { plan ->
					plan.id != planId && plan.status in setOf(
						PaymentPlanStatus.SELECTED,
						PaymentPlanStatus.ACTIVE,
						PaymentPlanStatus.COMPLETED,
					)
				}
			) {
				throw DomainConflictException(
					code = "PAYMENT_PLAN_ALREADY_SELECTED",
					message = "Another payment plan has already been selected for this order",
				)
			}
			target.select().also(paymentPlanRepository::save)
		}

		val session = PaymentSession.create(
			id = PaymentSessionId.new(),
			installmentId = firstInstallment.id,
			createdAt = now,
		).also(paymentSessionRepository::save)

		return SelectedPaymentPlan(order, selected, session)
	}

}
