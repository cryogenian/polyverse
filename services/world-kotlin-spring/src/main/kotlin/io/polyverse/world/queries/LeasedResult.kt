package io.polyverse.world.queries

import io.polyverse.world.GrainAmount
import io.polyverse.world.TickLeaseKey
import io.polyverse.world.TickNumber
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class LeasedResult(lease: TickLeaseKey, grainProduced: GrainAmount) {
  val jobId: UUID = lease.jobId.value
  val leaseToken: UUID = lease.token.value
  val grainProduced: Long = grainProduced.value

  fun save(jdbc: JdbcClient): TickNumber? =
      jdbc
          .sql(
              """
              UPDATE tick_jobs SET grain_produced = :grainProduced
              WHERE id = :jobId AND lease_token = :leaseToken
                AND grain_produced IS NULL AND lease_expires_at > clock_timestamp()
              RETURNING tick_number
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .query { row, _ -> TickNumber(row.getLong("tick_number")) }
          .optional()
          .orElse(null)

  fun findAccepted(jdbc: JdbcClient): TickNumber? =
      jdbc
          .sql(
              """
              SELECT tick_number FROM tick_jobs
              WHERE id = :jobId AND lease_token = :leaseToken AND grain_produced = :grainProduced
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .query { row, _ -> TickNumber(row.getLong("tick_number")) }
          .optional()
          .orElse(null)
}
