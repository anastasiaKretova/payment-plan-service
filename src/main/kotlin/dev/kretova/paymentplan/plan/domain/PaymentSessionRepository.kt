package dev.kretova.paymentplan.plan.domain

interface PaymentSessionRepository {
	fun save(session: PaymentSession): PaymentSession

	fun findById(id: PaymentSessionId): PaymentSession?

	fun findInProgressByInstallmentId(installmentId: InstallmentId): PaymentSession?
}
