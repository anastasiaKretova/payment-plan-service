package dev.kretova.paymentplan.order.persistence

import org.springframework.data.jpa.repository.JpaRepository
import java.util.UUID

interface SpringDataOrderRepository : JpaRepository<OrderEntity, UUID>
