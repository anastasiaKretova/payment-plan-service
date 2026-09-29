package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.UnauthorizedException
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

@Service
class RecordPaymentSessionResultService(
	private val applyPaymentSessionResultService: ApplyPaymentSessionResultService,
	@Value("\${payment.callback.token}") private val expectedToken: String,
) {
	fun execute(token: String, transactionId: String, result: PaymentResult): RecordedPaymentResult {
		validateToken(token)
		return applyPaymentSessionResultService.execute(transactionId, result)
	}

	private fun validateToken(token: String) {
		val actual = token.toByteArray(StandardCharsets.UTF_8)
		val expected = expectedToken.toByteArray(StandardCharsets.UTF_8)
		if (!MessageDigest.isEqual(actual, expected)) {
			throw UnauthorizedException(
				code = "INVALID_PAYMENT_CALLBACK_TOKEN",
				message = "Payment callback token is invalid",
			)
		}
	}
}
