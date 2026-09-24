package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.common.error.UnauthorizedException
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
import org.springframework.beans.factory.annotation.Value
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

enum class PaymentResult {
	SUCCEEDED,
	DECLINED,
}

data class RecordedPaymentResult(
	val transactionId: String,
	val status: PaymentSessionStatus,
)

@Service
class RecordPaymentSessionResultService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
	@Value("\${payment.callback.token}") private val expectedToken: String,
) {
	@Transactional
	fun execute(token: String, transactionId: String, result: PaymentResult): RecordedPaymentResult {
		validateToken(token)
		val initialSession = paymentSessionRepository.findByExternalTransactionId(transactionId)
			?: throw sessionNotFound(transactionId)
		val planId = paymentPlanRepository.findPlanIdByInstallmentId(initialSession.installmentId)
			?: throw DomainNotFoundException(
				code = "PAYMENT_PLAN_NOT_FOUND",
				message = "Payment plan for installment ${initialSession.installmentId.value} was not found",
			)
		val orderId = paymentPlanRepository.findOrderIdByPlanId(planId)
			?: throw DomainNotFoundException(
				code = "ORDER_NOT_FOUND",
				message = "Order for payment plan ${planId.value} was not found",
			)
		val order = checkNotNull(orderRepository.findByIdForUpdate(orderId)) {
			"Order ${orderId.value} referenced by payment plan ${planId.value} does not exist"
		}
		val session = paymentSessionRepository.findByExternalTransactionId(transactionId)
			?: throw sessionNotFound(transactionId)

		val targetStatus = result.toSessionStatus()
		if (session.status == targetStatus) {
			return RecordedPaymentResult(transactionId, session.status)
		}

		val plans = paymentPlanRepository.findAllByOrderId(order.id)
		val selectedPlan = plans.firstOrNull { plan -> plan.id == planId }
			?: throw DomainNotFoundException(
				code = "PAYMENT_PLAN_NOT_FOUND",
				message = "Payment plan ${planId.value} was not found",
			)
		if (session.installmentId != selectedPlan.installments.first().id) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_NOT_FIRST_INSTALLMENT",
				message = "Only the first installment session can approve an order",
			)
		}

		return when (result) {
			PaymentResult.SUCCEEDED -> finalizeSuccess(order, plans, selectedPlan.id, session)
			PaymentResult.DECLINED -> finalizeDecline(order, session)
		}
	}

	private fun finalizeSuccess(
		order: Order,
		plans: List<PaymentPlan>,
		selectedPlanId: PaymentPlanId,
		session: PaymentSession,
	): RecordedPaymentResult {
		if (order.status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "Only a NEW order can process its first successful payment",
			)
		}

		val updatedPlans = plans.map { plan ->
			when {
				plan.id == selectedPlanId -> plan.activateAfterFirstPayment()
				plan.status == PaymentPlanStatus.DRAFT -> plan.reject()
				else -> plan
			}
		}
		paymentSessionRepository.save(session.succeed())
		paymentPlanRepository.saveAll(updatedPlans)
		orderRepository.save(order.approve())
		return RecordedPaymentResult(session.transactionId(), PaymentSessionStatus.SUCCEEDED)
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
		return RecordedPaymentResult(session.transactionId(), PaymentSessionStatus.DECLINED)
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

	private fun sessionNotFound(transactionId: String) = DomainNotFoundException(
		code = "PAYMENT_SESSION_NOT_FOUND",
		message = "Payment session for transaction $transactionId was not found",
	)

	private fun PaymentSession.transactionId(): String = requireNotNull(externalTransactionId) {
		"A terminal payment session must have an external transaction id"
	}

	private fun PaymentResult.toSessionStatus(): PaymentSessionStatus = when (this) {
		PaymentResult.SUCCEEDED -> PaymentSessionStatus.SUCCEEDED
		PaymentResult.DECLINED -> PaymentSessionStatus.DECLINED
	}
}
