package io.polyverse.world

import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

@JvmInline value class WorldId(val value: UUID)

@JvmInline value class PlayerId(val value: UUID)

@JvmInline value class FarmId(val value: UUID)

@JvmInline value class TickJobId(val value: UUID)

@JvmInline value class LeaseToken(val value: UUID)

@JvmInline
internal value class TickLeaseDuration(val value: Duration) {
  init {
    require(value.isFinite() && value >= 1.seconds) {
      "Tick leases must have a finite duration of at least one second"
    }
  }
}

@JvmInline
value class TickNumber(val value: Long) {
  init {
    require(value >= 0) { "Tick number must be nonnegative" }
  }
}

@JvmInline
value class GrainAmount(val value: Long) {
  init {
    require(value >= 0) { "Grain amount must be nonnegative" }
  }
}

@JvmInline
value class GrainPerTick(val value: Int) {
  init {
    require(value > 0) { "Grain production rate must be positive" }
  }
}
