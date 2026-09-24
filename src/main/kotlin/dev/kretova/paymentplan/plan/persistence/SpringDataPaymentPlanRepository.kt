package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface SpringDataPaymentPlanRepository : JpaRepository<PaymentPlanEntity, UUID> {
	fun findAllByOrderId(orderId: UUID): List<PaymentPlanEntity>

	@Query("select plans.orderId from PaymentPlanEntity plans where plans.id = :id")
	fun findOrderIdByPlanId(@Param("id") id: UUID): UUID?
}
