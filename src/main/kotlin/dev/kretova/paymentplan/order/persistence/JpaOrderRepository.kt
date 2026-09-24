package dev.kretova.paymentplan.order.persistence

import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import org.springframework.stereotype.Repository

@Repository
class JpaOrderRepository(
	private val springDataRepository: SpringDataOrderRepository,
) : OrderRepository {
	override fun save(order: Order): Order {
		val entity = springDataRepository.findById(order.id.value)
			.map { existing -> existing.apply { updateFrom(order) } }
			.orElseGet { OrderEntity.from(order) }

		return springDataRepository.save(entity).toDomain()
	}

	override fun findById(id: OrderId): Order? =
		springDataRepository.findById(id.value)
			.map(OrderEntity::toDomain)
			.orElse(null)

	override fun findByIdForUpdate(id: OrderId): Order? =
		springDataRepository.findByIdForUpdate(id.value)?.toDomain()
}
