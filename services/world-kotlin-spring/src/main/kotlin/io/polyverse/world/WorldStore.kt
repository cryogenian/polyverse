package io.polyverse.world

import io.polyverse.world.queries.AdvanceWorld
import io.polyverse.world.queries.FarmInsert
import io.polyverse.world.queries.LeaseUpdate
import io.polyverse.world.queries.LeasedResult
import io.polyverse.world.queries.TickJobInsert
import io.polyverse.world.queries.TickJobLookup
import io.polyverse.world.queries.WorldQueries
import io.polyverse.world.queries.WorldTick
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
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
    @Value($$"${polyverse.tick-lease-ms}") leaseDurationMs: Long,
) {
  private val leaseDuration = TickLeaseDuration(leaseDurationMs.milliseconds)

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  fun getWorld(worldId: WorldId): WorldView {
    val world = WorldQueries(worldId = worldId)
    val farms = world.findFarms(jdbc = jdbc)
    return world.find(jdbc = jdbc, farms = farms) ?: throw WorldNotFound()
  }

  @Transactional
  fun buildFarm(worldId: WorldId): Farm {
    WorldQueries(worldId = worldId).lock(jdbc = jdbc)
    val farm = Farm(id = FarmId(UUID.randomUUID()), grainPerTick = GrainPerTick(5))
    FarmInsert(worldId = worldId, farm = farm).insert(jdbc = jdbc)
    return farm
  }

  @Transactional
  fun claim(): TickLease? {
    val tick = WorldTick.lockNextDue(jdbc = jdbc) ?: return null
    val previousJobId = tick.findJobId(jdbc = jdbc)
    val lease =
        TickLeaseKey(
            jobId = previousJobId ?: TickJobId(UUID.randomUUID()),
            token = LeaseToken(UUID.randomUUID()),
        )

    if (previousJobId != null) {
      // Recheck the expiration after obtaining the world lock.
      return LeaseUpdate(lease = lease, leaseDuration = leaseDuration).reissue(jdbc = jdbc)
    }
    return TickJobInsert(tick = tick, lease = lease, leaseDuration = leaseDuration).insert(jdbc = jdbc)
  }

  @Transactional
  fun heartbeat(lease: TickLeaseKey): LeaseRenewal {
    val worldId = TickJobLookup(jobId = lease.jobId).findWorld(jdbc = jdbc) ?: throw TickJobNotFound()
    WorldQueries(worldId = worldId).lock(jdbc = jdbc)
    return LeaseUpdate(lease = lease, leaseDuration = leaseDuration).renew(jdbc = jdbc)
        ?: throw LeaseConflict()
  }

  @Transactional
  fun complete(lease: TickLeaseKey, grainProduced: GrainAmount): CompletedTick {
    val worldId = TickJobLookup(jobId = lease.jobId).findWorld(jdbc = jdbc) ?: throw TickJobNotFound()
    WorldQueries(worldId = worldId).lock(jdbc = jdbc)
    val result = LeasedResult(lease = lease, grainProduced = grainProduced)
    val tick = result.save(jdbc = jdbc)

    if (tick == null) {
      val acceptedTick = result.findAccepted(jdbc = jdbc) ?: throw LeaseConflict()
      return CompletedTick(
          worldId = worldId,
          tickNumber = acceptedTick,
          grainProduced = grainProduced,
      )
    }

    val completed =
        CompletedTick(worldId = worldId, tickNumber = tick, grainProduced = grainProduced)
    val updated = AdvanceWorld(completed = completed).update(jdbc = jdbc)
    check(updated == 1) { "World ${worldId.value} is out of sequence for tick ${tick.value}" }
    return completed
  }
}
