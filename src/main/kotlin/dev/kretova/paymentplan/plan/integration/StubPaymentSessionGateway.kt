package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
import dev.kretova.paymentplan.plan.application.StartedPaymentSession
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty
import org.springframework.stereotype.Component
import java.net.URI

@Component
@ConditionalOnProperty(
	prefix = "payment.service",
	name = ["mode"],
	havingValue = "stub",
	matchIfMissing = true,
)
class StubPaymentSessionGateway : PaymentSessionGateway {
	override fun start(command: StartPaymentSessionCommand): StartedPaymentSession {
		val transactionId = "payment-${command.sessionId.value}"
		return StartedPaymentSession(
			transactionId = transactionId,
			redirectUrl = if (command.paymentMethodId == null) URI.create("https://payments.local/checkout/$transactionId") else null,
		)
	}

	override fun getResult(transactionId: String) = null
}
