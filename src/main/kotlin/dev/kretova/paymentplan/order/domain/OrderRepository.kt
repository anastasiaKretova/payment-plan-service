package dev.kretova.paymentplan.order.domain

interface OrderRepository {
	fun save(order: Order): Order

	fun findById(id: OrderId): Order?

	fun getById(id: OrderId): Order

	fun requireById(id: OrderId): Order

	fun requireByIdForUpdate(id: OrderId): Order
}
