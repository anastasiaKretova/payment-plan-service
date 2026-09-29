package dev.kretova.paymentplan.plan.application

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
		paymentPlanRepository.getById(planId)
}
