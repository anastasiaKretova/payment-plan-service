package dev.kretova.paymentplan.plan.application

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class GetPaymentPlanService(
	private val paymentPlanRepository: PaymentPlanRepository,
) {
	@Transactional(readOnly = true)
	fun execute(planId: PaymentPlanId): PaymentPlan =
		paymentPlanRepository.findById(planId)
			?: throw DomainNotFoundException(
				code = "PAYMENT_PLAN_NOT_FOUND",
				message = "Payment plan ${planId.value} was not found",
			)
}
