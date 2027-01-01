package dev.kretova.paymentplan

import com.jayway.jsonpath.JsonPath
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.web.server.LocalServerPort
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.LinkedBlockingQueue
import kotlin.test.assertEquals
import kotlin.test.assertFalse

@SpringBootTest(
	webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
	properties = ["payment.service.mode=http", "server.address=127.0.0.1"],
)
@Testcontainers
class HttpPaymentModeTests {
	@LocalServerPort
	private var port: Int = 0

	companion object {
		@Container
		@ServiceConnection
		@JvmStatic
		val postgres = PostgreSQLContainer("postgres:17-alpine")

		private val provider = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)

		@JvmStatic
		@DynamicPropertySource
		fun providerUrl(registry: DynamicPropertyRegistry) {
			registry.add("payment.service.base-url") { "http://127.0.0.1:${provider.address.port}" }
		}

		@JvmStatic
		@BeforeAll
		fun startProvider() = provider.start()

		@JvmStatic
		@AfterAll
		fun stopProvider() = provider.stop(0)
	}

	@AfterEach
	fun clearHandler() = provider.removeContext("/payment-sessions")

	@Test
	fun `http mode starts and sends the first installment to the configured provider`() {
		val requests = respondWithTransactionIds("tx-42")

		HttpClient.newHttpClient().use { client ->
			val order = client.post("/orders/create", """
				{"externalId":"shop-42","customerId":"customer-42","money":{"amount":100.00,"currency":"RUB"}}
			""".trimIndent())
			assertEquals(201, order.statusCode(), order.body())
			val planId = JsonPath.read<String>(order.body(), "$.plans[0].id")

			val activation = client.post("/plans/$planId/activate")
			assertEquals(202, activation.statusCode(), activation.body())
			val result = JsonPath.parse(activation.body())
			assertEquals("SELECTED", result.read<String>("$.planStatus"))
			assertEquals("tx-42", result.read<String>("$.payment.transactionId"))
			assertEquals("PENDING", result.read<String>("$.payment.status"))
			assertEquals("https://payments.test/checkout/42", result.read<String>("$.payment.redirectUrl"))

			val (key, body) = requests.single()
			assertFalse(key.isNullOrBlank())
			val sent = JsonPath.parse(body)
			assertEquals(planId, sent.read<String>("$.planId"))
			assertEquals("customer-42", sent.read<String>("$.customerId"))
			assertEquals(25.0, sent.read<Number>("$.amount").toDouble())
			assertEquals("RUB", sent.read<String>("$.currency"))
		}
	}

	@Test
	fun `invalid provider ids return 502 and activation retry reuses the same session`() {
		val maxId = "t".repeat(255)
		val requests = respondWithTransactionIds(maxId + "t", "tx\\u0000id", maxId)
		HttpClient.newHttpClient().use { client ->
			val order = client.post("/orders/create", """
				{"externalId":"shop-retry","customerId":"customer-retry","money":{"amount":100.00,"currency":"RUB"}}
			""".trimIndent())
			assertEquals(201, order.statusCode(), order.body())
			val planId = JsonPath.read<String>(order.body(), "$.plans[0].id")
			repeat(2) {
				val response = client.post("/plans/$planId/activate")
				assertEquals(502, response.statusCode(), response.body())
				assertEquals("INVALID_PAYMENT_SERVICE_RESPONSE", JsonPath.read<String>(response.body(), "$.code"))
			}
			val retry = client.post("/plans/$planId/activate")
			assertEquals(202, retry.statusCode(), retry.body())
			assertEquals(maxId, JsonPath.read<String>(retry.body(), "$.payment.transactionId"))
			assertEquals(3, requests.size)
			assertFalse(requests.map { it.first }.distinct().single().isNullOrBlank())
		}
	}

	private fun respondWithTransactionIds(vararg ids: String): LinkedBlockingQueue<Pair<String?, String>> {
		val requests = LinkedBlockingQueue<Pair<String?, String>>()
		provider.createContext("/payment-sessions") { exchange ->
			exchange.use {
				if (it.requestMethod != "POST" || it.requestURI.path != "/payment-sessions") {
					it.sendResponseHeaders(404, -1)
					return@use
				}
				val id = ids[requests.size]
				requests.add(it.requestHeaders.getFirst("Idempotency-Key") to it.requestBody.reader().readText())
				val response = """
					{"transactionId":"$id","status":"PENDING","redirectUrl":"https://payments.test/checkout/42"}
				""".trimIndent().toByteArray()
				it.responseHeaders.set("Content-Type", "application/json")
				it.sendResponseHeaders(200, response.size.toLong())
				it.responseBody.write(response)
			}
		}
		return requests
	}

	private fun HttpClient.post(path: String, body: String = ""): HttpResponse<String> {
		val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port$path"))
			.timeout(Duration.ofSeconds(10))
			.header("Content-Type", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(body))
			.build()
		return send(request, HttpResponse.BodyHandlers.ofString())
	}
}
