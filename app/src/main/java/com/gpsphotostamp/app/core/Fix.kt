package com.gpsphotostamp.app.core

import kotlin.math.max

/** One position report from the phone. [elapsedMs] is on the clock that keeps running while the phone sleeps. */
data class Fix(
    val position: LatLng,
    val altitudeMeters: Double?,
    val accuracyMeters: Float?,
    val speedMps: Float?,
    val provider: String,
    val elapsedMs: Long,
) {
    fun ageMs(nowMs: Long): Long = nowMs - elapsedMs
}

enum class GpsStatus { NO_PERMISSION, OFF, SEARCHING, WEAK, LOCKED }

/** Which position report to believe, and for how long. */
object FixPolicy {
    /** After this time any newer report is better than the one we have. */
    const val FRESH_MS = 30_000L

    /** Older positions are never stamped: the phone may have moved on since. */
    const val USABLE_MS = 120_000L

    private const val LOCK_ACCURACY_M = 50f
    private const val WALKING_MPS = 3f

    /**
     * Whether [new] should replace [old]. A coarse network position must not push out a good, recent
     * GPS one. The old position gets less certain with every second the phone may have moved.
     */
    fun replaces(new: Fix, old: Fix?, nowMs: Long): Boolean {
        if (old == null) return true
        if (new.elapsedMs < old.elapsedMs) return false
        if (new.provider == old.provider || old.ageMs(nowMs) > FRESH_MS) return true
        val oldAccuracy = old.accuracyMeters ?: return true
        val newAccuracy = new.accuracyMeters ?: return false
        val drift = (new.elapsedMs - old.elapsedMs) / 1000f * max(WALKING_MPS, old.speedMps ?: 0f)
        return newAccuracy <= (oldAccuracy + drift) * 1.5f + 5f
    }

    fun usable(fix: Fix?, nowMs: Long): Fix? = fix?.takeIf { it.ageMs(nowMs) <= USABLE_MS }

    fun status(permitted: Boolean, switchedOn: Boolean, fix: Fix?, nowMs: Long): GpsStatus {
        val current = usable(fix, nowMs)
        return when {
            !permitted -> GpsStatus.NO_PERMISSION
            !switchedOn -> GpsStatus.OFF
            current == null -> GpsStatus.SEARCHING
            (current.accuracyMeters ?: Float.MAX_VALUE) <= LOCK_ACCURACY_M && current.ageMs(nowMs) <= USABLE_MS / 2 -> GpsStatus.LOCKED
            else -> GpsStatus.WEAK
        }
    }
}
