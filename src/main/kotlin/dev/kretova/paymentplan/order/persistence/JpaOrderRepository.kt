package dev.kretova.paymentplan.order.persistence

import dev.kretova.paymentplan.common.error.DomainNotFoundException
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

	override fun getById(id: OrderId): Order =
		findById(id) ?: throw DomainNotFoundException(
			code = "ORDER_NOT_FOUND",
			message = "Order ${id.value} was not found",
		)

	override fun requireById(id: OrderId): Order =
		findById(id) ?: throw missingOrder(id)

	override fun requireByIdForUpdate(id: OrderId): Order =
		springDataRepository.findByIdForUpdate(id.value)?.toDomain() ?: throw missingOrder(id)

	private fun missingOrder(id: OrderId) = NoSuchElementException(
		"Order ${id.value} referenced by an internal operation does not exist",
	)
}
