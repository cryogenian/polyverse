package io.polyverse.world

import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID
import org.springframework.beans.factory.annotation.Value
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional

class WorldNotFound : RuntimeException()

class TickJobNotFound : RuntimeException()

class LeaseConflict : RuntimeException()

@Repository
class WorldStore(
    private val jdbc: JdbcClient,
    @param:Value($$"${polyverse.tick-lease-ms}") private val leaseDurationMs: Long,
) {
  private data class WorldTick(val worldId: UUID, val number: Long)

  init {
    require(leaseDurationMs >= 1000) { "Tick leases must last at least one second" }
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  fun getWorld(worldId: UUID): WorldView =
      selectWorld(worldId = worldId, farms = farms(worldId = worldId)) ?: throw WorldNotFound()

  @Transactional
  fun buildFarm(worldId: UUID): Farm {
    lockWorld(worldId = worldId)
    val farm = Farm(id = UUID.randomUUID(), grainPerTick = 5)
    insertFarm(worldId = worldId, farm = farm)
    return farm
  }

  @Transactional
  fun claim(): TickLease? {
    val tick = lockNextDueTick() ?: return null
    val previousJobId = findJobId(tick = tick)
    val lease = TickLeaseKey(jobId = previousJobId ?: UUID.randomUUID(), token = UUID.randomUUID())

    if (previousJobId != null) {
      // Recheck the expiration after obtaining the world lock.
      return reissueExpiredLease(lease = lease)
    }
    return insertTickJob(tick = tick, lease = lease)
  }

  @Transactional
  fun heartbeat(lease: TickLeaseKey): LeaseRenewal {
    lockWorld(worldId = jobWorld(jobId = lease.jobId))
    return renewActiveLease(lease = lease) ?: throw LeaseConflict()
  }

  @Transactional
  fun complete(lease: TickLeaseKey, grainProduced: Long): CompletedTick {
    val worldId = jobWorld(jobId = lease.jobId)
    lockWorld(worldId = worldId)
    val tick = saveLeasedResult(lease = lease, grainProduced = grainProduced)

    if (tick == null) {
      val acceptedTick =
          findAcceptedTick(lease = lease, grainProduced = grainProduced) ?: throw LeaseConflict()
      return CompletedTick(
          worldId = worldId,
          tickNumber = acceptedTick,
          grainProduced = grainProduced,
      )
    }

    val completed =
        CompletedTick(worldId = worldId, tickNumber = tick, grainProduced = grainProduced)
    val updated = advanceWorld(completed = completed)
    check(updated == 1) { "World $worldId is out of sequence for tick $tick" }
    return completed
  }

  private fun selectWorld(worldId: UUID, farms: List<Farm>): WorldView? =
      jdbc
          .sql("SELECT id, name, owner_id, completed_tick, grain FROM worlds WHERE id = :worldId")
          .param("worldId", worldId)
          .query { row, _ ->
            WorldView(
                id = row.uuid(column = "id"),
                name = row.getString("name"),
                ownerId = row.getObject("owner_id", UUID::class.java),
                completedTick = row.getLong("completed_tick"),
                grain = row.getLong("grain"),
                farms = farms,
            )
          }
          .optional()
          .orElse(null)

  private fun insertFarm(worldId: UUID, farm: Farm) {
    jdbc
        .sql(
            "INSERT INTO farms (id, world_id, grain_per_tick) VALUES (:farmId, :worldId, :grainPerTick)",
        )
        .param("farmId", farm.id)
        .param("worldId", worldId)
        .param("grainPerTick", farm.grainPerTick)
        .update()
  }

  private fun lockNextDueTick(): WorldTick? =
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
            WorldTick(worldId = row.uuid(column = "id"), number = row.getLong("tick_number"))
          }
          .optional()
          .orElse(null)

  private fun findJobId(tick: WorldTick): UUID? =
      jdbc
          .sql("SELECT id FROM tick_jobs WHERE world_id = :worldId AND tick_number = :tickNumber")
          .param("worldId", tick.worldId)
          .param("tickNumber", tick.number)
          .query(UUID::class.java)
          .optional()
          .orElse(null)

  private fun reissueExpiredLease(lease: TickLeaseKey): TickLease? =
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
          .param("leaseToken", lease.token)
          .param("leaseDurationMs", leaseDurationMs)
          .param("jobId", lease.jobId)
          .query { row, _ -> row.lease() }
          .optional()
          .orElse(null)

  private fun insertTickJob(tick: WorldTick, lease: TickLeaseKey): TickLease =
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
          .param("jobId", lease.jobId)
          .param("worldId", tick.worldId)
          .param("tickNumber", tick.number)
          .param("leaseToken", lease.token)
          .param("leaseDurationMs", leaseDurationMs)
          .query { row, _ -> row.lease() }
          .single()

  private fun renewActiveLease(lease: TickLeaseKey): LeaseRenewal? =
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
          .param("leaseDurationMs", leaseDurationMs)
          .param("jobId", lease.jobId)
          .param("leaseToken", lease.token)
          .query { row, _ ->
            LeaseRenewal(leaseExpiresAt = row.instant(column = "lease_expires_at"))
          }
          .optional()
          .orElse(null)

  private fun saveLeasedResult(lease: TickLeaseKey, grainProduced: Long): Long? =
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
          .param("grainProduced", grainProduced)
          .param("jobId", lease.jobId)
          .param("leaseToken", lease.token)
          .query(Long::class.javaObjectType)
          .optional()
          .orElse(null)

  private fun findAcceptedTick(lease: TickLeaseKey, grainProduced: Long): Long? =
      jdbc
          .sql(
              """
              SELECT tick_number FROM tick_jobs
              WHERE id = :jobId AND lease_token = :leaseToken AND grain_produced = :grainProduced
              """
                  .trimIndent(),
          )
          .param("jobId", lease.jobId)
          .param("leaseToken", lease.token)
          .param("grainProduced", grainProduced)
          .query(Long::class.javaObjectType)
          .optional()
          .orElse(null)

  private fun advanceWorld(completed: CompletedTick): Int =
      jdbc
          .sql(
              """
              UPDATE worlds
              SET completed_tick = :tickNumber, grain = grain + :grainProduced,
                  next_tick_at = clock_timestamp() + tick_interval_ms * interval '1 millisecond'
              WHERE id = :worldId AND completed_tick = :previousTickNumber
              """
                  .trimIndent(),
          )
          .param("tickNumber", completed.tickNumber)
          .param("grainProduced", completed.grainProduced)
          .param("worldId", completed.worldId)
          .param("previousTickNumber", completed.tickNumber - 1)
          .update()

  private fun lockWorld(worldId: UUID) {
    jdbc
        .sql("SELECT id FROM worlds WHERE id = :worldId FOR UPDATE")
        .param("worldId", worldId)
        .query(UUID::class.java)
        .optional()
        .orElseThrow { WorldNotFound() }
  }

  private fun jobWorld(jobId: UUID): UUID =
      jdbc
          .sql("SELECT world_id FROM tick_jobs WHERE id = :jobId")
          .param("jobId", jobId)
          .query(UUID::class.java)
          .optional()
          .orElseThrow { TickJobNotFound() }

  private fun farms(worldId: UUID): List<Farm> =
      jdbc
          .sql(
              "SELECT id, grain_per_tick FROM farms WHERE world_id = :worldId ORDER BY id",
          )
          .param("worldId", worldId)
          .query { row, _ ->
            Farm(id = row.uuid(column = "id"), grainPerTick = row.getInt("grain_per_tick"))
          }
          .list()

  private fun ResultSet.uuid(column: String): UUID = getObject(column, UUID::class.java)

  private fun ResultSet.instant(column: String): Instant =
      getObject(column, OffsetDateTime::class.java).toInstant()

  private fun ResultSet.lease(): TickLease {
    val rates = getArray("farm_rates")
    val farmRates =
        try {
          (rates.array as Array<*>).map { it as Int }
        } finally {
          rates.free()
        }
    return TickLease(
        id = uuid(column = "id"),
        worldId = uuid(column = "world_id"),
        tickNumber = getLong("tick_number"),
        farmRates = farmRates,
        leaseToken = uuid(column = "lease_token"),
        leaseExpiresAt = instant(column = "lease_expires_at"),
        leaseDurationMs = leaseDurationMs,
    )
  }
}
