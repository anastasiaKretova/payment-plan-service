package dev.kretova.paymentplan.order.persistence

import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import java.time.Instant
import java.util.UUID

interface SpringDataOrderExpirationTaskRepository : JpaRepository<OrderExpirationTaskEntity, UUID> {
	@Query(
		value = """
			SELECT *
			FROM order_expiration_tasks
			WHERE execute_at <= :now
			ORDER BY execute_at
			LIMIT :batchSize
			FOR UPDATE SKIP LOCKED
		""",
		nativeQuery = true,
	)
	fun findDueForUpdate(
		@Param("now") now: Instant,
		@Param("batchSize") batchSize: Int,
	): List<OrderExpirationTaskEntity>
}
