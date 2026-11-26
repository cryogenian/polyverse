package io.polyverse.world.queries

import io.polyverse.world.TickJobId
import io.polyverse.world.WorldId
import io.polyverse.world.queries.mapping.uuid
import org.springframework.jdbc.core.simple.JdbcClient

internal class TickJobLookup(private val jobId: TickJobId) {
  fun findWorld(jdbc: JdbcClient): WorldId? =
      jdbc
          .sql("SELECT world_id FROM tick_jobs WHERE id = :jobId")
          .param("jobId", jobId.value)
          .query { row, _ -> WorldId(row.uuid(column = "world_id")) }
          .optional()
          .orElse(null)
}
