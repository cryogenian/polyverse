package io.polyverse.world.queries.mapping

import io.polyverse.world.GrainPerTick
import io.polyverse.world.LeaseToken
import io.polyverse.world.TickJobId
import io.polyverse.world.TickLease
import io.polyverse.world.TickLeaseDuration
import io.polyverse.world.TickNumber
import io.polyverse.world.WorldId
import java.sql.ResultSet
import org.springframework.jdbc.core.RowMapper

internal class TickLeaseRowMapper(leaseDuration: TickLeaseDuration) : RowMapper<TickLease> {
  private val leaseDurationMs = leaseDuration.value.inWholeMilliseconds

  override fun mapRow(row: ResultSet, rowNum: Int): TickLease {
    val rates = row.getArray("farm_rates")
    val farmRates =
        try {
          (rates.array as Array<*>).map { GrainPerTick(it as Int) }
        } finally {
          rates.free()
        }
    return TickLease(
        id = TickJobId(row.uuid(column = "id")),
        worldId = WorldId(row.uuid(column = "world_id")),
        tickNumber = TickNumber(row.getLong("tick_number")),
        farmRates = farmRates,
        leaseToken = LeaseToken(row.uuid(column = "lease_token")),
        leaseExpiresAt = row.instant(column = "lease_expires_at"),
        leaseDurationMs = leaseDurationMs,
    )
  }
}
