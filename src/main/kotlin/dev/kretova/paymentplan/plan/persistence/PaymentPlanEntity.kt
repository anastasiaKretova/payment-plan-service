package dev.kretova.paymentplan.plan.persistence

import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanStatus
import dev.kretova.paymentplan.plan.domain.SchedulePolicy
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.Id
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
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
	@OneToMany(mappedBy = "plan", cascade = [CascadeType.PERSIST, CascadeType.MERGE])
	@OrderBy("sequenceNumber ASC")
	var installments: MutableList<InstallmentEntity> = mutableListOf()
		protected set

	fun toDomain(): PaymentPlan = PaymentPlan.restore(
		id = PaymentPlanId(id),
		orderId = OrderId(orderId),
		scheduleType = scheduleType,
		status = status,
		paymentMethodId = paymentMethodId,
		installments = installments.map(InstallmentEntity::toDomain),
	)

	companion object {
		fun from(plan: PaymentPlan): PaymentPlanEntity = PaymentPlanEntity(
			id = plan.id.value,
			orderId = plan.orderId.value,
			scheduleType = plan.scheduleType,
			status = plan.status,
			paymentMethodId = plan.paymentMethodId,
		).apply {
			plan.installments.mapTo(installments) { InstallmentEntity.from(this, it) }
		}
	}
}
