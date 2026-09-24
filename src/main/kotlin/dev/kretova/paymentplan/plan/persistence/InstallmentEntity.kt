package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.plan.domain.Installment
import dev.kretova.paymentplan.plan.domain.InstallmentId
import dev.kretova.paymentplan.plan.domain.InstallmentStatus
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

@Entity
@Table(name = "installments")
class InstallmentEntity(
	@Id
	var id: UUID,

	@Column(name = "plan_id", nullable = false)
	var planId: UUID,

	@Column(name = "sequence_number", nullable = false)
	var sequenceNumber: Int,

	@Column(nullable = false, precision = 19, scale = 2)
	var amount: BigDecimal,

	@Column(nullable = false, length = 3)
	var currency: String,

	@Column(name = "due_date", nullable = false)
	var dueDate: LocalDate,

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	var status: InstallmentStatus,

	@Column(name = "external_transaction_id")
	var externalTransactionId: String?,
) {
	fun toDomain(): Installment = Installment.restore(
		id = InstallmentId(id),
		sequenceNumber = sequenceNumber,
		money = Money.of(amount, currency),
		dueDate = dueDate,
		status = status,
		externalTransactionId = externalTransactionId,
	)

	companion object {
		fun from(planId: PaymentPlanId, installment: Installment): InstallmentEntity = InstallmentEntity(
			id = installment.id.value,
			planId = planId.value,
			sequenceNumber = installment.sequenceNumber,
			amount = installment.money.amount,
			currency = installment.money.currencyCode,
			dueDate = installment.dueDate,
			status = installment.status,
			externalTransactionId = installment.externalTransactionId,
		)
	}
}
