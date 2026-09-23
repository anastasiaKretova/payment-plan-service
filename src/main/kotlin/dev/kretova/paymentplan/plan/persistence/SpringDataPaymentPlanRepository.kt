package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SpringDataPaymentPlanRepository : JpaRepository<PaymentPlanEntity, UUID> {
	fun findAllByOrderId(orderId: UUID): List<PaymentPlanEntity>
}
