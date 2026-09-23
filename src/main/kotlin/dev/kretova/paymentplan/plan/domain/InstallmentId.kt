package dev.kretova.paymentplan.plan.domain

import java.util.UUID

@JvmInline
value class InstallmentId(val value: UUID) {
	companion object {
		fun new(): InstallmentId = InstallmentId(UUID.randomUUID())
	}
}
