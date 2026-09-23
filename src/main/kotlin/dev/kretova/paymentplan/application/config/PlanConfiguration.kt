package dev.kretova.paymentplan.application.config

import dev.kretova.paymentplan.plan.domain.PaymentPlanFactory
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.ZoneId

@Configuration(proxyBeanMethods = false)
class PlanConfiguration {
	@Bean
	fun paymentPlanFactory(): PaymentPlanFactory = PaymentPlanFactory(BUSINESS_ZONE)

	private companion object {
		val BUSINESS_ZONE: ZoneId = ZoneId.of("Europe/Moscow")
	}
}
