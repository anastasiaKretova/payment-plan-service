package dev.kretova.paymentplan.application.config

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.common.time.SystemClock
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration

@Configuration(proxyBeanMethods = false)
class TimeConfiguration {
	@Bean
	fun clock(): Clock = SystemClock
}
