package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.order.domain.OrderId

class PaymentPlan private constructor(
	val id: PaymentPlanId,
	val orderId: OrderId,
	val scheduleType: SchedulePolicy,
	val status: PaymentPlanStatus,
	val paymentMethodId: String?,
	installments: List<Installment>,
) {
	val installments: List<Installment> = installments.toList()

	init {
		if ((status in setOf(PaymentPlanStatus.ACTIVE, PaymentPlanStatus.COMPLETED)) != (paymentMethodId != null) ||
			(paymentMethodId != null && (paymentMethodId.isBlank() || paymentMethodId.length > 255))
		) {
			throw DomainValidationException(
				code = "INVALID_PAYMENT_METHOD_ID",
				message = "An ACTIVE or COMPLETED payment plan must have a valid payment method id",
			)
		}
		if (status == PaymentPlanStatus.COMPLETED && installments.any { it.status != InstallmentStatus.PAID }) {
			throw DomainValidationException(
				code = "INCOMPLETE_PAYMENT_PLAN",
				message = "A COMPLETED payment plan must have all installments PAID",
			)
		}
	}

	fun getInstallment(id: InstallmentId): Installment =
		checkNotNull(installments.firstOrNull { installment -> installment.id == id }) {
			"Installment ${id.value} does not belong to payment plan ${this.id.value}"
		}

	fun select(): PaymentPlan {
		if (status != PaymentPlanStatus.DRAFT) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_DRAFT",
				message = "Only a DRAFT payment plan can be selected",
			)
		}

		return PaymentPlan(id, orderId, scheduleType, PaymentPlanStatus.SELECTED, null, installments)
	}

	fun activateAfterFirstPayment(paymentMethodId: String): PaymentPlan {
		if (status != PaymentPlanStatus.SELECTED) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_SELECTED",
				message = "Only a SELECTED payment plan can become active",
			)
		}

		val paidInstallments = installments.mapIndexed { index, installment ->
			if (index == 0) installment.pay() else installment
		}
		return PaymentPlan(id, orderId, scheduleType, PaymentPlanStatus.ACTIVE, paymentMethodId, paidInstallments)
	}

	fun recordLaterPayment(installmentId: InstallmentId, succeeded: Boolean): PaymentPlan {
		if (status != PaymentPlanStatus.ACTIVE) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_ACTIVE",
				message = "Only an ACTIVE payment plan can process a later installment",
			)
		}
		val installment = getInstallment(installmentId)
		if (installment.sequenceNumber == 1) {
			throw DomainConflictException(
				code = "NOT_LATER_INSTALLMENT",
				message = "The first installment is processed during plan activation",
			)
		}
		val updated = installments.map { current ->
			if (current.id != installmentId) current else if (succeeded) current.pay() else current.markOverdue()
		}
		val updatedStatus = if (updated.all { it.status == InstallmentStatus.PAID }) {
			PaymentPlanStatus.COMPLETED
		} else {
			PaymentPlanStatus.ACTIVE
		}
		return PaymentPlan(id, orderId, scheduleType, updatedStatus, paymentMethodId, updated)
	}

	fun reject(): PaymentPlan {
		if (status == PaymentPlanStatus.REJECTED) {
			return this
		}
		if (status != PaymentPlanStatus.DRAFT) {
			throw DomainConflictException(
				code = "PAYMENT_PLAN_NOT_DRAFT",
				message = "Only a DRAFT payment plan can be rejected",
			)
		}

		return PaymentPlan(id, orderId, scheduleType, PaymentPlanStatus.REJECTED, null, installments)
	}

	companion object {
		fun draft(
			id: PaymentPlanId,
			orderId: OrderId,
			scheduleType: SchedulePolicy,
			installments: List<Installment>,
		): PaymentPlan {
			validateSchedule(scheduleType, installments)
			return PaymentPlan(id, orderId, scheduleType, PaymentPlanStatus.DRAFT, null, installments)
		}

		fun restore(
			id: PaymentPlanId,
			orderId: OrderId,
			scheduleType: SchedulePolicy,
			status: PaymentPlanStatus,
			paymentMethodId: String?,
			installments: List<Installment>,
		): PaymentPlan {
			validateSchedule(scheduleType, installments)
			return PaymentPlan(id, orderId, scheduleType, status, paymentMethodId, installments)
		}

		private fun validateSchedule(scheduleType: SchedulePolicy, installments: List<Installment>) {
			if (installments.size != scheduleType.installmentCount) {
				throw DomainValidationException(
					code = "INVALID_INSTALLMENT_COUNT",
					message = "Plan ${scheduleType.name} must contain ${scheduleType.installmentCount} installments",
				)
			}

			val expectedSequence = 1..scheduleType.installmentCount
			if (installments.map(Installment::sequenceNumber) != expectedSequence.toList()) {
				throw DomainValidationException(
					code = "INVALID_INSTALLMENT_SEQUENCE",
					message = "Installments must have an uninterrupted sequence starting at 1",
				)
			}

			val firstDueDate = installments.first().dueDate
			val expectedDueDates = (0..<scheduleType.installmentCount).map { index ->
				firstDueDate.plusDays(index * scheduleType.intervalDays)
			}
			if (installments.map(Installment::dueDate) != expectedDueDates) {
				throw DomainValidationException(
					code = "INVALID_INSTALLMENT_DATES",
					message = "Installment dates must follow the ${scheduleType.intervalDays}-day schedule interval",
				)
			}

			if (installments.map { installment -> installment.money.currencyCode }.distinct().size != 1) {
				throw DomainValidationException(
					code = "INSTALLMENT_CURRENCY_MISMATCH",
					message = "All plan installments must use the same currency",
				)
			}
		}
	}
}
