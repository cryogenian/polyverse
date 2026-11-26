package io.polyverse.world.queries

import io.polyverse.world.Farm
import io.polyverse.world.FarmId
import io.polyverse.world.GrainAmount
import io.polyverse.world.GrainPerTick
import io.polyverse.world.PlayerId
import io.polyverse.world.TickNumber
import io.polyverse.world.WorldId
import io.polyverse.world.WorldNotFound
import io.polyverse.world.WorldView
import io.polyverse.world.queries.mapping.uuid
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class WorldQueries(private val worldId: WorldId) {
  fun find(jdbc: JdbcClient, farms: List<Farm>): WorldView? =
      jdbc
          .sql("SELECT id, name, owner_id, completed_tick, grain FROM worlds WHERE id = :worldId")
          .param("worldId", worldId.value)
          .query { row, _ ->
            WorldView(
                id = WorldId(row.uuid(column = "id")),
                name = row.getString("name"),
                ownerId = row.getObject("owner_id", UUID::class.java)?.let(::PlayerId),
                completedTick = TickNumber(row.getLong("completed_tick")),
                grain = GrainAmount(row.getLong("grain")),
                farms = farms,
            )
          }
          .optional()
          .orElse(null)

  fun findFarms(jdbc: JdbcClient): List<Farm> =
      jdbc
          .sql("SELECT id, grain_per_tick FROM farms WHERE world_id = :worldId ORDER BY id")
          .param("worldId", worldId.value)
          .query { row, _ ->
            Farm(
                id = FarmId(row.uuid(column = "id")),
                grainPerTick = GrainPerTick(row.getInt("grain_per_tick")),
            )
          }
          .list()

  fun lock(jdbc: JdbcClient) {
    jdbc
        .sql("SELECT id FROM worlds WHERE id = :worldId FOR UPDATE")
        .param("worldId", worldId.value)
        .query(UUID::class.java)
        .optional()
        .orElseThrow { WorldNotFound() }
  }
}
