package io.polyverse.world

import java.time.Instant

data class Farm(val id: FarmId, val grainPerTick: GrainPerTick)

data class WorldView(
    val id: WorldId,
    val name: String,
    val ownerId: PlayerId?,
    val completedTick: TickNumber,
    val grain: GrainAmount,
    val farms: List<Farm>,
)

data class TickLease(
    val id: TickJobId,
    val worldId: WorldId,
    val tickNumber: TickNumber,
    val farmRates: List<GrainPerTick>,
    val leaseToken: LeaseToken,
    val leaseExpiresAt: Instant,
    val leaseDurationMs: Long,
)

data class TickLeaseKey(val jobId: TickJobId, val token: LeaseToken)

data class LeaseRenewal(val leaseExpiresAt: Instant)

data class TickResult(val grainProduced: Long?)

data class CompletedTick(
    val worldId: WorldId,
    val tickNumber: TickNumber,
    val grainProduced: GrainAmount,
) {
  init {
    require(tickNumber.value > 0) { "A completed tick must have a positive number" }
  }
}
