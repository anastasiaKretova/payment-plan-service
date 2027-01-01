package dev.kretova.paymentplan

import dev.kretova.paymentplan.application.config.SchedulingConfiguration
import dev.kretova.paymentplan.order.application.ExpireOrdersService
import dev.kretova.paymentplan.order.application.OrderExpirationScheduler
import dev.kretova.paymentplan.plan.application.CollectDueInstallmentsService
import dev.kretova.paymentplan.plan.application.PaymentReconciliationScheduler
import dev.kretova.paymentplan.plan.application.ReconcilePaymentSessionsService
import dev.kretova.paymentplan.plan.application.ScheduledCollectionScheduler
import org.junit.jupiter.api.Test
import org.mockito.Mockito.doAnswer
import org.mockito.Mockito.mock
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SchedulingTests {
	private val expiration = mock(ExpireOrdersService::class.java)
	private val collection = mock(CollectDueInstallmentsService::class.java)
	private val reconciliation = mock(ReconcilePaymentSessionsService::class.java)
	private val collectionStarted = CompletableFuture<Thread>()
	private val releaseCollection = CountDownLatch(1)
	private val context = ApplicationContextRunner()
		.withUserConfiguration(
			SchedulingConfiguration::class.java,
			OrderExpirationScheduler::class.java,
			ScheduledCollectionScheduler::class.java,
			PaymentReconciliationScheduler::class.java,
		)
		.withInitializer { ctx ->
			ctx.beanFactory.registerSingleton("expireOrdersService", expiration)
			ctx.beanFactory.registerSingleton("collectDueInstallmentsService", collection)
			ctx.beanFactory.registerSingleton("reconcilePaymentSessionsService", reconciliation)
		}
		.withPropertyValues(
			"order.expiration.batch-size=1",
			"order.expiration.initial-delay=PT0S",
			"order.expiration.poll-interval=PT0.02S",
			"payment.collection.batch-size=1",
			"payment.collection.scheduler-initial-delay=PT0S",
			"payment.collection.poll-interval=PT1H",
			"payment.reconciliation.batch-size=1",
			"payment.reconciliation.scheduler-initial-delay=PT0S",
			"payment.reconciliation.poll-interval=PT0.02S",
		)

	@Test
	fun `order and payment schedulers each have a single worker`() {
		context.run { ctx ->
			for (name in listOf("orderScheduler", "paymentScheduler")) {
				val scheduler = ctx.getBean(name, ThreadPoolTaskScheduler::class.java)
				assertEquals(1, scheduler.scheduledThreadPoolExecutor.corePoolSize, name)
			}
		}
	}

	@Test
	fun `orders can expire while collection is waiting for the provider`() {
		val expired = CountDownLatch(1)
		doAnswer {
			if (collectionStarted.isDone) expired.countDown()
			0
		}.`when`(expiration).execute(1)

		withBlockedCollection {
			assertTrue(expired.await(5, SECONDS), "Expiration was blocked by collection")
		}
	}

	@Test
	fun `reconciliation runs on the collection thread after collection finishes`() {
		val reconciled = CompletableFuture<Thread>()
		doAnswer {
			if (collectionStarted.isDone) reconciled.complete(Thread.currentThread())
			0
		}.`when`(reconciliation).execute(1)

		withBlockedCollection {
			assertFalse(reconciled.isDone)
			releaseCollection.countDown()
			assertSame(collectionStarted.get(), reconciled.get(5, SECONDS))
		}
	}

	private fun withBlockedCollection(check: () -> Unit) {
		doAnswer {
			collectionStarted.complete(Thread.currentThread())
			releaseCollection.await(15, SECONDS)
			0
		}.`when`(collection).execute(1)

		context.run { ctx ->
			ctx.startupFailure?.let { throw it }
			try {
				collectionStarted.get(5, SECONDS)
				check()
			} finally {
				releaseCollection.countDown()
			}
		}
	}
}
