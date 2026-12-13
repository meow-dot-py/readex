package dev.nestorida.readex

import dev.nestorida.readex.data.remote.ApiRateLimiter
import dev.nestorida.readex.data.remote.DynamicConcurrencyGate
import dev.nestorida.readex.data.remote.OAuthErrorMapper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OAuthAndConcurrencyTest {

    @Test
    fun oauthErrorMapperSanitizesRawBodiesAndGivesStageHints() {
        val invalidClient = OAuthErrorMapper.mapTokenFailure(
            status = 401,
            rawBody = """{"error":"invalid_client","error_description":"secret-leak-sample"}""",
            refreshing = false,
        ).message.orEmpty()
        assertTrue(invalidClient.contains("invalid_client"))
        assertFalse(invalidClient.contains("secret-leak-sample"))

        val expiredRefresh = OAuthErrorMapper.mapTokenFailure(
            status = 400,
            rawBody = """{"error":"invalid_grant"}""",
            refreshing = true,
        ).message.orEmpty()
        assertTrue(expiredRefresh.contains("expired", ignoreCase = true))

        val htmlBody = OAuthErrorMapper.mapTokenFailure(
            status = 502,
            rawBody = "<html><body>internal-token-debug</body></html>",
            refreshing = false,
        ).message.orEmpty()
        assertFalse(htmlBody.contains("internal-token-debug"))
        assertTrue(htmlBody.contains("HTTP 502"))

        val rateLimited = OAuthErrorMapper.mapTokenFailure(429, "", false).message.orEmpty()
        assertTrue(rateLimited.contains("Too many", ignoreCase = true))
    }

    @Test
    fun concurrencyGateHonorsDynamicLimits() = runBlocking {
        val gate = DynamicConcurrencyGate(initialLimit = 1)
        for (limit in 1..4) {
            gate.setLimit(limit)
            val active = AtomicInteger(0)
            val peak = AtomicInteger(0)
            val barrier = CountDownLatch(limit)
            val jobs = (1..8).map {
                async(Dispatchers.IO) {
                    gate.withPermit {
                        val now = active.incrementAndGet()
                        peak.updateAndGet { old -> maxOf(old, now) }
                        barrier.countDown()
                        try {
                            assertTrue(barrier.await(5, TimeUnit.SECONDS))
                            Thread.sleep(15)
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }
            }
            jobs.awaitAll()
            assertEquals(limit, peak.get())
        }
    }

    @Test
    fun rateLimiterSpacesConsecutiveCalls() = runBlocking {
        var now = 0L
        val limiter = ApiRateLimiter(minIntervalMillis = 50L, clockMillis = { System.nanoTime() / 1_000_000L })
        val t0 = System.nanoTime() / 1_000_000L
        limiter.acquire()
        limiter.acquire()
        now = (System.nanoTime() / 1_000_000L) - t0
        assertTrue("Expected >= 40ms spacing, got ${now}ms", now >= 40L)
    }
}
