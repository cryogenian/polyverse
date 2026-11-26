package io.polyverse.world.queries

import io.polyverse.world.Farm
import io.polyverse.world.WorldId
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class FarmInsert(worldId: WorldId, farm: Farm) {
  val farmId: UUID = farm.id.value
  val worldId: UUID = worldId.value
  val grainPerTick: Int = farm.grainPerTick.value

  fun insert(jdbc: JdbcClient) {
    jdbc
        .sql(
            "INSERT INTO farms (id, world_id, grain_per_tick) VALUES (:farmId, :worldId, :grainPerTick)",
        )
        .paramSource(this)
        .update()
  }
}
