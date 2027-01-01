package dev.kretova.paymentplan.application.config

import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.scheduling.annotation.EnableScheduling
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class SchedulingConfiguration {
	@Bean
	fun orderScheduler() = singleThreadScheduler("order-")

	// Collection and reconciliation must not process the same batch concurrently in this instance.
	@Bean
	fun paymentScheduler() = singleThreadScheduler("payment-")

	private fun singleThreadScheduler(prefix: String) = ThreadPoolTaskScheduler().apply {
		poolSize = 1
		setThreadNamePrefix(prefix)
	}
}
