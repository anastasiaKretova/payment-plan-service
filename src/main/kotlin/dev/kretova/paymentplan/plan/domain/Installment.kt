package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.money.Money
import java.time.LocalDate

class Installment private constructor(
	val id: InstallmentId,
	val sequenceNumber: Int,
	val money: Money,
	val dueDate: LocalDate,
	val status: InstallmentStatus,
	val externalTransactionId: String?,
) {
	init {
		if (sequenceNumber < 1) {
			throw DomainValidationException(
				code = "INVALID_INSTALLMENT_SEQUENCE",
				message = "Installment sequence number must be positive",
			)
		}

		if ((status == InstallmentStatus.PENDING) != (externalTransactionId != null)) {
			throw DomainValidationException(
				code = "INVALID_INSTALLMENT_PAYMENT_STATE",
				message = "A PENDING installment must have an external transaction id",
			)
		}
	}

	fun startPayment(transactionId: String): Installment {
		if (transactionId.isBlank()) {
			throw DomainValidationException(
				code = "EMPTY_EXTERNAL_TRANSACTION_ID",
				message = "External transaction id must not be blank",
			)
		}

		if (status == InstallmentStatus.PENDING && externalTransactionId == transactionId) {
			return this
		}

		if (status != InstallmentStatus.SCHEDULED) {
			throw DomainConflictException(
				code = "INSTALLMENT_PAYMENT_ALREADY_STARTED",
				message = "Payment for installment $sequenceNumber has already been started",
			)
		}

		return Installment(id, sequenceNumber, money, dueDate, InstallmentStatus.PENDING, transactionId)
	}

	companion object {
		fun scheduled(
			id: InstallmentId,
			sequenceNumber: Int,
			money: Money,
			dueDate: LocalDate,
		): Installment = Installment(id, sequenceNumber, money, dueDate, InstallmentStatus.SCHEDULED, null)

		fun restore(
			id: InstallmentId,
			sequenceNumber: Int,
			money: Money,
			dueDate: LocalDate,
			status: InstallmentStatus,
			externalTransactionId: String?,
		): Installment = Installment(id, sequenceNumber, money, dueDate, status, externalTransactionId)
	}
}
