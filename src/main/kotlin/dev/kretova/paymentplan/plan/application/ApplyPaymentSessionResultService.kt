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
		val orderId = paymentSessionRepository.getOrderIdByExternalTransactionId(transactionId)
		val order = orderRepository.requireByIdForUpdate(orderId)
		val session = paymentSessionRepository.requireByExternalTransactionId(transactionId)
		val plan = paymentPlanRepository.requireByInstallmentId(session.installmentId)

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

		if (plan.getInstallment(session.installmentId).sequenceNumber > 1) {
			return finalizeLaterPayment(plan, session, result)
		}

		val plans = paymentPlanRepository.findAllByOrderId(order.id)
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
		paymentSessionRepository.save(session.succeed(clock.now()))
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

		val now = clock.now()
		paymentSessionRepository.save(session.decline(now))
		if (order.status == OrderStatus.NEW && !now.isBefore(order.expiresAt)) {
			orderRepository.save(order.expire(now))
		}
		return RecordedPaymentResult(session.transactionId, PaymentSessionStatus.DECLINED)
	}

	private fun finalizeLaterPayment(
		plan: PaymentPlan,
		session: PaymentSession,
		result: PaymentResult,
	): RecordedPaymentResult {
		if (plan.status != PaymentPlanStatus.ACTIVE) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_ACTIVE",
				message = "Only an ACTIVE plan can process a later payment result",
			)
		}
		val succeeded = result is PaymentResult.Succeeded
		if (result is PaymentResult.Succeeded && result.paymentMethodId != plan.paymentMethodId) {
			throw DomainConflictException(
				code = "PAYMENT_METHOD_ID_CONFLICT",
				message = "Payment method id differs from the one bound to the plan",
			)
		}
		val now = clock.now()
		paymentSessionRepository.save(if (succeeded) session.succeed(now) else session.decline(now))
		paymentPlanRepository.save(plan.recordLaterPayment(session.installmentId, succeeded))
		return RecordedPaymentResult(session.transactionId, result.toSessionStatus())
	}

	private fun PaymentResult.toSessionStatus(): PaymentSessionStatus = when (this) {
		is PaymentResult.Succeeded -> PaymentSessionStatus.SUCCEEDED
		PaymentResult.Declined -> PaymentSessionStatus.DECLINED
	}
}
