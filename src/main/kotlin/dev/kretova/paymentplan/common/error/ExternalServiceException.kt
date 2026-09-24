package dev.kretova.paymentplan.common.error

class ExternalServiceException(
	val code: String,
	message: String,
	cause: Throwable? = null,
) : RuntimeException(message, cause)
