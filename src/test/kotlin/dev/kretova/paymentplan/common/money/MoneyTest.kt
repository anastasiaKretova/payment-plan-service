package dev.kretova.paymentplan.common.money

import dev.kretova.paymentplan.common.error.DomainValidationException
import java.math.BigDecimal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class MoneyTest {
	@Test
	fun `normalizes a valid amount to two fraction digits`() {
		val money = Money.of(BigDecimal("100"), "RUB")

		assertEquals(BigDecimal("100.00"), money.amount)
		assertEquals("RUB", money.currencyCode)
		assertEquals(10_000L, money.minorUnits)
	}

	@Test
	fun `restores money exactly from minor units`() {
		val money = Money.fromMinorUnits(1, "USD")

		assertEquals(BigDecimal("0.01"), money.amount)
		assertEquals(1L, money.minorUnits)
	}

	@Test
	fun `rejects non-positive amount`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal.ZERO, "RUB")
		}

		assertEquals("INVALID_AMOUNT", error.code)
	}

	@Test
	fun `rejects amount with excessive precision without rounding`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal("10.001"), "RUB")
		}

		assertEquals("INVALID_AMOUNT_SCALE", error.code)
	}

	@Test
	fun `supports the largest amount representable in minor units`() {
		assertEquals(Long.MAX_VALUE - 7, Money.of(BigDecimal("92233720368547758.0"), "RUB").minorUnits)
		assertEquals(Long.MAX_VALUE, Money.of(BigDecimal("92233720368547758.07"), "RUB").minorUnits)
	}

	@Test
	fun `rejects amount that overflows minor units`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal("92233720368547758.08"), "RUB")
		}

		assertEquals("AMOUNT_TOO_LARGE", error.code)
	}

	@Test
	fun `rejects currency without two fraction digits`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal("100"), "JPY")
		}

		assertEquals("UNSUPPORTED_CURRENCY", error.code)
	}

	@Test
	fun `rejects unknown currency code`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal("100"), "NOT_A_CURRENCY")
		}

		assertEquals("INVALID_CURRENCY", error.code)
	}

}
