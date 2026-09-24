package dev.kretova.paymentplan.order.persistence

import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.util.UUID

@Entity
@Table(name = "order_expiration_tasks")
class OrderExpirationTaskEntity(
	@Id
	@Column(name = "order_id")
	var orderId: UUID,

	@Column(name = "execute_at", nullable = false)
	var executeAt: Instant,
)
