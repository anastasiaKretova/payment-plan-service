package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.ExternalOrderId
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderExpirationTaskRepository
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanFactory
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

data class CreateOrderCommand(
	val externalId: String,
	val customerId: String,
	val amount: BigDecimal,
	val currency: String,
)

data class CreatedOrder(
	val order: Order,
	val plans: List<PaymentPlan>,
)

@Service
class CreateOrderService(
	private val orderRepository: OrderRepository,
	private val orderExpirationTaskRepository: OrderExpirationTaskRepository,
	private val paymentPlanRepository: PaymentPlanRepository,
	private val paymentPlanFactory: PaymentPlanFactory,
	private val clock: Clock,
) {
	@Transactional
	fun execute(command: CreateOrderCommand): CreatedOrder {
		val money = Money.of(command.amount, command.currency)
		if (money.minorUnits < MINIMUM_ORDER_MINOR_UNITS) {
			throw DomainValidationException(
				code = "ORDER_AMOUNT_TOO_SMALL",
				message = "Order amount must be at least 1.00 ${money.currencyCode}",
			)
		}

		val order = Order.create(
			id = OrderId.new(),
			externalId = ExternalOrderId(command.externalId),
			customerId = CustomerId(command.customerId),
			money = money,
			createdAt = clock.now(),
		)

		val savedOrder = orderRepository.save(order)
		orderExpirationTaskRepository.schedule(savedOrder.id, savedOrder.expiresAt)
		val plans = paymentPlanFactory.createDrafts(savedOrder)
		paymentPlanRepository.saveAll(plans)

		return CreatedOrder(savedOrder, plans)
	}

	private companion object {
		const val MINIMUM_ORDER_MINOR_UNITS = 100L
	}
}
