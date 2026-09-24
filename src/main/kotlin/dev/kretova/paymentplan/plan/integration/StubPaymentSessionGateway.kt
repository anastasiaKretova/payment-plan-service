package dev.kretova.paymentplan.plan.integration

import dev.kretova.paymentplan.plan.application.PaymentSession
import dev.kretova.paymentplan.plan.application.PaymentSessionGateway
import dev.kretova.paymentplan.plan.application.StartPaymentSessionCommand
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
	override fun start(command: StartPaymentSessionCommand): PaymentSession {
		val transactionId = "payment-${command.installmentId.value}"
		return PaymentSession(
			transactionId = transactionId,
			redirectUrl = URI.create("https://payments.local/checkout/$transactionId"),
		)
	}
}
