package dev.kretova.paymentplan.order.application

import dev.kretova.paymentplan.common.error.DomainNotFoundException
import dev.kretova.paymentplan.common.error.DomainValidationException
import dev.kretova.paymentplan.common.time.Clock
import dev.kretova.paymentplan.order.domain.Order
import dev.kretova.paymentplan.order.domain.OrderExpirationTaskRepository
import dev.kretova.paymentplan.order.domain.OrderId
import dev.kretova.paymentplan.order.domain.OrderRepository
import dev.kretova.paymentplan.plan.domain.PaymentPlan
import dev.kretova.paymentplan.plan.domain.PaymentPlanFactory
import dev.kretova.paymentplan.plan.domain.PaymentPlanId
import dev.kretova.paymentplan.plan.domain.PaymentPlanRepository
import dev.kretova.paymentplan.plan.domain.OrderPlansWithTarget
import dev.kretova.paymentplan.plan.domain.InstallmentId
import java.math.BigDecimal
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class OrderServicesTest {
	private val now = Instant.parse("2026-09-20T10:00:00Z")
	private val repository = InMemoryOrderRepository()
	private val expirationTaskRepository = InMemoryOrderExpirationTaskRepository()
	private val planRepository = InMemoryPaymentPlanRepository()
	private val createService = CreateOrderService(
		orderRepository = repository,
		orderExpirationTaskRepository = expirationTaskRepository,
		paymentPlanRepository = planRepository,
		paymentPlanFactory = PaymentPlanFactory(ZoneId.of("Europe/Moscow")),
		clock = Clock { now },
	)
	private val getService = GetOrderService(repository)

	@Test
	fun `creates and saves order using injected clock`() {
		val result = createService.execute(
			CreateOrderCommand(
				externalId = "shop-order-42",
				customerId = "customer-42",
				amount = BigDecimal("100.00"),
				currency = "RUB",
			),
		)

		assertEquals(now, result.order.createdAt)
		assertEquals("shop-order-42", result.order.externalId.value)
		assertEquals(result.order, repository.findById(result.order.id))
		assertEquals(result.order.expiresAt, expirationTaskRepository.tasks[result.order.id])
		assertEquals(3, result.plans.size)
		assertEquals(result.plans, planRepository.findAllByOrderId(result.order.id))
	}

	@Test
	fun `rejects order amount below one major currency unit`() {
		val error = assertFailsWith<DomainValidationException> {
			createService.execute(
				CreateOrderCommand(
					externalId = "shop-order-42",
					customerId = "customer-42",
					amount = BigDecimal("0.99"),
					currency = "RUB",
				),
			)
		}

		assertEquals("ORDER_AMOUNT_TOO_SMALL", error.code)
		assertNull(repository.lastSaved)
	}

	@Test
	fun `get service returns saved order`() {
		val created = createService.execute(
			CreateOrderCommand(
				externalId = "shop-order-42",
				customerId = "customer-42",
				amount = BigDecimal("1.00"),
				currency = "RUB",
			),
		).order

		assertEquals(created, getService.execute(created.id))
	}

	@Test
	fun `get service reports missing order with stable domain error`() {
		val error = assertFailsWith<DomainNotFoundException> {
			getService.execute(OrderId.new())
		}

		assertEquals("ORDER_NOT_FOUND", error.code)
	}
}

private class InMemoryOrderExpirationTaskRepository : OrderExpirationTaskRepository {
	val tasks = mutableMapOf<OrderId, Instant>()

	override fun schedule(orderId: OrderId, executeAt: Instant) {
		tasks[orderId] = executeAt
	}

	override fun findDueOrderIdsForUpdate(now: Instant, batchSize: Int): List<OrderId> =
		tasks.filterValues { executeAt -> !executeAt.isAfter(now) }.keys.take(batchSize)

	override fun delete(orderId: OrderId) {
		tasks.remove(orderId)
	}
}

private class InMemoryPaymentPlanRepository : PaymentPlanRepository {
	private val plans = mutableMapOf<PaymentPlanId, PaymentPlan>()

	override fun saveAll(plans: List<PaymentPlan>) {
		plans.forEach { plan -> this.plans[plan.id] = plan }
	}

	override fun findById(id: PaymentPlanId): PaymentPlan? = plans[id]

	override fun getById(id: PaymentPlanId): PaymentPlan =
		findById(id) ?: throw DomainNotFoundException("PAYMENT_PLAN_NOT_FOUND", "Payment plan ${id.value} was not found")

	override fun requireById(id: PaymentPlanId): PaymentPlan = requireNotNull(findById(id))

	override fun getOrderIdByPlanId(id: PaymentPlanId): OrderId = getById(id).orderId

	override fun requireByInstallmentId(id: InstallmentId): PaymentPlan =
		requireNotNull(plans.values.firstOrNull { plan -> plan.installments.any { installment -> installment.id == id } })

	override fun findAllByOrderId(orderId: OrderId): List<PaymentPlan> =
		plans.values.filter { plan -> plan.orderId == orderId }

	override fun findDueInstallmentIdsForCollection(
		throughDate: java.time.LocalDate,
		batchSize: Int,
	): List<InstallmentId> = emptyList()

	override fun getAllByOrderIdWithTarget(orderId: OrderId, targetId: PaymentPlanId): OrderPlansWithTarget {
		val orderPlans = findAllByOrderId(orderId)
		val target = orderPlans.firstOrNull { plan -> plan.id == targetId }
			?: throw DomainNotFoundException("PAYMENT_PLAN_NOT_FOUND", "Payment plan ${targetId.value} was not found")
		return OrderPlansWithTarget(orderPlans, target)
	}
}

private class InMemoryOrderRepository : OrderRepository {
	private val orders = mutableMapOf<OrderId, Order>()

	var lastSaved: Order? = null
		private set

	override fun save(order: Order): Order {
		orders[order.id] = order
		lastSaved = order
		return order
	}

	override fun findById(id: OrderId): Order? = orders[id]

	override fun getById(id: OrderId): Order =
		findById(id) ?: throw DomainNotFoundException("ORDER_NOT_FOUND", "Order ${id.value} was not found")

	override fun requireById(id: OrderId): Order = requireNotNull(findById(id))

	override fun requireByIdForUpdate(id: OrderId): Order = requireById(id)
}
