package dev.kretova.paymentplan.order.persistence

import dev.kretova.paymentplan.order.domain.OrderExpirationTaskRepository
import dev.kretova.paymentplan.order.domain.OrderId
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JpaOrderExpirationTaskRepository(
	private val springDataRepository: SpringDataOrderExpirationTaskRepository,
) : OrderExpirationTaskRepository {
	override fun schedule(orderId: OrderId, executeAt: Instant) {
		springDataRepository.save(OrderExpirationTaskEntity(orderId.value, executeAt))
	}

	override fun findDueOrderIdsForUpdate(now: Instant, batchSize: Int): List<OrderId> =
		springDataRepository.findDueForUpdate(now, batchSize)
			.map { task -> OrderId(task.orderId) }

	override fun delete(orderId: OrderId) {
		springDataRepository.deleteById(orderId.value)
	}
}
