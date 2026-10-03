package dev.kretova.paymentplan

import com.zaxxer.hikari.HikariDataSource
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.get
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import javax.sql.DataSource

@SpringBootTest(properties = [
	"spring.datasource.hikari.connection-timeout=1000",
	"spring.datasource.hikari.validation-timeout=1000",
	"order.expiration.initial-delay=PT1H",
	"payment.reconciliation.scheduler-initial-delay=PT1H",
	"payment.collection.scheduler-initial-delay=PT1H",
])
@AutoConfigureMockMvc
@Testcontainers
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DatabaseHealthTests {
	@Autowired
	private lateinit var mockMvc: MockMvc

	@Autowired
	private lateinit var dataSource: DataSource

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")
	}

	@Test
	fun `health reports database availability without connection details`() {
		mockMvc.get("/actuator/health").andExpect {
			status { isOk() }
			jsonPath("$.status") { value("UP") }
			jsonPath("$.components.db.status") { value("UP") }
			jsonPath("$.components.db.details") { doesNotExist() }
		}

		// This container belongs only to this test class, not to the local development DB.
		postgres.stop()
		(dataSource as HikariDataSource).hikariPoolMXBean.softEvictConnections()

		mockMvc.get("/actuator/health").andExpect {
			status { isServiceUnavailable() }
			jsonPath("$.status") { value("DOWN") }
			jsonPath("$.components.db.status") { value("DOWN") }
			jsonPath("$.components.db.details") { doesNotExist() }
		}
	}
}
