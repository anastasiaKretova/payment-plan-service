package dev.kretova.paymentplan.common.error

class UnauthorizedException(
	val code: String,
	message: String,
) : RuntimeException(message)
