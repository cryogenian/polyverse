package io.polyverse.world

import java.time.Instant
import java.util.UUID

data class Farm(val id: UUID, val grainPerTick: Int)

data class WorldView(
    val id: UUID,
    val name: String,
    val ownerId: UUID?,
    val completedTick: Long,
    val grain: Long,
    val farms: List<Farm>,
)

data class TickLease(
    val id: UUID,
    val worldId: UUID,
    val tickNumber: Long,
    val farmRates: List<Int>,
    val leaseToken: UUID,
    val leaseExpiresAt: Instant,
    val leaseDurationMs: Long,
)

data class TickLeaseKey(val jobId: UUID, val token: UUID)

data class LeaseRenewal(val leaseExpiresAt: Instant)

data class TickResult(val grainProduced: Long?)

data class CompletedTick(val worldId: UUID, val tickNumber: Long, val grainProduced: Long)
