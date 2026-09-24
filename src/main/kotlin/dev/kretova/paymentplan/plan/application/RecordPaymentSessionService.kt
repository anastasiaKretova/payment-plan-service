package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainNotFoundException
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
		val orderId = paymentPlanRepository.findOrderIdByPlanId(planId)
			?: throw planNotFound(planId)
		orderRepository.findByIdForUpdate(orderId)
			?: throw DomainNotFoundException(
				code = "ORDER_NOT_FOUND",
				message = "Order ${orderId.value} was not found",
			)

		val plan = paymentPlanRepository.findById(planId) ?: throw planNotFound(planId)
		if (plan.status != PaymentPlanStatus.SELECTED) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_SELECTED",
				message = "The payment plan must be selected before payment can start",
			)
		}

		val session = paymentSessionRepository.findById(sessionId)
			?: throw DomainNotFoundException(
				code = "PAYMENT_SESSION_NOT_FOUND",
				message = "Payment session ${sessionId.value} was not found",
			)
		if (session.installmentId != plan.installments.first().id) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_PLAN_MISMATCH",
				message = "Payment session does not belong to the selected plan",
			)
		}

		paymentSessionRepository.save(session.markPending(transactionId))
		return plan
	}

	private fun planNotFound(planId: PaymentPlanId) = DomainNotFoundException(
		code = "PAYMENT_PLAN_NOT_FOUND",
		message = "Payment plan ${planId.value} was not found",
	)
}
