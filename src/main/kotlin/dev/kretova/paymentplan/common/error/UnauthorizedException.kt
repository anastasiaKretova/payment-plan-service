package dev.kretova.paymentplan.common.error

class UnauthorizedException(
	val code: String,
	message: String,
) : RuntimeException(message) {
	companion object {
		fun invalidPaymentCallbackToken() = UnauthorizedException(
			code = "INVALID_PAYMENT_CALLBACK_TOKEN",
			message = "Payment callback token is invalid",
		)
	}
}
