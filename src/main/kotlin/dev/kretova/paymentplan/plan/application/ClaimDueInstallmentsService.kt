package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.PaymentSession
import dev.kretova.paymentplan.plan.domain.PaymentSessionId
import dev.kretova.paymentplan.plan.domain.PaymentSessionRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalTime
import java.time.ZoneId

@Service
class ClaimDueInstallmentsService(
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentSessionRepository: PaymentSessionRepository,
	private val orderRepository: OrderRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(batchSize: Int): List<StartPaymentSessionCommand> {
		require(batchSize > 0) { "Collection batch size must be positive" }
		val now = clock.now()
		val moscowDateTime = now.atZone(MOSCOW_ZONE)
		if (moscowDateTime.toLocalTime() < LocalTime.of(2, 0)) return emptyList()
		val today = moscowDateTime.toLocalDate()

		return paymentPlanRepository.findDueInstallmentIdsForCollection(today, batchSize)
			.map { installmentId ->
				val plan = paymentPlanRepository.requireByInstallmentId(installmentId)
				val installment = plan.getInstallment(installmentId)
				val order = orderRepository.requireById(plan.orderId)
				val session = paymentSessionRepository.save(
					PaymentSession.createAutomatic(PaymentSessionId.new(), installmentId, now),
				)
				StartPaymentSessionCommand(
					sessionId = session.id,
					orderId = order.id,
					planId = plan.id,
					installmentId = installmentId,
					customerId = order.customerId,
					money = installment.money,
					paymentMethodId = checkNotNull(plan.paymentMethodId) { "ACTIVE plan has no payment method id" },
				)
			}
	}

	private companion object {
		val MOSCOW_ZONE: ZoneId = ZoneId.of("Europe/Moscow")
	}
}
