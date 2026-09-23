package dev.kretova.paymentplan.plan.domain

enum class SchedulePolicy(
	val installmentCount: Int,
	val intervalDays: Long,
) {
	PAY_IN_4_BIWEEKLY(installmentCount = 4, intervalDays = 14),
	PAY_IN_4_FOUR_WEEKLY(installmentCount = 4, intervalDays = 28),
	PAY_IN_6_FOUR_WEEKLY(installmentCount = 6, intervalDays = 28),
}
