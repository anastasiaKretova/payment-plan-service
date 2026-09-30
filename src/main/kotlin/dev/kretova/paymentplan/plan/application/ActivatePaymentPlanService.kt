package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.stereotype.Service
import java.net.URI

data class ActivatedPaymentPlan(
	val planId: PaymentPlanId,
	val planStatus: PaymentPlanStatus,
	val paymentStatus: PaymentSessionStatus,
	val transactionId: String,
	val redirectUrl: URI,
)

@Service
class ActivatePaymentPlanService(
	private val selectPaymentPlanService: SelectPaymentPlanService,
	private val recordPaymentSessionService: RecordPaymentSessionService,
	private val paymentSessionGateway: PaymentSessionGateway,
) {
	fun execute(planId: PaymentPlanId): ActivatedPaymentPlan {
		val selected = selectPaymentPlanService.execute(planId)
		val firstInstallment = selected.plan.installments.first()
		val session = paymentSessionGateway.start(
			StartPaymentSessionCommand(
				sessionId = selected.session.id,
				orderId = selected.order.id,
				planId = selected.plan.id,
				installmentId = firstInstallment.id,
				customerId = selected.order.customerId,
				money = firstInstallment.money,
			),
		)
		val recorded = recordPaymentSessionService.execute(planId, selected.session.id, session.transactionId)

		return ActivatedPaymentPlan(
			planId = recorded.plan.id,
			planStatus = recorded.plan.status,
			paymentStatus = recorded.session.status,
			transactionId = session.transactionId,
			redirectUrl = checkNotNull(session.redirectUrl) { "First-payment session requires a redirect URL" },
		)
	}
}
