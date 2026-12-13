package app.readex.reader

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlin.math.max
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

data class Book(val id: String, val title: String, val cover: String, val description: String)
data class Chapter(val id: String, val title: String, val lang: String, val group: String, val external: String)
data class PageImage(val bitmap: Bitmap, val width: Int, val height: Int)
data class Manifest(val urls: List<String>)

private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }
private fun JSONObject.localized(): String = optString("en").ifBlank {
    keys().asSequence().map { optString(it) }.firstOrNull { it.isNotBlank() }.orEmpty()
}
private fun JSONObject.field(key: String) = if (isNull(key)) "" else optString(key)
class RemoteError(val status: Int, retry: String?) : IOException(when(status) {
    401 -> "Please reconnect your MangaDex account."
    403 -> "MangaDex denied this action. Check your personal client's permissions."
    429 -> "MangaDex is busy. Try again" + (retry?.toLongOrNull()?.takeIf { it in 1..3600 }?.let { " in ${it}s." } ?: " shortly.")
    404 -> "This release is no longer available."
    else -> "Server returned HTTP $status."
})
object MangaDex {
    private val gate = Mutex()
    private var lastRequest = 0L
    private val cache = object : LruCache<String, PageImage>(24 * 1024) {
        override fun sizeOf(key: String, value: PageImage) = max(1, value.bitmap.allocationByteCount / 1024)
    }
    // Hash and filename identify the same page across MangaDex@Home server rotations.
    private fun pageKey(url:String) = "page:" + url.substringAfterLast("/data/")
    private val pageBytes = object : LruCache<String, ByteArray>(32 * 1024 * 1024) {
        override fun sizeOf(key:String, value:ByteArray) = value.size
    }
    private val pageRatios = LruCache<String, Float>(512)
    private val imageLocks = Array(32) { Mutex() }
    private data class Slots(val active:Int=0,val limit:Int=2)
    private val slots=MutableStateFlow(Slots())
    fun limitPages(value:Int){ slots.update { it.copy(limit=value.coerceIn(1,4)) } }
    internal suspend fun <T> withPageSlot(action:()->T):T {
        while(true){
            val free=slots.first { it.active<it.limit }
            if(slots.compareAndSet(free,free.copy(active=free.active+1))) break
        }
        try { return action() } finally { slots.update { it.copy(active=it.active-1) } }
    }
    fun cachedPage(url:String): PageImage? = cache.get(pageKey(url))
    fun knownRatio(url:String): Float? = pageRatios.get(pageKey(url))
    private const val service = "https://api.mangadex.org"
    val langs = linkedMapOf("en" to "English", "es" to "Spanish (Spain)", "es-la" to "Spanish (Latin America)")

