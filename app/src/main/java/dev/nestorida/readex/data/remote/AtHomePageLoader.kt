package dev.nestorida.readex.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.math.max

data class DecodedPage(
    val bitmap: Bitmap,
    val sourceWidth: Int,
    val sourceHeight: Int,
) {
    val aspectRatio: Float
        get() = if (sourceHeight > 0) sourceWidth.toFloat() / sourceHeight.toFloat() else 0.67f
}

/**
 * Dynamic concurrency limiter that respects runtime changes (1..4) without cancelling in-flight loads.
 */
class DynamicConcurrencyGate(initialLimit: Int = 2) {
    private data class State(val active: Int = 0, val limit: Int)

    private val state = MutableStateFlow(State(active = 0, limit = initialLimit.coerceIn(1, 4)))

    fun setLimit(newLimit: Int) {
        state.update { it.copy(limit = newLimit.coerceIn(1, 4)) }
    }

    suspend fun <T> withPermit(block: suspend () -> T): T {
        while (true) {
            val current = state.first { it.active < it.limit }
            if (state.compareAndSet(current, current.copy(active = current.active + 1))) break
        }
        return try {
            block()
        } finally {
            state.update { it.copy(active = (it.active - 1).coerceAtLeast(0)) }
        }
    }
}

/**
 * Fetches, caches (RAM + bounded disk cache), and decodes MangaDex@Home pages,
 * reporting network telemetry asynchronously per MangaDex@Home guidelines.
 */
