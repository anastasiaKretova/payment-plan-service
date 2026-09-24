package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.OrderExpirationTaskRepository
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ExpireOrdersService(
	private val orderRepository: OrderRepository,
	private val orderExpirationTaskRepository: OrderExpirationTaskRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(batchSize: Int): Int {
		require(batchSize > 0) { "Expiration batch size must be positive" }
		val now = clock.now()
		val orderIds = orderExpirationTaskRepository.findDueOrderIdsForUpdate(now, batchSize)

		orderIds.forEach { orderId ->
			val order = checkNotNull(orderRepository.findByIdForUpdate(orderId)) {
				"Order ${orderId.value} referenced by expiration task does not exist"
			}
			if (order.status == OrderStatus.NEW && !paymentSessionRepository.existsInProgressByOrderId(orderId)) {
				orderRepository.save(order.expire(now))
			}
			orderExpirationTaskRepository.delete(orderId)
		}

		return orderIds.size
	}
}
