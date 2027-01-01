package dev.kretova.paymentplan.plan.application

import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class ScheduledCollectionScheduler(
	private val collectDueInstallmentsService: CollectDueInstallmentsService,
	@Value("\${payment.collection.batch-size}") private val batchSize: Int,
) {
	@Scheduled(
		scheduler = "paymentScheduler",
		fixedDelayString = "\${payment.collection.poll-interval}",
		initialDelayString = "\${payment.collection.scheduler-initial-delay}",
	)
	fun collectDueInstallments() {
		collectDueInstallmentsService.execute(batchSize)
	}
}
