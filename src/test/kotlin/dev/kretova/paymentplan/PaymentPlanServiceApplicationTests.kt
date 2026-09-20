package dev.kretova.paymentplan

import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.JdbcTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import kotlin.test.assertEquals

@SpringBootTest
@Testcontainers
class PaymentPlanServiceApplicationTests {
	@Autowired
	private lateinit var jdbcTemplate: JdbcTemplate

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `context starts with PostgreSQL and applies Flyway baseline`() {
		val latestMigration = jdbcTemplate.queryForObject(
			"SELECT version FROM flyway_schema_history WHERE success = true ORDER BY installed_rank DESC LIMIT 1",
			String::class.java,
		)

		assertEquals("1", latestMigration)
	}

}
