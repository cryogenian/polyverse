package io.polyverse.world.queries

import io.polyverse.world.TickJobId
import io.polyverse.world.TickNumber
import io.polyverse.world.WorldId
import io.polyverse.world.queries.mapping.uuid
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class WorldTick private constructor(worldId: WorldId, number: TickNumber) {
  init {
    require(number.value > 0) { "A scheduled tick must have a positive number" }
  }

  val worldId: UUID = worldId.value
  val tickNumber: Long = number.value

  fun findJobId(jdbc: JdbcClient): TickJobId? =
      jdbc
          .sql("SELECT id FROM tick_jobs WHERE world_id = :worldId AND tick_number = :tickNumber")
          .paramSource(this)
          .query { row, _ -> TickJobId(row.uuid(column = "id")) }
          .optional()
          .orElse(null)

  companion object {
    fun lockNextDue(jdbc: JdbcClient): WorldTick? =
        jdbc
            .sql(
                """
                SELECT w.id, w.completed_tick + 1 AS tick_number
                FROM worlds w
                WHERE w.next_tick_at <= clock_timestamp()
                    AND NOT EXISTS (
                        SELECT 1 FROM tick_jobs j
                        WHERE j.world_id = w.id AND j.tick_number = w.completed_tick + 1
                        AND j.lease_expires_at > clock_timestamp()
                    )
                ORDER BY w.next_tick_at, w.id
                LIMIT 1
                FOR UPDATE OF w SKIP LOCKED
                """
                    .trimIndent(),
            )
            .query { row, _ ->
              WorldTick(
                  worldId = WorldId(row.uuid(column = "id")),
                  number = TickNumber(row.getLong("tick_number")),
              )
            }
            .optional()
            .orElse(null)
  }
}
