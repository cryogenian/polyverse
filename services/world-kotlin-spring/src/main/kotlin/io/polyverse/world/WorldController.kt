package io.polyverse.world

import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.server.ResponseStatusException

@RestController
class WorldController(private val store: WorldStore) {
  @GetMapping("/worlds/{id}")
  fun getWorld(@PathVariable id: UUID): WorldView = store.getWorld(worldId = WorldId(id))

  @PostMapping("/worlds/{id}/farms")
  @ResponseStatus(HttpStatus.CREATED)
  fun buildFarm(@PathVariable id: UUID): Farm = store.buildFarm(worldId = WorldId(id))

  @PostMapping("/internal/tick-jobs/claim")
  suspend fun claim(@RequestParam(defaultValue = "0") waitMs: Long): ResponseEntity<TickLease> {
    if (waitMs !in 0..15_000) {
      throw ResponseStatusException(HttpStatus.BAD_REQUEST, "waitMs must be between 0 and 15000")
    }

    val deadline = TimeSource.Monotonic.markNow() + waitMs.milliseconds
    while (true) {
      val lease = withContext(Dispatchers.IO) { store.claim() }
      if (lease != null) return ResponseEntity.ok(lease)

      val remaining = -deadline.elapsedNow()
      if (!remaining.isPositive()) return ResponseEntity.noContent().build()

      delay(minOf(remaining, 100.milliseconds))
    }
  }

  @PostMapping("/internal/tick-jobs/{id}/heartbeat")
  fun heartbeat(@PathVariable id: UUID, @RequestHeader("X-Lease-Token") token: UUID): LeaseRenewal =
      store.heartbeat(lease = TickLeaseKey(jobId = TickJobId(id), token = LeaseToken(token)))

  @PutMapping("/internal/tick-jobs/{id}/result")
  fun complete(
      @PathVariable id: UUID,
      @RequestHeader("X-Lease-Token") token: UUID,
      @RequestBody result: TickResult,
  ): CompletedTick {
    val grainProduced = result.grainProduced
    if (grainProduced == null || grainProduced < 0) {
      throw ResponseStatusException(
          HttpStatus.BAD_REQUEST,
          "grainProduced must be a nonnegative integer",
      )
    }
    return store.complete(
        lease = TickLeaseKey(jobId = TickJobId(id), token = LeaseToken(token)),
        grainProduced = GrainAmount(grainProduced),
    )
  }

  @ExceptionHandler(WorldNotFound::class, TickJobNotFound::class)
  @ResponseStatus(HttpStatus.NOT_FOUND)
  fun notFound() = Unit

  @ExceptionHandler(LeaseConflict::class)
  @ResponseStatus(HttpStatus.CONFLICT)
  fun leaseConflict() = Unit
}
