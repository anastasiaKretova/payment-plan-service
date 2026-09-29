package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.SchedulePolicy
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID

@Entity
@Table(name = "payment_plans")
class PaymentPlanEntity(
	@Id
	var id: UUID,

	@Column(name = "order_id", nullable = false)
	var orderId: UUID,

	@Enumerated(EnumType.STRING)
	@Column(name = "schedule_type", nullable = false)
	var scheduleType: SchedulePolicy,

	@Enumerated(EnumType.STRING)
	@Column(nullable = false)
	var status: PaymentPlanStatus,

	@Column(name = "payment_method_id", length = 255)
	var paymentMethodId: String?,
) {
	companion object {
		fun from(plan: PaymentPlan): PaymentPlanEntity = PaymentPlanEntity(
			id = plan.id.value,
			orderId = plan.orderId.value,
			scheduleType = plan.scheduleType,
			status = plan.status,
			paymentMethodId = plan.paymentMethodId,
		)
	}
}
