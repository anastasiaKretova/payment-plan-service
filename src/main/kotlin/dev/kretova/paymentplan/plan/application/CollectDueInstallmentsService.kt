package dev.kretova.paymentplan.plan.application

import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service

@Service
class CollectDueInstallmentsService(
	private val claimDueInstallmentsService: ClaimDueInstallmentsService,
	private val paymentSessionGateway: PaymentSessionGateway,
	private val recordPaymentSessionService: RecordPaymentSessionService,
) {
	fun execute(batchSize: Int): Int {
		val commands = claimDueInstallmentsService.execute(batchSize)
		commands.forEach { command ->
			try {
				val started = paymentSessionGateway.start(command)
				recordPaymentSessionService.execute(command.planId, command.sessionId, started.transactionId)
			} catch (error: Exception) {
				logger.warn("Automatic payment session start failed for {}", command.sessionId.value, error)
			}
		}
		return commands.size
	}

	private companion object {
		val logger = LoggerFactory.getLogger(CollectDueInstallmentsService::class.java)
	}
}
