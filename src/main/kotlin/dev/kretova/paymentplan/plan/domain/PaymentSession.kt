package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainValidationException
import java.time.Instant

class PaymentSession private constructor(
	val id: PaymentSessionId,
	val installmentId: InstallmentId,
	val externalTransactionId: String?,
	val status: PaymentSessionStatus,
	val createdAt: Instant,
) {
	val transactionId: String
		get() = checkNotNull(externalTransactionId) {
			"Payment session ${id.value} has no external transaction id"
		}

	init {
		if ((status == PaymentSessionStatus.CREATED) != (externalTransactionId == null)) {
			throw DomainValidationException(
				code = "INVALID_PAYMENT_SESSION_STATE",
				message = "Only a CREATED payment session may omit an external transaction id",
			)
		}
	}

	fun markPending(transactionId: String): PaymentSession {
		if (transactionId.isBlank()) {
			throw DomainValidationException(
				code = "EMPTY_EXTERNAL_TRANSACTION_ID",
				message = "External transaction id must not be blank",
			)
		}

		if (status == PaymentSessionStatus.PENDING && externalTransactionId == transactionId) {
			return this
		}
		if (status != PaymentSessionStatus.CREATED) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_ALREADY_STARTED",
				message = "Payment session ${id.value} has already been started",
			)
		}

		return PaymentSession(id, installmentId, transactionId, PaymentSessionStatus.PENDING, createdAt)
	}

	fun succeed(): PaymentSession = complete(PaymentSessionStatus.SUCCEEDED)

	fun decline(): PaymentSession = complete(PaymentSessionStatus.DECLINED)

	private fun complete(targetStatus: PaymentSessionStatus): PaymentSession {
		if (status == targetStatus) {
			return this
		}
		if (status != PaymentSessionStatus.PENDING) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_NOT_PENDING",
				message = "Only a PENDING payment session can be completed",
			)
		}

		return PaymentSession(id, installmentId, externalTransactionId, targetStatus, createdAt)
	}

	companion object {
		fun create(
			id: PaymentSessionId,
			installmentId: InstallmentId,
			createdAt: Instant,
		): PaymentSession = PaymentSession(id, installmentId, null, PaymentSessionStatus.CREATED, createdAt)

		fun restore(
			id: PaymentSessionId,
			installmentId: InstallmentId,
			externalTransactionId: String?,
			status: PaymentSessionStatus,
			createdAt: Instant,
		): PaymentSession = PaymentSession(id, installmentId, externalTransactionId, status, createdAt)
	}
}
