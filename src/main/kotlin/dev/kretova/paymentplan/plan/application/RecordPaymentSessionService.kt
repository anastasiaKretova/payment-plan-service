package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class RecordedPaymentSessionStart(
	val plan: PaymentPlan,
	val session: PaymentSession,
)

@Service
class RecordPaymentSessionService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(planId: PaymentPlanId, sessionId: PaymentSessionId, transactionId: String): RecordedPaymentSessionStart {
		val orderId = paymentPlanRepository.getOrderIdByPlanId(planId)
		val order = orderRepository.requireByIdForUpdate(orderId)

		val plan = paymentPlanRepository.requireById(planId)
		val session = paymentSessionRepository.requireById(sessionId)
		val installment = plan.getInstallment(session.installmentId)
		// The provider call ran outside the order lock and may have crossed the checkout deadline.
		if (installment.sequenceNumber == 1 && session.status == PaymentSessionStatus.CREATED) {
			order.requirePaymentCanStart(clock.now())
		}
		if (session.externalTransactionId == transactionId &&
			(session.status == PaymentSessionStatus.SUCCEEDED || session.status == PaymentSessionStatus.DECLINED)
		) {
			return RecordedPaymentSessionStart(plan, session)
		}
		val expectedStatus = if (installment.sequenceNumber == 1) PaymentPlanStatus.SELECTED else PaymentPlanStatus.ACTIVE
		if (plan.status != expectedStatus) {
			throw DomainConflictException(
				code = if (installment.sequenceNumber == 1) "PAYMENT_PLAN_NOT_SELECTED" else "PAYMENT_PLAN_NOT_ACTIVE",
				message = "The payment plan must be $expectedStatus before this payment can start",
			)
		}

		val recordedSession = paymentSessionRepository.save(session.markPending(transactionId))
		return RecordedPaymentSessionStart(plan, recordedSession)
	}

}
