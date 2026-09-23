package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class GetOrderService(
	private val orderRepository: OrderRepository,
) {
	@Transactional(readOnly = true)
	fun execute(orderId: OrderId): Order =
		orderRepository.findById(orderId)
			?: throw DomainNotFoundException(
				code = "ORDER_NOT_FOUND",
				message = "Order ${orderId.value} was not found",
			)
}
