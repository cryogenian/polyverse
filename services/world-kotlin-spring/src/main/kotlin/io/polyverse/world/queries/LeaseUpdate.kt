package io.polyverse.world.queries

import io.polyverse.world.LeaseRenewal
import io.polyverse.world.TickLease
import io.polyverse.world.TickLeaseDuration
import io.polyverse.world.TickLeaseKey
import io.polyverse.world.queries.mapping.TickLeaseRowMapper
import io.polyverse.world.queries.mapping.instant
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class LeaseUpdate(lease: TickLeaseKey, private val leaseDuration: TickLeaseDuration) {
  val jobId: UUID = lease.jobId.value
  val leaseToken: UUID = lease.token.value
  val leaseDurationMs: Long = leaseDuration.value.inWholeMilliseconds

  fun reissue(jdbc: JdbcClient): TickLease? =
      jdbc
          .sql(
              """
              UPDATE tick_jobs
              SET lease_token = :leaseToken,
                  lease_expires_at = clock_timestamp() + :leaseDurationMs * interval '1 millisecond'
              WHERE id = :jobId AND grain_produced IS NULL AND lease_expires_at <= clock_timestamp()
              RETURNING *
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .query(TickLeaseRowMapper(leaseDuration = leaseDuration))
          .optional()
          .orElse(null)

  fun renew(jdbc: JdbcClient): LeaseRenewal? =
      jdbc
          .sql(
              """
              UPDATE tick_jobs
              SET lease_expires_at = clock_timestamp() + :leaseDurationMs * interval '1 millisecond'
              WHERE id = :jobId AND lease_token = :leaseToken
                AND grain_produced IS NULL AND lease_expires_at > clock_timestamp()
              RETURNING lease_expires_at
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .query { row, _ ->
            LeaseRenewal(leaseExpiresAt = row.instant(column = "lease_expires_at"))
          }
          .optional()
          .orElse(null)
}
