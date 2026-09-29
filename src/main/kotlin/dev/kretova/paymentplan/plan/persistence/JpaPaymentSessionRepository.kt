package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.common.error.DomainNotFoundException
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

	override fun requireById(id: PaymentSessionId): PaymentSession =
		findById(id) ?: throw NoSuchElementException("Payment session ${id.value} referenced by an internal operation does not exist")

	override fun findByExternalTransactionId(transactionId: String): PaymentSession? =
		springDataRepository.findByExternalTransactionId(transactionId)?.toDomain()

	override fun getByExternalTransactionId(transactionId: String): PaymentSession =
		findByExternalTransactionId(transactionId)
			?: throw DomainNotFoundException(
				code = "PAYMENT_SESSION_NOT_FOUND",
				message = "Payment session for transaction $transactionId was not found",
			)

	override fun requireByExternalTransactionId(transactionId: String): PaymentSession =
		findByExternalTransactionId(transactionId)
			?: throw NoSuchElementException("Payment session for transaction $transactionId disappeared during processing")

	override fun getOrderIdByExternalTransactionId(transactionId: String): OrderId =
		springDataRepository.findOrderIdByExternalTransactionId(transactionId)?.let(::OrderId)
			?: throw DomainNotFoundException(
				code = "PAYMENT_SESSION_NOT_FOUND",
				message = "Payment session for transaction $transactionId was not found",
			)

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
