package dev.nestorida.readex

import dev.nestorida.readex.data.remote.ApiRateLimiter
import dev.nestorida.readex.data.remote.DynamicConcurrencyGate
import dev.nestorida.readex.data.remote.OAuthErrorMapper
import dev.nestorida.readex.data.remote.RemoteApiException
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
    fun oauthErrorMapperFlagsOnlyUnrecoverableSessions() {
        // Real body returned by auth.mangadex.org for a fake personal client (verified 2026-12-13).
        val realInvalidClient = OAuthErrorMapper.mapTokenFailure(
            status = 401,
            rawBody = """{"error":"invalid_client","error_description":"Invalid client or Invalid client credentials"}""",
            refreshing = false,
        )
        assertEquals("invalid_client", realInvalidClient.errorCode)
        assertTrue(realInvalidClient.isSessionDead)
        assertTrue(realInvalidClient.message.orEmpty().contains("personal-client"))

        val badPassword = OAuthErrorMapper.mapTokenFailure(
            status = 401,
            rawBody = """{"error":"invalid_grant","error_description":"Invalid user credentials"}""",
            refreshing = false,
        )
        assertTrue(badPassword.message.orEmpty().contains("username or password"))

        assertFalse(OAuthErrorMapper.mapTokenFailure(429, "", true).isSessionDead)
        assertFalse(OAuthErrorMapper.mapTokenFailure(503, "<html></html>", true).isSessionDead)
        assertFalse(
            OAuthErrorMapper.mapTokenFailure(503, """{"error":"temporarily_unavailable"}""", true).isSessionDead,
        )
    }

    @Test
    fun profileFetchFailureExplainsMissingTokenSubClaim() {
        val rawBody = """{"result":"error","errors":[{"id":"66ea0c0a","status":400,"title":"bad_request_http_exception","detail":"Invalid token sub format","context":null}]}"""
        val detail = OAuthErrorMapper.extractApiDetail(rawBody)
        assertEquals("Invalid token sub format", detail)

        val mapped = OAuthErrorMapper.mapProfileFetchFailure(
            RemoteApiException(statusCode = 400, apiDetail = detail),
        ).message.orEmpty()
        assertTrue(mapped.contains("Invalid token sub format"))
        assertTrue(mapped.contains("not your password", ignoreCase = true))

        val generic = OAuthErrorMapper.mapProfileFetchFailure(
            RemoteApiException(statusCode = 500, apiDetail = null),
        ).message.orEmpty()
        assertTrue(generic.contains("HTTP 500"))
        assertEquals(null, OAuthErrorMapper.extractApiDetail("<html>502 Bad Gateway</html>"))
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
