package dev.kretova.paymentplan.common.error

open class DomainException(
	val code: String,
	message: String,
	cause: Throwable? = null,
) : RuntimeException(message, cause)

class DomainValidationException(
	code: String,
	message: String,
	cause: Throwable? = null,
) : DomainException(code, message, cause)

class DomainConflictException(
	code: String,
	message: String,
) : DomainException(code, message)

class DomainNotFoundException(
	code: String,
	message: String,
) : DomainException(code, message)
