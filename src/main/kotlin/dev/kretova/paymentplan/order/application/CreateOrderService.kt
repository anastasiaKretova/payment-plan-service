package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.money.Money
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.CustomerId
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal

data class CreateOrderCommand(
	val customerId: String,
	val amount: BigDecimal,
	val currency: String,
)

@Service
class CreateOrderService(
	private val orderRepository: OrderRepository,
	private val clock: Clock,
) {
	@Transactional
	fun execute(command: CreateOrderCommand): Order {
		val money = Money.of(command.amount, command.currency)
		if (money.minorUnits < MINIMUM_ORDER_MINOR_UNITS) {
			throw DomainValidationException(
				code = "ORDER_AMOUNT_TOO_SMALL",
				message = "Order amount must be at least 1.00 ${money.currencyCode}",
			)
		}

		val order = Order.create(
			id = OrderId.new(),
			customerId = CustomerId(command.customerId),
			money = money,
			createdAt = clock.now(),
		)

		return orderRepository.save(order)
	}

	private companion object {
		const val MINIMUM_ORDER_MINOR_UNITS = 100L
	}
}
