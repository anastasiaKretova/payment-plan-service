package dev.kretova.paymentplan.order.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.money.Money
import java.math.BigDecimal
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class OrderTest {
	private val createdAt = Instant.parse("2026-09-20T10:00:00Z")

	@Test
	fun `creates NEW order with a thirty minute offer window`() {
		val order = newOrder()

		assertEquals(OrderStatus.NEW, order.status)
		assertEquals(createdAt.plusSeconds(30 * 60), order.expiresAt)
	}

	@Test
	fun `expires NEW order at its deadline`() {
		val order = newOrder()

		val expired = order.expire(order.expiresAt)

		assertEquals(OrderStatus.EXPIRED, expired.status)
		assertEquals(order.id, expired.id)
	}

	@Test
	fun `approves NEW order`() {
		val approved = newOrder().approve()

		assertEquals(OrderStatus.APPROVED, approved.status)
	}

	@Test
	fun `allows payment to start only before offer deadline`() {
		val order = newOrder()

		order.requirePaymentCanStart(order.expiresAt.minusSeconds(1))
		val error = assertFailsWith<DomainConflictException> {
			order.requirePaymentCanStart(order.expiresAt)
		}

		assertEquals("ORDER_OFFER_EXPIRED", error.code)
	}

	@Test
	fun `does not expire order before its deadline`() {
		val error = assertFailsWith<DomainConflictException> {
			newOrder().expire(createdAt.plusSeconds(29 * 60))
		}

		assertEquals("ORDER_NOT_EXPIRED", error.code)
	}

	@Test
	fun `order ids are typed unique and parseable`() {
		val first = OrderId.new()
		val second = OrderId.new()

		assertNotEquals(first, second)
		assertEquals(first, OrderId.parse(first.value.toString()))
	}

	@Test
	fun `rejects malformed order id`() {
		val error = assertFailsWith<DomainValidationException> {
			OrderId.parse("not-a-uuid")
		}

		assertEquals("INVALID_ORDER_ID", error.code)
	}

	@Test
	fun `customer id must not be blank`() {
		val error = assertFailsWith<DomainValidationException> {
			CustomerId("  ")
		}

		assertEquals("INVALID_CUSTOMER_ID", error.code)
	}

	@Test
	fun `customer id cannot exceed database limit`() {
		assertEquals(255, CustomerId("c".repeat(255)).value.length)
		val error = assertFailsWith<DomainValidationException> {
			CustomerId("c".repeat(256))
		}

		assertEquals("INVALID_CUSTOMER_ID", error.code)
	}

	@Test
	fun `external order id must not be blank`() {
		val error = assertFailsWith<DomainValidationException> {
			ExternalOrderId("  ")
		}

		assertEquals("INVALID_EXTERNAL_ORDER_ID", error.code)
	}

	private fun newOrder(): Order = Order.create(
		id = OrderId.new(),
		externalId = ExternalOrderId("shop-order-42"),
		customerId = CustomerId("customer-42"),
		money = Money.of(BigDecimal("1200.00"), "RUB"),
		createdAt = createdAt,
	)
}
