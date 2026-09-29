package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.time.Instant
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "payment_sessions")
class PaymentSessionEntity(
	@Id
	var id: UUID,

	@Column(name = "installment_id", nullable = false)
	var installmentId: UUID,

	@Column(name = "external_transaction_id")
	var externalTransactionId: String?,

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	var status: PaymentSessionStatus,

	@Column(name = "created_at", nullable = false)
	var createdAt: Instant,

	@Column(name = "completed_at")
	var completedAt: Instant?,

	@Column(name = "automatic_attempt_date")
	var automaticAttemptDate: LocalDate?,
) {
	fun updateFrom(session: PaymentSession) {
		externalTransactionId = session.externalTransactionId
		status = session.status
		completedAt = session.completedAt
		automaticAttemptDate = session.automaticAttemptDate
	}

	fun toDomain(): PaymentSession = PaymentSession.restore(
		id = PaymentSessionId(id),
		installmentId = InstallmentId(installmentId),
		externalTransactionId = externalTransactionId,
		status = status,
		createdAt = createdAt,
		completedAt = completedAt,
		automaticAttemptDate = automaticAttemptDate,
	)

	companion object {
		fun from(session: PaymentSession): PaymentSessionEntity = PaymentSessionEntity(
			id = session.id.value,
			installmentId = session.installmentId.value,
			externalTransactionId = session.externalTransactionId,
			status = session.status,
			createdAt = session.createdAt,
			completedAt = session.completedAt,
			automaticAttemptDate = session.automaticAttemptDate,
		)
	}
}
