package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.order.domain.OrderId
import java.time.Instant

interface PaymentSessionRepository {
	fun save(session: PaymentSession): PaymentSession

	fun findById(id: PaymentSessionId): PaymentSession?

	fun findByExternalTransactionId(transactionId: String): PaymentSession?

	fun findInProgressByInstallmentId(installmentId: InstallmentId): PaymentSession?

	fun existsInProgressByOrderId(orderId: OrderId): Boolean

	fun findForReconciliation(
		createdBefore: Instant,
		batchSize: Int,
		after: PaymentSessionCursor?,
	): List<PaymentSession>
}

data class PaymentSessionCursor(
	val createdAt: Instant,
	val id: PaymentSessionId,
)
