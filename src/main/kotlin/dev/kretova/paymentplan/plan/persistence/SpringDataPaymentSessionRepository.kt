package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface SpringDataPaymentSessionRepository : JpaRepository<PaymentSessionEntity, UUID> {
	fun findByExternalTransactionId(externalTransactionId: String): PaymentSessionEntity?

	@Query(
		value = """
			SELECT plan.order_id
			FROM payment_sessions session
			JOIN installments installment ON installment.id = session.installment_id
			JOIN payment_plans plan ON plan.id = installment.plan_id
			WHERE session.external_transaction_id = :transactionId
		""",
		nativeQuery = true,
	)
	fun findOrderIdByExternalTransactionId(@Param("transactionId") transactionId: String): UUID?

	fun findFirstByInstallmentIdAndStatusIn(
		installmentId: UUID,
		statuses: Collection<PaymentSessionStatus>,
	): PaymentSessionEntity?

	@Query(
		value = """
			SELECT EXISTS (
				SELECT 1
				FROM payment_sessions session
				JOIN installments installment ON installment.id = session.installment_id
				JOIN payment_plans plan ON plan.id = installment.plan_id
				WHERE plan.order_id = :orderId
				  AND session.status IN ('CREATED', 'PENDING')
			)
		""",
		nativeQuery = true,
	)
	fun existsInProgressByOrderId(@Param("orderId") orderId: UUID): Boolean

	@Query(
		value = """
			SELECT *
			FROM payment_sessions
			WHERE status IN ('CREATED', 'PENDING')
			  AND created_at <= :createdBefore
			ORDER BY created_at, id
			LIMIT :batchSize
		""",
		nativeQuery = true,
	)
	fun findForReconciliationFromStart(
		@Param("createdBefore") createdBefore: Instant,
		@Param("batchSize") batchSize: Int,
	): List<PaymentSessionEntity>

	@Query(
		value = """
			SELECT *
			FROM payment_sessions
			WHERE status IN ('CREATED', 'PENDING')
			  AND created_at <= :createdBefore
			  AND (created_at, id) > (:afterCreatedAt, :afterId)
			ORDER BY created_at, id
			LIMIT :batchSize
		""",
		nativeQuery = true,
	)
	fun findForReconciliationAfter(
		@Param("createdBefore") createdBefore: Instant,
		@Param("afterCreatedAt") afterCreatedAt: Instant,
		@Param("afterId") afterId: UUID,
		@Param("batchSize") batchSize: Int,
	): List<PaymentSessionEntity>
}
