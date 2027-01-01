package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface SpringDataPaymentPlanRepository : JpaRepository<PaymentPlanEntity, UUID> {
	@Query("select p from PaymentPlanEntity p left join fetch p.installments where p.id = :id")
	fun findWithInstallmentsById(@Param("id") id: UUID): PaymentPlanEntity?

	@Query("select p from PaymentPlanEntity p left join fetch p.installments where p.orderId = :orderId")
	fun findAllByOrderId(@Param("orderId") orderId: UUID): List<PaymentPlanEntity>

	@Query("""
		select p from PaymentPlanEntity p left join fetch p.installments
		where p.id = (select i.plan.id from InstallmentEntity i where i.id = :installmentId)
	""")
	fun findByInstallmentId(@Param("installmentId") installmentId: UUID): PaymentPlanEntity?

	@Query("select plans.orderId from PaymentPlanEntity plans where plans.id = :id")
	fun findOrderIdByPlanId(@Param("id") id: UUID): UUID?
}
