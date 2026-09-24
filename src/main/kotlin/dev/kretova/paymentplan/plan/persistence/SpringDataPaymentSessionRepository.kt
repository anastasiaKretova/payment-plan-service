package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SpringDataPaymentSessionRepository : JpaRepository<PaymentSessionEntity, UUID> {
	fun findByExternalTransactionId(externalTransactionId: String): PaymentSessionEntity?

	fun findFirstByInstallmentIdAndStatusIn(
		installmentId: UUID,
		statuses: Collection<PaymentSessionStatus>,
	): PaymentSessionEntity?
}
