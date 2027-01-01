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
import java.time.Instant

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
	private var scanCreatedBefore: Instant? = null

	@Synchronized
	fun execute(batchSize: Int): Int {
		require(batchSize > 0) { "Reconciliation batch size must be positive" }
		val createdBefore = scanCreatedBefore ?: clock.now().minus(minimumAge).also { scanCreatedBefore = it }
		var sessions = paymentSessionRepository.findForReconciliation(
			createdBefore = createdBefore,
			batchSize = batchSize,
			after = cursor,
		)
		if (sessions.isEmpty()) {
			val wrapped = cursor != null
			cursor = null
			scanCreatedBefore = null
			if (wrapped) {
				val nextCreatedBefore = clock.now().minus(minimumAge)
				sessions = paymentSessionRepository.findForReconciliation(nextCreatedBefore, batchSize, after = null)
				if (sessions.isNotEmpty()) scanCreatedBefore = nextCreatedBefore
			}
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
			PaymentSessionStatus.CREATED -> restartAutomaticCollection(session)
			PaymentSessionStatus.PENDING -> reconcilePendingSession(session)
			PaymentSessionStatus.DECLINED,
			PaymentSessionStatus.SUCCEEDED,
			-> Unit
		}
	}

	private fun restartAutomaticCollection(session: PaymentSession) {
		val plan = paymentPlanRepository.requireByInstallmentId(session.installmentId)
		val order = orderRepository.requireById(plan.orderId)
		val installment = plan.getInstallment(session.installmentId)
		val started = paymentSessionGateway.start(
			StartPaymentSessionCommand(
				sessionId = session.id,
				orderId = order.id,
				planId = plan.id,
				installmentId = installment.id,
				customerId = order.customerId,
				money = installment.money,
				paymentMethodId = checkNotNull(plan.paymentMethodId) { "Automatic collection requires a saved payment method" },
			),
		)
		recordPaymentSessionService.execute(plan.id, session.id, started.transactionId)
	}

	private fun reconcilePendingSession(session: PaymentSession) {
		val transactionId = session.transactionId
		val result = paymentSessionGateway.getResult(transactionId) ?: return
		applyPaymentSessionResultService.execute(transactionId, result)
	}

	private companion object {
		val logger = LoggerFactory.getLogger(ReconcilePaymentSessionsService::class.java)
	}
}
