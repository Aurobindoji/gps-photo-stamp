package com.gpsphotostamp.app.data

import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One value that belongs to a place (address, weather, small map). It is fetched when the place
 * changes and again when it is older than [refreshMs], retried with growing pauses while there is no
 * answer, and an answer for one place is never taken for another. Use it from the main thread only.
 */
class Keyed<K : Any, V : Any>(
    private val scope: CoroutineScope,
    private val refreshMs: Long = Long.MAX_VALUE,
    /** When refreshing keeps failing, the old value disappears after this time. */
    private val expireMs: Long = Long.MAX_VALUE,
    private val same: (K, K) -> Boolean = { a, b -> a == b },
    /** Places so close together that the old value will do until the new one arrives. */
    private val near: (K, K) -> Boolean = same,
    private val onChange: () -> Unit,
    private val fetch: suspend (K) -> V?,
) {
    private var wanted: K? = null
    private var job: Job? = null
    private var key: K? = null
    private var value: V? = null
    private var fetchedAt = 0L

    private val age: Long get() = SystemClock.elapsedRealtime() - fetchedAt

    /** The value for exactly this place, or null while it is not there. */
    fun get(k: K): V? = valueIf(k, same)

    /** The value for this place or one close by. */
    fun getNear(k: K): V? = valueIf(k, near)

    private fun valueIf(k: K, fits: (K, K) -> Boolean): V? {
        val mine = key ?: return null
        return if (fits(mine, k) && age < expireMs) value else null
    }

    /** Says which place counts now. Cheap to call again and again with the same one. */
    fun want(k: K) {
        val current = wanted
        val unchanged = current != null && same(current, k)
        val fresh = get(k) != null && age < refreshMs
        if (unchanged && (fresh || job?.isActive == true)) return
        wanted = k
        job?.cancel()
        if (fresh) return
        job = scope.launch {
            for (pause in PAUSES_MS) {
                val result = fetch(k)
                if (result != null) {
                    key = k
                    value = result
                    fetchedAt = SystemClock.elapsedRealtime()
                    onChange()
                    return@launch
                }
                delay(pause)
            }
        }
    }

    fun stop() {
        job?.cancel()
        wanted = null
    }

    private companion object {
        // After the last pause the next want() starts again from the beginning
        val PAUSES_MS = longArrayOf(3_000, 8_000, 20_000, 30_000, 30_000)
    }
}
