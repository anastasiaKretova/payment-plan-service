package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.order.application.GetOrderService
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ListOrderPlansService(
	private val getOrderService: GetOrderService,
	private val paymentPlanRepository: PaymentPlanRepository,
) {
	@Transactional(readOnly = true)
	fun execute(orderId: OrderId): List<PaymentPlan> {
		getOrderService.execute(orderId)
		return paymentPlanRepository.findAllByOrderId(orderId)
	}
}
