package dev.nestorida.readex.data.remote

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Shared token-spacing rate limiter for MangaDex API calls across UI and WorkManager.
 * Default spacing (260 ms) stays comfortably under MangaDex's 5 req/s global limit.
 */
class ApiRateLimiter(
    private val minIntervalMillis: Long = 260L,
    private val clockMillis: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private val mutex = Mutex()
    private var lastCallMillis = Long.MIN_VALUE

    suspend fun acquire() {
        mutex.withLock {
            val now = clockMillis()
            if (lastCallMillis != Long.MIN_VALUE) {
                val wait = minIntervalMillis - (now - lastCallMillis)
                if (wait > 0L) delay(wait)
            }
            lastCallMillis = clockMillis()
        }
    }
}
