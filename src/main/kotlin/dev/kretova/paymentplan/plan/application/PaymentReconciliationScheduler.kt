package dev.kretova.paymentplan.plan.application

import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class PaymentReconciliationScheduler(
	private val reconcilePaymentSessionsService: ReconcilePaymentSessionsService,
	@Value("\${payment.reconciliation.batch-size}") private val batchSize: Int,
) {
	@Scheduled(
		scheduler = "paymentScheduler",
		fixedDelayString = "\${payment.reconciliation.poll-interval}",
		initialDelayString = "\${payment.reconciliation.scheduler-initial-delay}",
	)
	fun reconcilePaymentSessions() {
		reconcilePaymentSessionsService.execute(batchSize)
	}
}
