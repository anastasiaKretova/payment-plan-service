package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class RecordPaymentSessionService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
) {
	@Transactional
	fun execute(planId: PaymentPlanId, transactionId: String): PaymentPlan {
		val orderId = paymentPlanRepository.findOrderIdByPlanId(planId)
			?: throw planNotFound(planId)
		orderRepository.findByIdForUpdate(orderId)
			?: throw DomainNotFoundException(
				code = "ORDER_NOT_FOUND",
				message = "Order ${orderId.value} was not found",
			)

		val plan = paymentPlanRepository.findById(planId) ?: throw planNotFound(planId)
		val updated = plan.startFirstPayment(transactionId)
		paymentPlanRepository.save(updated)
		return updated
	}

	private fun planNotFound(planId: PaymentPlanId) = DomainNotFoundException(
		code = "PAYMENT_PLAN_NOT_FOUND",
		message = "Payment plan ${planId.value} was not found",
	)
}
