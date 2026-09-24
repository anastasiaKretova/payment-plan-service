package dev.kretova.paymentplan.order.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.money.Money
import java.time.Duration
import java.time.Instant

class Order private constructor(
	val id: OrderId,
	val externalId: ExternalOrderId,
	val customerId: CustomerId,
	val money: Money,
	val status: OrderStatus,
	val createdAt: Instant,
) {
	val expiresAt: Instant
		get() = createdAt.plus(OFFER_TTL)

	fun requirePaymentCanStart(now: Instant) {
		if (status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "A payment can only start for a NEW order",
			)
		}

		if (!now.isBefore(expiresAt)) {
			throw DomainConflictException(
				code = "ORDER_OFFER_EXPIRED",
				message = "The order payment offer has expired",
			)
		}
	}

	fun approve(): Order {
		if (status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "Only a NEW order can be approved",
			)
		}

		return Order(id, externalId, customerId, money, OrderStatus.APPROVED, createdAt)
	}

	fun expire(now: Instant): Order {
		if (status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "Only a NEW order can expire",
			)
		}

		if (now.isBefore(expiresAt)) {
			throw DomainConflictException(
				code = "ORDER_NOT_EXPIRED",
				message = "Order cannot expire before expiresAt",
			)
		}

		return Order(
			id = id,
			externalId = externalId,
			customerId = customerId,
			money = money,
			status = OrderStatus.EXPIRED,
			createdAt = createdAt,
		)
	}

	companion object {
		val OFFER_TTL: Duration = Duration.ofMinutes(30)

		fun create(
			id: OrderId,
			externalId: ExternalOrderId,
			customerId: CustomerId,
			money: Money,
			createdAt: Instant,
		): Order = Order(
			id = id,
			externalId = externalId,
			customerId = customerId,
			money = money,
			status = OrderStatus.NEW,
			createdAt = createdAt,
		)

		fun restore(
			id: OrderId,
			externalId: ExternalOrderId,
			customerId: CustomerId,
			money: Money,
			status: OrderStatus,
			createdAt: Instant,
		): Order = Order(id, externalId, customerId, money, status, createdAt)
	}
}
