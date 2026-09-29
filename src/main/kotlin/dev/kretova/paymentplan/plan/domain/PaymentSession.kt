package dev.kretova.paymentplan.plan.domain

import dev.kretova.paymentplan.common.error.DomainConflictException
import dev.kretova.paymentplan.common.error.DomainValidationException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class PaymentSession private constructor(
	val id: PaymentSessionId,
	val installmentId: InstallmentId,
	val externalTransactionId: String?,
	val status: PaymentSessionStatus,
	val createdAt: Instant,
	val completedAt: Instant?,
	val automaticAttemptDate: LocalDate?,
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
		if ((status in setOf(PaymentSessionStatus.SUCCEEDED, PaymentSessionStatus.DECLINED)) != (completedAt != null)) {
			throw DomainValidationException(
				code = "INVALID_PAYMENT_SESSION_STATE",
				message = "Only a terminal payment session must have a completion time",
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

		return PaymentSession(id, installmentId, transactionId, PaymentSessionStatus.PENDING, createdAt, null, automaticAttemptDate)
	}

	fun succeed(at: Instant): PaymentSession = complete(PaymentSessionStatus.SUCCEEDED, at)

	fun decline(at: Instant): PaymentSession = complete(PaymentSessionStatus.DECLINED, at)

	private fun complete(targetStatus: PaymentSessionStatus, at: Instant): PaymentSession {
		if (status == targetStatus) {
			return this
		}
		if (status != PaymentSessionStatus.PENDING) {
			throw DomainConflictException(
				code = "PAYMENT_SESSION_NOT_PENDING",
				message = "Only a PENDING payment session can be completed",
			)
		}

		return PaymentSession(id, installmentId, externalTransactionId, targetStatus, createdAt, at, automaticAttemptDate)
	}

	companion object {
		fun create(
			id: PaymentSessionId,
			installmentId: InstallmentId,
			createdAt: Instant,
		): PaymentSession = PaymentSession(id, installmentId, null, PaymentSessionStatus.CREATED, createdAt, null, null)

		fun createAutomatic(
			id: PaymentSessionId,
			installmentId: InstallmentId,
			createdAt: Instant,
		): PaymentSession = PaymentSession(
			id,
			installmentId,
			null,
			PaymentSessionStatus.CREATED,
			createdAt,
			null,
			createdAt.atZone(MOSCOW_ZONE).toLocalDate(),
		)

		fun restore(
			id: PaymentSessionId,
			installmentId: InstallmentId,
			externalTransactionId: String?,
			status: PaymentSessionStatus,
			createdAt: Instant,
			completedAt: Instant?,
			automaticAttemptDate: LocalDate?,
		): PaymentSession = PaymentSession(id, installmentId, externalTransactionId, status, createdAt, completedAt, automaticAttemptDate)

		private val MOSCOW_ZONE: ZoneId = ZoneId.of("Europe/Moscow")
	}
}
