package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class ApplyPaymentSessionResultService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(transactionId: String, result: PaymentResult): RecordedPaymentResult {
		val initialSession = paymentSessionRepository.getByExternalTransactionId(transactionId)
		val plan = paymentPlanRepository.requireByInstallmentId(initialSession.installmentId)
		val order = orderRepository.requireByIdForUpdate(plan.orderId)
		val session = paymentSessionRepository.requireByExternalTransactionId(transactionId)

		val targetStatus = result.toSessionStatus()
		if (session.status == targetStatus) {
			if (result is PaymentResult.Succeeded && plan.paymentMethodId != result.paymentMethodId) {
				throw DomainConflictException(
					code = "PAYMENT_METHOD_ID_CONFLICT",
					message = "A successful payment session has already been recorded with another payment method id",
				)
			}
			return RecordedPaymentResult(transactionId, session.status)
		}

		val plans = paymentPlanRepository.findAllByOrderId(order.id)
		if (session.installmentId != plan.installments.first().id) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_NOT_FIRST_INSTALLMENT",
				message = "Only the first installment session can approve an order",
			)
		}

		return when (result) {
			is PaymentResult.Succeeded -> finalizeSuccess(order, plans, plan.id, session, result.paymentMethodId)
			PaymentResult.Declined -> finalizeDecline(order, session)
		}
	}

	private fun finalizeSuccess(
		order: Order,
		plans: List<PaymentPlan>,
		selectedPlanId: PaymentPlanId,
		session: PaymentSession,
		paymentMethodId: String,
	): RecordedPaymentResult {
		if (order.status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "Only a NEW order can process its first successful payment",
			)
		}

		val updatedPlans = plans.map { plan ->
			when {
				plan.id == selectedPlanId -> plan.activateAfterFirstPayment(paymentMethodId)
				plan.status == PaymentPlanStatus.DRAFT -> plan.reject()
				else -> plan
			}
		}
		paymentSessionRepository.save(session.succeed())
		paymentPlanRepository.saveAll(updatedPlans)
		orderRepository.save(order.approve())
		return RecordedPaymentResult(session.transactionId, PaymentSessionStatus.SUCCEEDED)
	}

	private fun finalizeDecline(
		order: Order,
		session: PaymentSession,
	): RecordedPaymentResult {
		if (order.status == OrderStatus.APPROVED) {
			throw DomainConflictException(
				code = "ORDER_ALREADY_APPROVED",
				message = "A declined first-payment result cannot be applied to an approved order",
			)
		}

		paymentSessionRepository.save(session.decline())
		val now = clock.now()
		if (order.status == OrderStatus.NEW && !now.isBefore(order.expiresAt)) {
			orderRepository.save(order.expire(now))
		}
		return RecordedPaymentResult(session.transactionId, PaymentSessionStatus.DECLINED)
	}

	private fun PaymentResult.toSessionStatus(): PaymentSessionStatus = when (this) {
		is PaymentResult.Succeeded -> PaymentSessionStatus.SUCCEEDED
		PaymentResult.Declined -> PaymentSessionStatus.DECLINED
	}
}
