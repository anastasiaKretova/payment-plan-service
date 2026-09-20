package dev.kretova.paymentplan.common.money

import dev.kretova.paymentplan.common.error.DomainValidationException
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency

@ConsistentCopyVisibility
data class Money private constructor(
	val amount: BigDecimal,
	val currency: Currency,
) {
	val currencyCode: String
		get() = currency.currencyCode

	val minorUnits: Long
		get() = amount.movePointRight(FRACTION_DIGITS).longValueExact()

	operator fun plus(other: Money): Money {
		requireSameCurrency(other)
		return Money(amount.add(other.amount), currency)
	}

	private fun requireSameCurrency(other: Money) {
		if (currency != other.currency) {
			throw DomainValidationException(
				code = "CURRENCY_MISMATCH",
				message = "Money currencies must match: $currencyCode != ${other.currencyCode}",
			)
		}
	}

	companion object {
		private const val FRACTION_DIGITS = 2

		fun of(amount: BigDecimal, currencyCode: String): Money {
			val currency = parseCurrency(currencyCode)
			validateCurrency(currency)
			validateAmount(amount)

			return Money(
				amount = amount.setScale(FRACTION_DIGITS, RoundingMode.UNNECESSARY),
				currency = currency,
			)
		}

		fun fromMinorUnits(minorUnits: Long, currencyCode: String): Money =
			of(BigDecimal.valueOf(minorUnits, FRACTION_DIGITS), currencyCode)

		private fun parseCurrency(currencyCode: String): Currency =
			try {
				Currency.getInstance(currencyCode)
			} catch (exception: IllegalArgumentException) {
				throw DomainValidationException(
					code = "INVALID_CURRENCY",
					message = "currency must be a valid ISO 4217 code",
					cause = exception,
				)
			}

		private fun validateCurrency(currency: Currency) {
			if (currency.defaultFractionDigits != FRACTION_DIGITS) {
				throw DomainValidationException(
					code = "UNSUPPORTED_CURRENCY",
					message = "currency ${currency.currencyCode} must have exactly two fraction digits",
				)
			}
		}

		private fun validateAmount(amount: BigDecimal) {
			if (amount.signum() <= 0) {
				throw DomainValidationException(
					code = "INVALID_AMOUNT",
					message = "amount must be positive",
				)
			}

			if (amount.scale() > FRACTION_DIGITS) {
				throw DomainValidationException(
					code = "INVALID_AMOUNT_SCALE",
					message = "amount must have at most two fraction digits",
				)
			}
		}
	}
}
