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
	fun `adds money in the same currency`() {
		val result = Money.of(BigDecimal("10.10"), "RUB") + Money.of(BigDecimal("0.90"), "RUB")

		assertEquals(Money.of(BigDecimal("11.00"), "RUB"), result)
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

	@Test
	fun `rejects arithmetic with different currencies`() {
		val error = assertFailsWith<DomainValidationException> {
			Money.of(BigDecimal("10"), "RUB") + Money.of(BigDecimal("10"), "USD")
		}

		assertEquals("CURRENCY_MISMATCH", error.code)
	}
}
