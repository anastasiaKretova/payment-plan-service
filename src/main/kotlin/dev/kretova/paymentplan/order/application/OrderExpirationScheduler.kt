package dev.kretova.paymentplan.order.application

import org.springframework.beans.factory.annotation.Value
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class OrderExpirationScheduler(
	private val expireOrdersService: ExpireOrdersService,
	@Value("\${order.expiration.batch-size}") private val batchSize: Int,
) {
	@Scheduled(
		scheduler = "orderScheduler",
		fixedDelayString = "\${order.expiration.poll-interval}",
		initialDelayString = "\${order.expiration.initial-delay}",
	)
	fun expireDueOrders() {
		expireOrdersService.execute(batchSize)
	}
}
