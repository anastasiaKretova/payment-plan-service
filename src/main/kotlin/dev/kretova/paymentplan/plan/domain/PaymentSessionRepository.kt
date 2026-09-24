package dev.kretova.paymentplan.plan.domain

interface PaymentSessionRepository {
	fun save(session: PaymentSession): PaymentSession

	fun findById(id: PaymentSessionId): PaymentSession?

	fun findByExternalTransactionId(transactionId: String): PaymentSession?

	fun findInProgressByInstallmentId(installmentId: InstallmentId): PaymentSession?
}
