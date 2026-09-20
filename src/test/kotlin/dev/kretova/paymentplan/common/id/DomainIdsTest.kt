package dev.kretova.paymentplan.common.id

import dev.kretova.paymentplan.common.error.DomainValidationException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals

class DomainIdsTest {
	@Test
	fun `generated ids are unique and can be parsed`() {
		val first = OrderId.new()
		val second = OrderId.new()

		assertNotEquals(first, second)
		assertEquals(first, OrderId.parse(first.value.toString()))
	}

	@Test
	fun `invalid UUID is reported as domain validation error`() {
		val error = assertFailsWith<DomainValidationException> {
			PaymentPlanId.parse("not-a-uuid")
		}

		assertEquals("INVALID_ID", error.code)
	}

	@Test
	fun `customer id must not be blank`() {
		val error = assertFailsWith<DomainValidationException> {
			CustomerId("  ")
		}

		assertEquals("INVALID_CUSTOMER_ID", error.code)
	}
}
