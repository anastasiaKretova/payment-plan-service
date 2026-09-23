package dev.kretova.paymentplan.order.api

import dev.kretova.paymentplan.generated.api.OrdersApi
import dev.kretova.paymentplan.generated.model.CreateOrderRequest
import dev.kretova.paymentplan.generated.model.CreatedOrderResponse
import dev.kretova.paymentplan.generated.model.OrderResponse
import dev.kretova.paymentplan.generated.model.PaymentPlanSummaryResponse
import dev.kretova.paymentplan.order.application.CreateOrderCommand
import dev.kretova.paymentplan.order.application.CreateOrderService
import dev.kretova.paymentplan.order.application.GetOrderService
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.plan.api.toApiSummaryResponse
import dev.kretova.paymentplan.plan.application.ListOrderPlansService
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

@RestController
class OrderController(
	private val createOrderService: CreateOrderService,
	private val getOrderService: GetOrderService,
	private val listOrderPlansService: ListOrderPlansService,
) : OrdersApi {
	override fun createOrder(createOrderRequest: CreateOrderRequest): CreatedOrderResponse {
		val result = createOrderService.execute(
			CreateOrderCommand(
				externalId = createOrderRequest.externalId,
				customerId = createOrderRequest.customerId,
				amount = createOrderRequest.money.amount,
				currency = createOrderRequest.money.currency,
			),
		)
		return result.toApiResponse()
	}

	override fun getOrder(orderId: UUID): OrderResponse =
		getOrderService.execute(OrderId(orderId)).toApiResponse()

	override fun listOrderPlans(orderId: UUID): List<PaymentPlanSummaryResponse> =
		listOrderPlansService.execute(OrderId(orderId)).map { plan -> plan.toApiSummaryResponse() }
}
