package dev.kretova.paymentplan.order.domain

interface OrderRepository {
	fun save(order: Order): Order

	fun findById(id: OrderId): Order?

	fun findByIdForUpdate(id: OrderId): Order? = findById(id)
}
