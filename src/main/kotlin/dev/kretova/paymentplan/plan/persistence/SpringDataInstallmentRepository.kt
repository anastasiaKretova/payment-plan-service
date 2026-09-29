package dev.kretova.paymentplan.plan.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.LocalDate
import java.util.UUID

interface SpringDataInstallmentRepository : JpaRepository<InstallmentEntity, UUID> {
	fun findAllByPlanIdIn(planIds: Collection<UUID>): List<InstallmentEntity>

	@Query("select installments.planId from InstallmentEntity installments where installments.id = :id")
	fun findPlanIdByInstallmentId(@Param("id") id: UUID): UUID?

	@Query(
		value = """
			SELECT installment.*
			FROM installments installment
			JOIN payment_plans plan ON plan.id = installment.plan_id
			WHERE installment.sequence_number > 1
			  AND installment.due_date <= :throughDate
			  AND installment.status IN ('SCHEDULED', 'OVERDUE')
			  AND plan.status = 'ACTIVE'
			  AND NOT EXISTS (
				SELECT 1 FROM payment_sessions session
				WHERE session.installment_id = installment.id
				  AND (
					session.status IN ('CREATED', 'PENDING')
					OR CAST(session.created_at AT TIME ZONE 'Europe/Moscow' AS date) = :throughDate
					OR (session.status = 'DECLINED' AND CAST(session.completed_at AT TIME ZONE 'Europe/Moscow' AS date) = :throughDate)
				  )
			  )
			ORDER BY installment.due_date, installment.id
			LIMIT :batchSize
			FOR UPDATE OF installment SKIP LOCKED
		""",
		nativeQuery = true,
	)
	fun findDueForCollection(
		@Param("throughDate") throughDate: LocalDate,
		@Param("batchSize") batchSize: Int,
	): List<InstallmentEntity>
}
