package dev.kretova.paymentplan.order.persistence

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.ExternalOrderId
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.math.BigDecimal
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "orders")
class OrderEntity(
	@Id
	var id: UUID,

	@Column(name = "external_id", nullable = false)
	var externalId: String,

	@Column(name = "customer_id", nullable = false)
	var customerId: String,

	@Column(nullable = false, precision = 19, scale = 2)
	var amount: BigDecimal,

	@Column(nullable = false, length = 3)
	var currency: String,

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	var status: OrderStatus,

	@Column(name = "created_at", nullable = false)
	var createdAt: Instant,
) {
	fun updateFrom(order: Order) {
		externalId = order.externalId.value
		customerId = order.customerId.value
		amount = order.money.amount
		currency = order.money.currencyCode
		status = order.status
		createdAt = order.createdAt
	}

	fun toDomain(): Order = Order.restore(
		id = OrderId(id),
		externalId = ExternalOrderId(externalId),
		customerId = CustomerId(customerId),
		money = Money.of(amount, currency),
		status = status,
		createdAt = createdAt,
	)

	companion object {
		fun from(order: Order): OrderEntity = OrderEntity(
			id = order.id.value,
			externalId = order.externalId.value,
			customerId = order.customerId.value,
			amount = order.money.amount,
			currency = order.money.currencyCode,
			status = order.status,
			createdAt = order.createdAt,
		)
	}
}
