package dev.kretova.paymentplan.plan.domain

import java.time.Instant
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertSame

class PaymentSessionTest {
	@Test
	fun `creates separate sessions for separate payment attempts`() {
		val installmentId = InstallmentId.new()
		val first = PaymentSession.create(PaymentSessionId.new(), installmentId, Instant.parse("2026-09-24T10:00:00Z"))
		val second = PaymentSession.create(PaymentSessionId.new(), installmentId, Instant.parse("2026-09-24T10:01:00Z"))

		assertNotEquals(first.id, second.id)
		assertEquals(installmentId, first.installmentId)
		assertEquals(PaymentSessionStatus.CREATED, first.status)
		assertNull(first.externalTransactionId)
		assertNull(first.automaticAttemptDate)
	}

	@Test
	fun `automatic session keeps its Moscow attempt date through completion`() {
		val created = PaymentSession.createAutomatic(
			PaymentSessionId.new(),
			InstallmentId.new(),
			Instant.parse("2026-10-12T23:00:00Z"),
		)
		val pending = created.markPending("automatic-42")
		val declined = pending.decline(Instant.parse("2026-10-13T10:00:00Z"))

		assertEquals(LocalDate.parse("2026-10-13"), created.automaticAttemptDate)
		assertEquals(created.automaticAttemptDate, pending.automaticAttemptDate)
		assertEquals(created.automaticAttemptDate, declined.automaticAttemptDate)
	}

	@Test
	fun `records neighboring transaction without changing installment`() {
		val created = PaymentSession.create(
			PaymentSessionId.new(),
			InstallmentId.new(),
			Instant.parse("2026-09-24T10:00:00Z"),
		)

		val pending = created.markPending("transaction-42")

		assertEquals(PaymentSessionStatus.PENDING, pending.status)
		assertEquals("transaction-42", pending.externalTransactionId)
	}

	@Test
	fun `completes pending session with terminal result`() {
		val pending = PaymentSession.create(
			PaymentSessionId.new(),
			InstallmentId.new(),
			Instant.parse("2026-09-24T10:00:00Z"),
		).markPending("transaction-42")

		val completedAt = Instant.parse("2026-09-24T10:02:00Z")
		val succeeded = pending.succeed(completedAt)
		assertEquals(PaymentSessionStatus.SUCCEEDED, succeeded.status)
		assertEquals(completedAt, succeeded.completedAt)
		assertEquals(PaymentSessionStatus.DECLINED, pending.decline(completedAt).status)
		assertSame(succeeded, succeeded.succeed(completedAt))
	}
}
