package dev.kretova.paymentplan.plan.api

import dev.kretova.paymentplan.generated.api.PlansApi
import dev.kretova.paymentplan.generated.model.PaymentPlanResponse
import dev.kretova.paymentplan.plan.application.GetPaymentPlanService
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class PaymentPlanController(
	private val getPaymentPlanService: GetPaymentPlanService,
) : PlansApi {
	override fun getPaymentPlan(planId: UUID): PaymentPlanResponse =
		getPaymentPlanService.execute(PaymentPlanId(planId)).toApiResponse()
}