class AtHomePageLoader(
    context: Context,
    private val httpClient: OkHttpClient,
) {
    private val diskCacheDir = File(context.applicationContext.cacheDir, "readex_pages").apply { mkdirs() }
    private val reportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reportClient = httpClient.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(3, TimeUnit.SECONDS)
        .writeTimeout(3, TimeUnit.SECONDS)
        .build()
    private val json = Json

    private val gate = DynamicConcurrencyGate(initialLimit = 2)
    private val keyLocks = Array(32) { Mutex() }

    private val bitmapCache = object : LruCache<String, DecodedPage>(32 * 1024) { // 32 MiB decoded cache
        override fun sizeOf(key: String, value: DecodedPage): Int =
            max(1, value.bitmap.allocationByteCount / 1024)
    }
    private val ratioCache = LruCache<String, Float>(512)

    fun setConcurrencyLimit(limit: Int) = gate.setLimit(limit)

    fun stableKey(url: String): String =
        if (url.contains("/data/")) "page:" + url.substringAfterLast("/data/") else "url:$url"

    fun cachedBitmap(url: String): DecodedPage? = bitmapCache.get(stableKey(url))

    fun knownAspectRatio(url: String): Float? = ratioCache.get(stableKey(url))

    /**
     * Fetches raw page bytes (using local disk cache when present, otherwise downloading via
     * MangaDex@Home with concurrency gating and mandatory telemetry reporting).
     */
    suspend fun fetchPageBytes(url: String, forceReload: Boolean = false): ByteArray = withContext(Dispatchers.IO) {
        val key = stableKey(url)
        val lock = keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size]
        lock.withLock {
            val file = diskFileFor(key)
            if (!forceReload && file.exists() && file.length() > 0L) {
                file.setLastModified(System.currentTimeMillis())
                file.readBytes()
            } else {
                gate.withPermit {
                    val downloaded = downloadAndReport(url)
                    writeDiskCache(file, downloaded)
                    downloaded
                }
            }
        }
    }

    /**
     * Decodes a local image file (e.g., extracted from an offline `.cbz`) through the same
     * bounded downsampler and 32 MiB RAM LRU cache as online pages.
     */
    suspend fun loadLocalFile(cacheKey: String, file: File): DecodedPage = withContext(Dispatchers.IO) {
        val key = stableKey(cacheKey)
        bitmapCache.get(key)?.let { return@withContext it }
        val lock = keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size]
        lock.withLock {
            bitmapCache.get(key)?.let { return@withContext it }
            if (!file.isFile || file.length() <= 0L) {
                throw IOException("Offline page file is missing.")
            }
            val decoded = decodeBitmap(file.readBytes())
            ratioCache.put(key, decoded.aspectRatio)
            bitmapCache.put(key, decoded)
            decoded
        }
    }

    suspend fun loadPage(url: String, forceReload: Boolean = false): DecodedPage = withContext(Dispatchers.IO) {
        val key = stableKey(url)
        if (!forceReload) {
            bitmapCache.get(key)?.let { return@withContext it }
        }
        val lock = keyLocks[(key.hashCode() and Int.MAX_VALUE) % keyLocks.size]
        lock.withLock {
            if (!forceReload) {
                bitmapCache.get(key)?.let { return@withContext it }
            }
            val file = diskFileFor(key)
            val bytes = if (!forceReload && file.exists() && file.length() > 0L) {
                file.setLastModified(System.currentTimeMillis())
                file.readBytes()
            } else {
                gate.withPermit {
                    val downloaded = downloadAndReport(url)
                    writeDiskCache(file, downloaded)
                    downloaded
                }
            }
            val decoded = decodeBitmap(bytes)
            ratioCache.put(key, decoded.aspectRatio)
            bitmapCache.put(key, decoded)
            decoded
        }
    }

    private suspend fun downloadAndReport(url: String): ByteArray {
        val started = SystemClock.elapsedRealtime()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", MangaDexApi.USER_AGENT)
            .build()
        val call = httpClient.newCall(request)
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) call.cancel()
        }
        var ok = false
        var cached = false
        var bytesCount = 0L
        var cancelledByCaller = false
        try {
            call.execute().use { response ->
                val code = response.code
                if (code !in 200..299) {
                    throw RemoteApiException(
                        statusCode = code,
                        retryAfterSeconds = response.header("Retry-After")?.toLongOrNull(),
                    )
                }
                cached = response.header("X-Cache")?.startsWith("HIT", ignoreCase = true) == true
                val data = response.body?.bytes() ?: throw IOException("Empty page response.")
                bytesCount = data.size.toLong()
                ok = true
                return data
            }
        } catch (e: IOException) {
            if (call.isCanceled()) {
                cancelledByCaller = true
                throw CancellationException("Page fetch cancelled", e)
            }
            throw e
        } finally {
            cancelHandle?.dispose()
            if (!cancelledByCaller) {
                val duration = (SystemClock.elapsedRealtime() - started).coerceAtLeast(0L)
                val host = runCatching { Uri.parse(url).host }.getOrNull()
                if (host != null && host.endsWith(".mangadex.network", ignoreCase = true)) {
                    reportScope.launch {
                        sendReport(url, ok, cached, bytesCount, duration)
                    }
                }
            }
        }
    }

    private fun sendReport(url: String, success: Boolean, cached: Boolean, bytes: Long, duration: Long) {
        runCatching {
            val payload = json.encodeToString(
                AtHomeReportRequest(
                    url = url,
                    success = success,
                    cached = cached,
                    bytes = bytes,
                    duration = duration,
                ),
            )
            val req = Request.Builder()
                .url("https://api.mangadex.network/report")
                .header("User-Agent", MangaDexApi.USER_AGENT)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            reportClient.newCall(req).execute().close()
        }
    }

    private fun decodeBitmap(data: ByteArray): DecodedPage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw IOException("Image could not be decoded.")
        }
        var sampleSize = 1
        while (
            max(bounds.outWidth, bounds.outHeight) / sampleSize > 4096 ||
            (bounds.outWidth.toLong() * bounds.outHeight.toLong()) / (sampleSize.toLong() * sampleSize.toLong()) > 8_000_000L
        ) {
            sampleSize *= 2
        }
        val bitmap = BitmapFactory.decodeByteArray(
            data,
            0,
            data.size,
            BitmapFactory.Options().apply { inSampleSize = sampleSize },
        ) ?: throw IOException("Image could not be decoded.")
        return DecodedPage(
            bitmap = bitmap,
            sourceWidth = bounds.outWidth,
            sourceHeight = bounds.outHeight,
        )
    }

    private fun diskFileFor(key: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return File(diskCacheDir, "$hex.img")
    }

    private fun writeDiskCache(target: File, data: ByteArray) {
        runCatching {
            val tmp = File(diskCacheDir, "${target.name}.tmp")
            tmp.writeBytes(data)
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            trimDiskCacheIfNeeded()
        }
    }

    private fun trimDiskCacheIfNeeded(maxBytes: Long = 96L * 1024L * 1024L) {
        val files = diskCacheDir.listFiles()?.filter { it.isFile && it.name.endsWith(".img") } ?: return
        var total = files.sumOf { it.length() }
        if (total <= maxBytes) return
        for (file in files.sortedBy { it.lastModified() }) {
            if (total <= maxBytes * 3 / 4) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }
}
