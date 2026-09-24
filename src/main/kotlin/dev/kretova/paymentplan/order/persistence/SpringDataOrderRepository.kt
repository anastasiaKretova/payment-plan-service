package dev.kretova.paymentplan.order.persistence

import jakarta.persistence.LockModeType
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Lock
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.util.UUID

interface SpringDataOrderRepository : JpaRepository<OrderEntity, UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select orders from OrderEntity orders where orders.id = :id")
	fun findByIdForUpdate(@Param("id") id: UUID): OrderEntity?
}
