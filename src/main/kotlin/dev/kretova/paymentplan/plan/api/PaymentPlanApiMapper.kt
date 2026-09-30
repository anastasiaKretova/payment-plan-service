package dev.kretova.paymentplan.plan.api

import dev.kretova.paymentplan.common.api.toApiResponse
import dev.kretova.paymentplan.generated.model.InstallmentResponse
import dev.kretova.paymentplan.generated.model.InstallmentStatus
import dev.kretova.paymentplan.generated.model.PaymentPlanActivationResponse
import dev.kretova.paymentplan.generated.model.PaymentPlanResponse
import dev.kretova.paymentplan.generated.model.PaymentPlanStatus
import dev.kretova.paymentplan.generated.model.PaymentPlanSummaryResponse
import dev.kretova.paymentplan.generated.model.PaymentSessionResponse
import dev.kretova.paymentplan.generated.model.PaymentSessionStatus
import dev.kretova.paymentplan.generated.model.ScheduleType
import dev.kretova.paymentplan.plan.application.ActivatedPaymentPlan
import dev.kretova.paymentplan.plan.domain.Installment
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.SchedulePolicy
import dev.kretova.paymentplan.plan.domain.InstallmentStatus as DomainInstallmentStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus as DomainPaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.PaymentSessionStatus as DomainPaymentSessionStatus

internal fun PaymentPlan.toApiSummaryResponse(): PaymentPlanSummaryResponse = PaymentPlanSummaryResponse(
	id = id.value,
	scheduleType = scheduleType.toApiResponse(),
	status = status.toApiResponse(),
	installmentCount = installments.size,
)

internal fun PaymentPlan.toApiResponse(): PaymentPlanResponse = PaymentPlanResponse(
	id = id.value,
	orderId = orderId.value,
	scheduleType = scheduleType.toApiResponse(),
	status = status.toApiResponse(),
	installments = installments.map { installment -> installment.toApiResponse() },
)

internal fun ActivatedPaymentPlan.toApiResponse(): PaymentPlanActivationResponse = PaymentPlanActivationResponse(
	planId = planId.value,
	planStatus = planStatus.toApiResponse(),
	payment = PaymentSessionResponse(
		transactionId = transactionId,
		status = paymentStatus.toApiResponse(),
		redirectUrl = redirectUrl,
	),
)

private fun DomainPaymentSessionStatus.toApiResponse(): PaymentSessionStatus = when (this) {
	DomainPaymentSessionStatus.PENDING -> PaymentSessionStatus.PENDING
	DomainPaymentSessionStatus.SUCCEEDED -> PaymentSessionStatus.SUCCEEDED
	DomainPaymentSessionStatus.DECLINED -> PaymentSessionStatus.DECLINED
	DomainPaymentSessionStatus.CREATED -> error("A payment session creation response must be recorded before activation returns")
}

private fun Installment.toApiResponse(): InstallmentResponse = InstallmentResponse(
	id = id.value,
	sequenceNumber = sequenceNumber,
	money = money.toApiResponse(),
	dueDate = dueDate,
	status = status.toApiResponse(),
)

private fun SchedulePolicy.toApiResponse(): ScheduleType = when (this) {
	SchedulePolicy.PAY_IN_4_BIWEEKLY -> ScheduleType.PAY_IN_4_BIWEEKLY
	SchedulePolicy.PAY_IN_4_FOUR_WEEKLY -> ScheduleType.PAY_IN_4_FOUR_WEEKLY
	SchedulePolicy.PAY_IN_6_FOUR_WEEKLY -> ScheduleType.PAY_IN_6_FOUR_WEEKLY
}

private fun DomainPaymentPlanStatus.toApiResponse(): PaymentPlanStatus = when (this) {
	DomainPaymentPlanStatus.DRAFT -> PaymentPlanStatus.DRAFT
	DomainPaymentPlanStatus.SELECTED -> PaymentPlanStatus.SELECTED
	DomainPaymentPlanStatus.ACTIVE -> PaymentPlanStatus.ACTIVE
	DomainPaymentPlanStatus.COMPLETED -> PaymentPlanStatus.COMPLETED
	DomainPaymentPlanStatus.REJECTED -> PaymentPlanStatus.REJECTED
}

private fun DomainInstallmentStatus.toApiResponse(): InstallmentStatus = when (this) {
	DomainInstallmentStatus.SCHEDULED -> InstallmentStatus.SCHEDULED
	DomainInstallmentStatus.OVERDUE -> InstallmentStatus.OVERDUE
	DomainInstallmentStatus.PAID -> InstallmentStatus.PAID
}
