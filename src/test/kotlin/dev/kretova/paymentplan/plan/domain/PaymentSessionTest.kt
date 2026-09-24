package dev.kretova.paymentplan.plan.domain

import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull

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
}
