package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RecordPaymentSessionService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
) {
	@Transactional
	fun execute(planId: PaymentPlanId, sessionId: PaymentSessionId, transactionId: String): PaymentPlan {
		val orderId = paymentPlanRepository.getOrderIdByPlanId(planId)
		orderRepository.requireByIdForUpdate(orderId)

		val plan = paymentPlanRepository.requireById(planId)
		if (plan.status != PaymentPlanStatus.SELECTED) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_SELECTED",
				message = "The payment plan must be selected before payment can start",
			)
		}

		val session = paymentSessionRepository.requireById(sessionId)
		if (session.installmentId != plan.installments.first().id) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_PLAN_MISMATCH",
				message = "Payment session does not belong to the selected plan",
			)
		}

		paymentSessionRepository.save(session.markPending(transactionId))
		return plan
	}

}
