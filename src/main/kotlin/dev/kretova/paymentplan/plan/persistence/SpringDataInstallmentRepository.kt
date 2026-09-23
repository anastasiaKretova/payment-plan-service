package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SpringDataInstallmentRepository : JpaRepository<InstallmentEntity, UUID> {
	fun findAllByPlanIdIn(planIds: Collection<UUID>): List<InstallmentEntity>
}
