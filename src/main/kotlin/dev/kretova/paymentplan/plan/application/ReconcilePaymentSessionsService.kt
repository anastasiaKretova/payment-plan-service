package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionCursor
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import java.time.Duration

@Service
class ReconcilePaymentSessionsService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val paymentSessionGateway: PaymentSessionGateway,
	private val recordPaymentSessionService: RecordPaymentSessionService,
	private val applyPaymentSessionResultService: ApplyPaymentSessionResultService,
	private val clock: Clock,
	@Value("\${payment.reconciliation.minimum-age}") private val minimumAge: Duration,
) {
	private var cursor: PaymentSessionCursor? = null

	@Synchronized
	fun execute(batchSize: Int): Int {
		require(batchSize > 0) { "Reconciliation batch size must be positive" }
		val createdBefore = clock.now().minus(minimumAge)
		var sessions = paymentSessionRepository.findForReconciliation(
			createdBefore = createdBefore,
			batchSize = batchSize,
			after = cursor,
		)
		if (sessions.isEmpty() && cursor != null) {
			cursor = null
			sessions = paymentSessionRepository.findForReconciliation(createdBefore, batchSize, after = null)
		}
		sessions.forEach { session ->
			cursor = PaymentSessionCursor(session.createdAt, session.id)
			try {
				reconcile(session)
			} catch (error: Exception) {
				logger.warn("Payment session reconciliation failed for {}", session.id.value, error)
			}
		}
		return sessions.size
	}

	private fun reconcile(session: PaymentSession) {
		when (session.status) {
			PaymentSessionStatus.CREATED -> restartSession(session)
			PaymentSessionStatus.PENDING -> reconcilePendingSession(session)
			PaymentSessionStatus.DECLINED,
			PaymentSessionStatus.SUCCEEDED,
			-> Unit
		}
	}

	private fun restartSession(session: PaymentSession) {
		val planId = checkNotNull(paymentPlanRepository.findPlanIdByInstallmentId(session.installmentId)) {
			"Payment plan for installment ${session.installmentId.value} does not exist"
		}
		val plan = checkNotNull(paymentPlanRepository.findById(planId)) {
			"Payment plan ${planId.value} does not exist"
		}
		val order = checkNotNull(orderRepository.findById(plan.orderId)) {
			"Order ${plan.orderId.value} referenced by payment plan ${plan.id.value} does not exist"
		}
		val installment = checkNotNull(
			plan.installments.firstOrNull { installment -> installment.id == session.installmentId },
		) { "Installment ${session.installmentId.value} does not belong to payment plan ${plan.id.value}" }
		val started = paymentSessionGateway.start(
			StartPaymentSessionCommand(
				sessionId = session.id,
				orderId = order.id,
				planId = plan.id,
				installmentId = installment.id,
				customerId = order.customerId,
				money = installment.money,
			),
		)
		recordPaymentSessionService.execute(plan.id, session.id, started.transactionId)
	}

	private fun reconcilePendingSession(session: PaymentSession) {
		val transactionId = checkNotNull(session.externalTransactionId) {
			"PENDING payment session ${session.id.value} has no external transaction id"
		}
		val result = paymentSessionGateway.getResult(transactionId) ?: return
		applyPaymentSessionResultService.execute(transactionId, result)
	}

	private companion object {
		val logger = LoggerFactory.getLogger(ReconcilePaymentSessionsService::class.java)
	}
}
