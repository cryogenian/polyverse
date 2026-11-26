package io.polyverse.world.queries

import io.polyverse.world.CompletedTick
import java.util.UUID
import org.springframework.jdbc.core.simple.JdbcClient

internal class AdvanceWorld(completed: CompletedTick) {
  val worldId: UUID = completed.worldId.value
  val tickNumber: Long = completed.tickNumber.value
  val grainProduced: Long = completed.grainProduced.value

  fun update(jdbc: JdbcClient): Int =
      jdbc
          .sql(
              """
              UPDATE worlds
              SET completed_tick = :tickNumber, grain = grain + :grainProduced,
                  next_tick_at = clock_timestamp() + tick_interval_ms * interval '1 millisecond'
              WHERE id = :worldId AND completed_tick = :tickNumber - 1
              """
                  .trimIndent(),
          )
          .paramSource(this)
          .update()
}
