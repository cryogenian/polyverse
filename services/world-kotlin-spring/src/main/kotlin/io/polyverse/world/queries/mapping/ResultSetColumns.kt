package io.polyverse.world.queries.mapping

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

internal fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

internal fun ResultSet.instant(column: String): Instant =
    getObject(column, OffsetDateTime::class.java).toInstant()
