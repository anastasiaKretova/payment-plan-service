package dev.kretova.paymentplan

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication

@SpringBootApplication
class PaymentPlanServiceApplication

fun main(args: Array<String>) {
	runApplication<PaymentPlanServiceApplication>(*args)
}
