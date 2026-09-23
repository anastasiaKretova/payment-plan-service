package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OrderServicesTest {
	private val now = Instant.parse("2026-09-20T10:00:00Z")
	private val repository = InMemoryOrderRepository()
	private val createService = CreateOrderService(repository, Clock { now })
	private val getService = GetOrderService(repository)

	@Test
	fun `creates and saves order using injected clock`() {
		val order = createService.execute(
			CreateOrderCommand(
				customerId = "customer-42",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)

		assertEquals(now, order.createdAt)
		assertEquals(order, repository.findById(order.id))
	}

	@Test
	fun `rejects order amount below one major currency unit`() {
		val error = assertFailsWith<DomainValidationException> {
			createService.execute(
				CreateOrderCommand(
					customerId = "customer-42",
					amount = BigDecimal("0.99"),
					currency = "RUB",
				),
			)
		}

		assertEquals("ORDER_AMOUNT_TOO_SMALL", error.code)
		assertNull(repository.lastSaved)
	}

	@Test
	fun `get service returns saved order`() {
		val created = createService.execute(
			CreateOrderCommand("customer-42", BigDecimal("1.00"), "RUB"),
		)

		assertEquals(created, getService.execute(created.id))
	}

	@Test
	fun `get service reports missing order with stable domain error`() {
		val error = assertFailsWith<DomainNotFoundException> {
			getService.execute(OrderId.new())
		}

		assertEquals("ORDER_NOT_FOUND", error.code)
	}
}

private class InMemoryOrderRepository : OrderRepository {
	private val orders = mutableMapOf<OrderId, Order>()

	var lastSaved: Order? = null
		private set

	override fun save(order: Order): Order {
		orders[order.id] = order
		lastSaved = order
		return order
	}

	override fun findById(id: OrderId): Order? = orders[id]
}
