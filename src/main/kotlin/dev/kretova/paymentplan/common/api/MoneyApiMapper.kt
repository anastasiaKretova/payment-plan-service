package dev.kretova.paymentplan.common.api

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.generated.model.Money as ApiMoney

internal fun Money.toApiResponse(): ApiMoney = ApiMoney(
	amount = amount,
	currency = currencyCode,
)
