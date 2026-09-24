package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.order.domain.OrderStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

data class SelectedPaymentPlan(
	val order: Order,
	val plan: PaymentPlan,
	val session: PaymentSession,
)

@Service
class SelectPaymentPlanService(
	private val orderRepository: OrderRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(planId: PaymentPlanId): SelectedPaymentPlan {
		val orderId = paymentPlanRepository.findOrderIdByPlanId(planId)
			?: throw planNotFound(planId)
		val order = orderRepository.findByIdForUpdate(orderId)
			?: throw DomainNotFoundException(
				code = "ORDER_NOT_FOUND",
				message = "Order ${orderId.value} was not found",
			)

		if (order.status != OrderStatus.NEW) {
			throw DomainConflictException(
				code = "ORDER_NOT_NEW",
				message = "A payment plan can only be selected for a NEW order",
			)
		}
		val now = clock.now()
		if (!now.isBefore(order.expiresAt)) {
			throw DomainConflictException(
				code = "ORDER_OFFER_EXPIRED",
				message = "The order payment offer has expired",
			)
		}

		val plans = paymentPlanRepository.findAllByOrderId(order.id)
		val target = plans.firstOrNull { plan -> plan.id == planId }
			?: throw planNotFound(planId)

		val selected = if (target.status == PaymentPlanStatus.SELECTED) {
			target
		} else {
			if (plans.any { plan ->
					plan.id != planId && plan.status in setOf(PaymentPlanStatus.SELECTED, PaymentPlanStatus.ACTIVE)
				}
			) {
				throw DomainConflictException(
					code = "PAYMENT_PLAN_ALREADY_SELECTED",
					message = "Another payment plan has already been selected for this order",
				)
			}
			target.select().also(paymentPlanRepository::save)
		}

		val firstInstallment = selected.installments.first()
		val session = paymentSessionRepository.findInProgressByInstallmentId(firstInstallment.id)
			?: PaymentSession.create(
				id = PaymentSessionId.new(),
				installmentId = firstInstallment.id,
				createdAt = now,
			).also(paymentSessionRepository::save)

		return SelectedPaymentPlan(order, selected, session)
	}

	private fun planNotFound(planId: PaymentPlanId) = DomainNotFoundException(
		code = "PAYMENT_PLAN_NOT_FOUND",
		message = "Payment plan ${planId.value} was not found",
	)
}
