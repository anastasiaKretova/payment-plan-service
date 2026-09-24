package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface SpringDataPaymentSessionRepository : JpaRepository<PaymentSessionEntity, UUID> {
	fun findByExternalTransactionId(externalTransactionId: String): PaymentSessionEntity?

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
}
