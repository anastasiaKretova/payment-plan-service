package dev.kretova.paymentplan.order.api

import dev.kretova.paymentplan.common.api.toApiResponse
import dev.kretova.paymentplan.generated.model.CreatedOrderResponse
import dev.kretova.paymentplan.generated.model.OrderResponse
import dev.kretova.paymentplan.generated.model.OrderStatus
import dev.kretova.paymentplan.order.application.CreatedOrder
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderStatus as DomainOrderStatus
import dev.kretova.paymentplan.plan.api.toApiSummaryResponse
import java.time.ZoneOffset

internal fun CreatedOrder.toApiResponse(): CreatedOrderResponse = CreatedOrderResponse(
	order = order.toApiResponse(),
	plans = plans.map { plan -> plan.toApiSummaryResponse() },
)

internal fun Order.toApiResponse(): OrderResponse = OrderResponse(
	id = id.value,
	externalId = externalId.value,
	customerId = customerId.value,
	money = money.toApiResponse(),
	status = status.toApiResponse(),
	createdAt = createdAt.atOffset(ZoneOffset.UTC),
	expiresAt = expiresAt.atOffset(ZoneOffset.UTC),
)

private fun DomainOrderStatus.toApiResponse(): OrderStatus = when (this) {
	DomainOrderStatus.NEW -> OrderStatus.NEW
	DomainOrderStatus.APPROVED -> OrderStatus.APPROVED
	DomainOrderStatus.EXPIRED -> OrderStatus.EXPIRED
}
