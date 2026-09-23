package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainValidationException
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
