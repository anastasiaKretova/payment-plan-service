package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionCursor
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.stereotype.Repository
import java.time.Instant

@Repository
class JpaPaymentSessionRepository(
	private val springDataRepository: SpringDataPaymentSessionRepository,
) : PaymentSessionRepository {
	override fun save(session: PaymentSession): PaymentSession {
		val entity = springDataRepository.findById(session.id.value)
			.map { existing -> existing.apply { updateFrom(session) } }
			.orElseGet { PaymentSessionEntity.from(session) }
		return springDataRepository.save(entity).toDomain()
	}

	override fun findById(id: PaymentSessionId): PaymentSession? =
		springDataRepository.findById(id.value)
			.map(PaymentSessionEntity::toDomain)
			.orElse(null)

	override fun findByExternalTransactionId(transactionId: String): PaymentSession? =
		springDataRepository.findByExternalTransactionId(transactionId)?.toDomain()

	override fun findInProgressByInstallmentId(installmentId: InstallmentId): PaymentSession? =
		springDataRepository.findFirstByInstallmentIdAndStatusIn(installmentId.value, IN_PROGRESS_STATUSES)
			?.toDomain()

	override fun existsInProgressByOrderId(orderId: OrderId): Boolean =
		springDataRepository.existsInProgressByOrderId(orderId.value)

	override fun findForReconciliation(
		createdBefore: Instant,
		batchSize: Int,
		after: PaymentSessionCursor?,
	): List<PaymentSession> =
		(if (after == null) {
			springDataRepository.findForReconciliationFromStart(createdBefore, batchSize)
		} else {
			springDataRepository.findForReconciliationAfter(
				createdBefore,
				after.createdAt,
				after.id.value,
				batchSize,
			)
		}).map(PaymentSessionEntity::toDomain)

	private companion object {
		val IN_PROGRESS_STATUSES = setOf(PaymentSessionStatus.CREATED, PaymentSessionStatus.PENDING)
	}
}
