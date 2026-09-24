package dev.kretova.paymentplan.order.domain

import java.time.Instant

interface OrderExpirationTaskRepository {
	fun schedule(orderId: OrderId, executeAt: Instant)

	fun findDueOrderIdsForUpdate(now: Instant, batchSize: Int): List<OrderId>

	fun delete(orderId: OrderId)
}
