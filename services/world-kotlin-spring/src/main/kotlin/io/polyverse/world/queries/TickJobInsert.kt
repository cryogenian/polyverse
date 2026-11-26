package io.polyverse.world.queries

import io.polyverse.world.TickLease
import io.polyverse.world.TickLeaseDuration
import io.polyverse.world.TickLeaseKey
import io.polyverse.world.queries.mapping.TickLeaseRowMapper
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class TickJobInsert(
    tick: WorldTick,
    lease: TickLeaseKey,
    private val leaseDuration: TickLeaseDuration,
) {
  val jobId: UUID = lease.jobId.value
  val worldId: UUID = tick.worldId
  val tickNumber: Long = tick.tickNumber
  val leaseToken: UUID = lease.token.value
  val leaseDurationMs: Long = leaseDuration.value.inWholeMilliseconds

  fun insert(jdbc: JdbcClient): TickLease =
      jdbc
          .sql(
              """
              INSERT INTO tick_jobs (id, world_id, tick_number, farm_rates, lease_token, lease_expires_at)
              VALUES (:jobId, :worldId, :tickNumber,
                      ARRAY(SELECT grain_per_tick FROM farms WHERE world_id = :worldId ORDER BY id),
                      :leaseToken, clock_timestamp() + :leaseDurationMs * interval '1 millisecond')
              RETURNING *
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .query(TickLeaseRowMapper(leaseDuration = leaseDuration))
          .single()
}
