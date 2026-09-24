package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface SpringDataInstallmentRepository : JpaRepository<InstallmentEntity, UUID> {
	fun findAllByPlanIdIn(planIds: Collection<UUID>): List<InstallmentEntity>

	@Query("select installments.planId from InstallmentEntity installments where installments.id = :id")
	fun findPlanIdByInstallmentId(@Param("id") id: UUID): UUID?
}
