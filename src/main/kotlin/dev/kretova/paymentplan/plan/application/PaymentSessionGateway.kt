package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import java.net.URI

data class StartPaymentSessionCommand(
	val sessionId: PaymentSessionId,
	val orderId: OrderId,
	val planId: PaymentPlanId,
	val installmentId: InstallmentId,
	val customerId: CustomerId,
	val money: Money,
)

data class StartedPaymentSession(
	val transactionId: String,
	val redirectUrl: URI,
)

fun interface PaymentSessionGateway {
	fun start(command: StartPaymentSessionCommand): StartedPaymentSession
}