    private fun connection(address: String): HttpsURLConnection {
        return (URL(address).openConnection() as HttpsURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 25000
            setRequestProperty("User-Agent", "Readex/0.1 (personal Android reader)")
        }
    }
    suspend fun api(path: String, params: List<Pair<String,String>> = emptyList(), token:String?=null, body:JSONObject?=null): JSONObject = withContext(Dispatchers.IO) {
        gate.withLock {
            delay((260 - (SystemClock.elapsedRealtime()-lastRequest)).coerceAtLeast(0))
            lastRequest = SystemClock.elapsedRealtime()
        }
        val uri = Uri.parse(service+path).buildUpon()
        params.forEach { (key,value) -> uri.appendQueryParameter(key,value) }
        val conn = connection(uri.toString())
        try {
            if(token!=null){
                conn.instanceFollowRedirects=false
                conn.setRequestProperty("Authorization","Bearer "+token)
            }
            if(body!=null){
                conn.requestMethod="POST"
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json")
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            if (code !in 200..299) throw RemoteError(code,conn.getHeaderField("Retry-After"))
            JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
        } finally { conn.disconnect() }
    }
    suspend fun genres(): List<Pair<String,String>> = api("/manga/tag").getJSONArray("data").objects()
        .filter { it.getJSONObject("attributes").optString("group")=="genre" }
        .map { it.getString("id") to it.getJSONObject("attributes").getJSONObject("name").localized() }
        .sortedBy { it.second }

    suspend fun books(query: String, recent: Boolean, offset: Int, language:String, genre:String): Pair<List<Book>,Boolean> {
        val params = mutableListOf("limit" to "16", "offset" to offset.toString(), "includes[]" to "cover_art", "contentRating[]" to "safe")
        (if(language.isBlank()) langs.keys else listOf(language)).forEach { params += "availableTranslatedLanguage[]" to it }
        if(genre.isNotBlank()) params += "includedTags[]" to genre
        if(query.isNotBlank()) params += "title" to query.trim()
        else params += (if(recent) "order[latestUploadedChapter]" else "order[followedCount]") to "desc"
        val result = api("/manga",params)
        val list = result.getJSONArray("data").objects().map { item ->
            val id = item.getString("id")
            val a = item.getJSONObject("attributes")
            val cover = item.getJSONArray("relationships").objects().firstOrNull { it.optString("type")=="cover_art" }
                ?.optJSONObject("attributes")?.optString("fileName").orEmpty()
            val title = a.getJSONObject("title")
            val alt = a.optJSONArray("altTitles")?.objects()?.firstOrNull { it.has("en") }?.optString("en")
            Book(id,title.optString("en").ifBlank { alt ?: title.localized() },
                if(cover.isBlank()) "" else "https://uploads.mangadex.org/covers/$id/$cover.256.jpg",
                a.getJSONObject("description").localized())
        }
        return list to (offset+list.size<result.optInt("total") && list.isNotEmpty())
    }
    suspend fun chapters(id: String, lang: String, offset: Int): Pair<List<Chapter>,Boolean> {
        val params = mutableListOf("limit" to "40","offset" to offset.toString(),"order[volume]" to "desc","order[chapter]" to "desc","includes[]" to "scanlation_group","contentRating[]" to "safe")
        (if(lang.isBlank()) langs.keys else listOf(lang)).forEach { params += "translatedLanguage[]" to it }
        val result = api("/manga/$id/feed",params)
        val list = result.getJSONArray("data").objects().map { item ->
            val a = item.getJSONObject("attributes")
            val name = listOfNotNull(a.field("volume").takeIf(String::isNotBlank)?.let { "Vol. $it" },
                a.field("chapter").takeIf(String::isNotBlank)?.let { "Ch. $it" },a.field("title").takeIf(String::isNotBlank)).joinToString(" · ").ifBlank { "Unnumbered chapter" }
            val group = item.getJSONArray("relationships").objects().filter { it.optString("type")=="scanlation_group" }
                .mapNotNull { it.optJSONObject("attributes")?.optString("name") }.joinToString(", ").ifBlank { "Group not listed" }
            Chapter(item.getString("id"),name,a.field("translatedLanguage"),group,a.field("externalUrl"))
        }
        return list to (offset+list.size<result.optInt("total") && list.isNotEmpty())
    }
    suspend fun manifest(id: String): Manifest {
        val r = api("/at-home/server/$id",listOf("forcePort443" to "true"))
        val a = r.getJSONObject("chapter")
        val names = a.getJSONArray("data")
        if(names.length()==0) throw IOException("This chapter has no hosted pages.")
        val base = r.getString("baseUrl").trimEnd('/')
        val hash = a.getString("hash")
        return Manifest((0 until names.length()).map { "$base/data/$hash/"+Uri.encode(names.getString(it)) })
    }
    suspend fun parentManga(chapter:String):String {
        val links=api("/chapter/$chapter").getJSONObject("data").getJSONArray("relationships").objects()
        return links.firstOrNull { it.optString("type")=="manga" }?.getString("id")
            ?: throw IOException("Could not identify this chapter's manga.")
    }
    suspend fun image(url: String, page: Boolean): PageImage = withContext(Dispatchers.IO) {
        val key=if(page) pageKey(url) else url
        cache.get(key)?.let { return@withContext it }
        imageLocks[(key.hashCode() and Int.MAX_VALUE) % imageLocks.size].withLock {
            cache.get(key) ?: if(page) withPageSlot {
                val bytes=pageBytes.get(key) ?: downloadImage(url,true)
                val result=decode(bytes)
                pageRatios.put(key,result.width.toFloat()/result.height)
                pageBytes.put(key,bytes)
                cache.put(key,result)
                result
            } else decode(downloadImage(url,false)).also { cache.put(key,it) }
        }
    }

    private fun decode(data:ByteArray):PageImage {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds=true }
        BitmapFactory.decodeByteArray(data,0,data.size,bounds)
        var sample = 1
        while(max(bounds.outWidth,bounds.outHeight)/sample>4096 ||
            (bounds.outWidth.toLong()*bounds.outHeight)/(sample.toLong()*sample)>7000000L) sample*=2
        val bitmap = BitmapFactory.decodeByteArray(data,0,data.size,BitmapFactory.Options().apply { inSampleSize=sample })
            ?: throw IOException("This image could not be decoded.")
        return PageImage(bitmap,bounds.outWidth,bounds.outHeight)
    }

    private fun downloadImage(url:String,page:Boolean):ByteArray {
        val start = SystemClock.elapsedRealtime()
        val conn = connection(url)
        var bytes = 0
        var ok = false
        var edgeCached = false
        try {
            val code = conn.responseCode
            if(code !in 200..299) throw RemoteError(code,conn.getHeaderField("Retry-After"))
            edgeCached = conn.getHeaderField("X-Cache")?.startsWith("HIT",true)==true
            val data = conn.inputStream.use { it.readBytes() }
            bytes = data.size
            ok = true
            return data
        } finally {
            conn.disconnect()
            if(page && Uri.parse(url).host?.endsWith(".mangadex.network")==true) {
                val report = JSONObject().put("url",url).put("success",ok).put("cached",edgeCached)
                    .put("bytes",bytes).put("duration",SystemClock.elapsedRealtime()-start)
                val endpoint = connection("https://api.mangadex.network/report")
                try {
                    endpoint.connectTimeout=2500
                    endpoint.readTimeout=2500
                    endpoint.requestMethod="POST"
                    endpoint.doOutput=true
                    endpoint.setRequestProperty("Content-Type","application/json")
                    endpoint.outputStream.use { it.write(report.toString().toByteArray()) }
                    endpoint.responseCode
                } catch (_: IOException) {} finally { endpoint.disconnect() }
            }
        }
    }
}

