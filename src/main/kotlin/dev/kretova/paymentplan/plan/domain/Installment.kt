package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.money.Money
import java.time.LocalDate

class Installment private constructor(
	val id: InstallmentId,
	val sequenceNumber: Int,
	val money: Money,
	val dueDate: LocalDate,
	val status: InstallmentStatus,
) {
	init {
		if (sequenceNumber < 1) {
			throw DomainValidationException(
				code = "INVALID_INSTALLMENT_SEQUENCE",
				message = "Installment sequence number must be positive",
			)
		}
	}

	fun pay(): Installment {
		if (status == InstallmentStatus.PAID) {
			return this
		}
		if (status !in setOf(InstallmentStatus.SCHEDULED, InstallmentStatus.OVERDUE)) {
			throw DomainConflictException(
				code = "INSTALLMENT_NOT_PAYABLE",
				message = "Only a SCHEDULED or OVERDUE installment can be paid",
			)
		}

		return Installment(id, sequenceNumber, money, dueDate, InstallmentStatus.PAID)
	}

	fun markOverdue(): Installment = when (status) {
		InstallmentStatus.SCHEDULED -> Installment(id, sequenceNumber, money, dueDate, InstallmentStatus.OVERDUE)
		InstallmentStatus.OVERDUE -> this
		InstallmentStatus.PAID -> throw DomainConflictException(
			code = "INSTALLMENT_ALREADY_PAID",
			message = "A PAID installment cannot become OVERDUE",
		)
	}

	companion object {
		fun scheduled(
			id: InstallmentId,
			sequenceNumber: Int,
			money: Money,
			dueDate: LocalDate,
		): Installment = Installment(id, sequenceNumber, money, dueDate, InstallmentStatus.SCHEDULED)

		fun restore(
			id: InstallmentId,
			sequenceNumber: Int,
			money: Money,
			dueDate: LocalDate,
			status: InstallmentStatus,
		): Installment = Installment(id, sequenceNumber, money, dueDate, status)
	}
}
