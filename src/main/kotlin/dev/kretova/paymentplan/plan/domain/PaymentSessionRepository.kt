package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.order.domain.OrderId

interface PaymentSessionRepository {
	fun save(session: PaymentSession): PaymentSession

	fun findById(id: PaymentSessionId): PaymentSession?

	fun findByExternalTransactionId(transactionId: String): PaymentSession?

	fun findInProgressByInstallmentId(installmentId: InstallmentId): PaymentSession?

	fun existsInProgressByOrderId(orderId: OrderId): Boolean
}
