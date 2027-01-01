package dev.kretova.paymentplan

import dev.kretova.paymentplan.common.time.Clock
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Primary
import java.time.Instant

class TestClock : Clock {
	@Volatile
	var current: Instant = Instant.parse("2026-09-29T10:00:00Z")

	override fun now(): Instant = current
}

@TestConfiguration(proxyBeanMethods = false)
class TestClockConfiguration {
	@Bean
	@Primary
	fun testClock(): TestClock = TestClock()
}
