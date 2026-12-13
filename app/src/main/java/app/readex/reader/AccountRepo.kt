package app.readex.reader

import android.content.Context
import androidx.room.Room
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URL
import java.net.URLEncoder
import javax.net.ssl.HttpsURLConnection

internal interface DexGateway {
    suspend fun token(form:Map<String,String>):JSONObject
    suspend fun request(path:String,params:List<Pair<String,String>>,token:String?,body:JSONObject?):JSONObject
}
internal fun tokenFailure(status:Int, body:String, refreshing:Boolean):IOException {
    val json=try { JSONObject(body) } catch(_:org.json.JSONException){ null }
    val code=json?.optString("error").orEmpty()
    val detail=json?.optString("error_description").orEmpty()
    val hint=when(code){
        "invalid_client" -> "Check the full personal-client-… ID and its matching secret in MangaDex settings."
        "unauthorized_client" -> "Check that your personal client is approved and active for this account."
        "invalid_grant" -> when {
            refreshing -> "Reconnect your account to renew the session."
            detail.equals("Account is not fully set up",ignoreCase=true) -> "Sign in on the MangaDex website and complete any required account steps."
            detail.equals("Invalid user credentials",ignoreCase=true) -> "MangaDex rejected the account credentials. Check that the username and password work on its website."
            else -> "Check your MangaDex account credentials and that this account owns the personal client."
        }
        "invalid_request","unsupported_grant_type","invalid_scope" -> "MangaDex rejected the OAuth request format."
        "access_denied" -> "Access was denied. Check your account and client approval on MangaDex."
        "temporarily_unavailable","server_error" -> "The MangaDex login service is unavailable. Try again later."
        else -> return IOException("MangaDex token request (HTTP "+status+"). No recognized OAuth code was returned.")
    }
    return IOException("MangaDex token request (HTTP "+status+" · "+code+"). "+hint)
}
internal object LiveDexGateway:DexGateway {
    override suspend fun request(path:String,params:List<Pair<String,String>>,token:String?,body:JSONObject?)=
        MangaDex.api(path,params,token,body)

    override suspend fun token(form:Map<String,String>):JSONObject = withContext(Dispatchers.IO) {
        val conn=URL("https://auth.mangadex.org/realms/mangadex/protocol/openid-connect/token").openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects=false
            conn.connectTimeout=15000;conn.readTimeout=20000;conn.requestMethod="POST";conn.doOutput=true
            conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
            val payload=form.entries.joinToString("&"){ (k,v)->k+"="+URLEncoder.encode(v,"UTF-8") }
            conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            when(val status=conn.responseCode){
                in 200..299->JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                429->throw IOException("Too many sign-in attempts. Please wait before trying again.")
                else->{
                    val body=conn.errorStream?.bufferedReader()?.use { reader->
                        val chars=CharArray(4096)
                        val count=reader.read(chars)
                        if(count>0) String(chars,0,count) else ""
                    }.orEmpty()
                    throw tokenFailure(status,body,form["grant_type"]=="refresh_token")
                }
            }
        } finally {conn.disconnect()}
    }
}

internal data class Identity(val id:String,val name:String)
internal val statuses=linkedMapOf("reading" to "Reading","plan_to_read" to "Plan to read","on_hold" to "On hold",
    "re_reading" to "Rereading","completed" to "Completed","dropped" to "Dropped")
internal fun JSONArray.strings()=(0 until length()).map { getString(it) }
internal fun JSONObject.mapStrings()=keys().asSequence().associateWith { getString(it) }
internal data class ShelfList(val id:String,val name:String,val visibility:String,val members:List<String>)
internal data class LibraryView(val titles:Map<String,String>,val status:Map<String,String>,val follows:Set<String>,val lists:List<ShelfList>,val pending:Int)
internal class AccountRepo(
    private val vault:SessionVault,private val db:LibraryDb,private val gateway:DexGateway=LiveDexGateway
) {
    companion object {
        @Volatile private var instance:AccountRepo?=null
        fun get(context:Context):AccountRepo=instance?:synchronized(this){instance?:AccountRepo(SessionVault(context.applicationContext),
            Room.databaseBuilder(context.applicationContext,LibraryDb::class.java,"library.db").build()).also { instance=it }}
    }
    private val data=db.records()
    private val lock=Mutex()
    private var session:JSONObject?=null
    val identity=MutableStateFlow<Identity?>(null)
    val revision=MutableStateFlow(0)
    private var initialized=false
    private fun publish(s:JSONObject?){
        session=s
        identity.value=s?.let { Identity(it.getString("owner"),it.getString("name")) }
    }
    suspend fun initialize()=withContext(Dispatchers.IO){lock.withLock {
        if(!initialized){publish(vault.read());initialized=true}
    }}
    suspend fun login(client:String,secret:String,user:String,password:String,otp:String)=withContext(Dispatchers.IO){lock.withLock {
        val form=mutableMapOf("grant_type" to "password","client_id" to client,"client_secret" to secret,
            "username" to user,"password" to password)
        if(otp.isNotBlank()) form["totp"]=otp
        val s=gateway.token(form)
        val profile=try {gateway.request("/user/me",emptyList(),s.getString("access_token"),null)}
            catch(e:RemoteError){throw IOException("MangaDex issued the token, but the profile request (/user/me) returned HTTP "+e.status+".")}
        val me=profile.getJSONObject("data")
        s.put("owner",me.getString("id")).put("name",me.getJSONObject("attributes").getString("username"))
            .put("client",client).put("secret",secret).put("expires",expiry(s))
        vault.save(s);publish(s);initialized=true
    }}
    suspend fun logout()=withContext(Dispatchers.IO){lock.withLock {vault.clear();publish(null);initialized=true}}
    private fun expiry(s:JSONObject)=System.currentTimeMillis()+s.optLong("expires_in",60)*1000
    private suspend fun refresh(s:JSONObject){
        val reply=gateway.token(mapOf("grant_type" to "refresh_token","client_id" to s.getString("client"),
            "client_secret" to s.getString("secret"),"refresh_token" to s.getString("refresh_token")))
        s.put("access_token",reply.getString("access_token")).put("expires",expiry(reply))
        if(reply.has("refresh_token")) s.put("refresh_token",reply.getString("refresh_token"))
        vault.save(s)
    }
    private suspend fun api(owner:String,path:String,params:List<Pair<String,String>> = emptyList(),body:JSONObject?=null):JSONObject {
        val s=session?.takeIf { it.optString("owner")==owner } ?: throw IOException("Connect this MangaDex account to sync.")
        if(System.currentTimeMillis()+20000>s.getLong("expires")) refresh(s)
        return try {gateway.request(path,params,s.getString("access_token"),body)}
        catch(e:RemoteError){
            if(e.status!=401) throw e
            refresh(s);gateway.request(path,params,s.getString("access_token"),body)
        }
    }
    private fun obj(owner:String,key:String)=JSONObject(data.get(owner,key)?:"{}")
    private fun put(owner:String,key:String,value:String)=data.put(LibraryDb.Entry(owner,key,value))
    private suspend fun pages(owner:String,path:String):List<JSONObject>{
        val rows=mutableListOf<JSONObject>()
        do {
            val r=api(owner,path,listOf("limit" to "100","offset" to rows.size.toString()))
            val part=r.getJSONArray("data")
            for(i in 0 until part.length()) rows+=part.getJSONObject(i)
        } while(part.length()>0&&rows.size<r.getInt("total"))
        return rows
    }
    private fun title(item:JSONObject):String?{
        val a=item.getJSONObject("attributes")
        if(a.optString("contentRating")!="safe") return null
        val t=a.getJSONObject("title")
        if(t.has("en")) return t.getString("en")
        val alt=a.optJSONArray("altTitles")?:JSONArray()
        for(i in 0 until alt.length()) alt.getJSONObject(i).optString("en").takeIf { it.isNotBlank() }?.let{return it}
        return t.keys().asSequence().firstOrNull()?.let { t.getString(it) }
    }
    suspend fun downloadLibrary(owner:String)=withContext(Dispatchers.IO){lock.withLock {
        flushLocked(owner)
        val status=api(owner,"/manga/status").getJSONObject("statuses")
        val followed=pages(owner,"/user/follows/manga")
        val lists=pages(owner,"/user/list")
        val titles=JSONObject()
        val follows=JSONArray()
        val ids=status.keys().asSequence().toMutableSet()
        for(item in followed) title(item)?.let { val id=item.getString("id");titles.put(id,it);follows.put(id) }
        val collections=JSONArray()
        for(item in lists){
            val a=item.getJSONObject("attributes")
            val links=item.optJSONArray("relationships")?:JSONArray()
            val members=JSONArray()
            for(i in 0 until links.length()) {
                val rel=links.getJSONObject(i)
                if(rel.optString("type")=="manga"){val id=rel.getString("id");members.put(id);ids+=id}
            }
            collections.put(JSONObject().put("id",item.getString("id")).put("name",a.getString("name"))
                .put("visibility",a.optString("visibility")).put("members",members))
        }
        for(batch in ids.filterNot { titles.has(it) }.chunked(80)){
            val params=batch.map { "ids[]" to it }+listOf("contentRating[]" to "safe","limit" to "100")
            val items=api(owner,"/manga",params).getJSONArray("data")
            for(i in 0 until items.length()){val item=items.getJSONObject(i);title(item)?.let{titles.put(item.getString("id"),it)}}
        }
        db.runInTransaction(Runnable {
            put(owner,"titles",titles.toString());put(owner,"status",status.toString())
            put(owner,"follows",follows.toString());put(owner,"lists",collections.toString())
        })
        revision.value++
    }}
    suspend fun library(owner:String)=withContext(Dispatchers.IO){
        val collections=JSONArray(data.get(owner,"lists")?:"[]")
        LibraryView(obj(owner,"titles").mapStrings(),obj(owner,"status").mapStrings(),
            JSONArray(data.get(owner,"follows")?:"[]").strings().toSet(),(0 until collections.length()).map { i->
                val l=collections.getJSONObject(i)
                ShelfList(l.getString("id"),l.getString("name"),l.getString("visibility"),l.getJSONArray("members").strings())
            },data.pending(owner).size)
    }
    suspend fun markers(owner:String,manga:String)=withContext(Dispatchers.IO){obj(owner,"read:"+manga).mapStrings().keys}
    suspend fun fetchMarkers(owner:String,manga:String)=withContext(Dispatchers.IO){lock.withLock {
        val marks=JSONObject()
        api(owner,"/manga/$manga/read").getJSONArray("data").strings().forEach { marks.put(it,"1") }
        data.pending(owner).filter { it.name.startsWith("pending:read:$manga:") }.forEach{
            val chapter=it.name.substringAfterLast(':')
            if(it.value=="1") marks.put(chapter,"1") else marks.remove(chapter)
        }
        put(owner,"read:"+manga,marks.toString());revision.value++
        if(data.get(owner,"pending:status:"+manga)==null){
            val response=try {api(owner,"/manga/$manga/status")}
                catch(e:RemoteError){if(e.status==404) JSONObject() else throw e}
            val status=obj(owner,"status")
            if(response.isNull("status")) status.remove(manga) else status.put(manga,response.getString("status"))
            put(owner,"status",status.toString());revision.value++
        }
    }}
    suspend fun queue(owner:String,manga:String,title:String,status:String?=null,chapter:String?=null,read:Boolean=true)=withContext(Dispatchers.IO){
        lock.withLock {
            check(identity.value?.id==owner)
            db.runInTransaction(Runnable {
                if(chapter==null){
                    require(status!=null&&(status.isEmpty()||status in statuses))
                    val all=obj(owner,"status")
                    if(status.isEmpty()) all.remove(manga) else all.put(manga,status)
                    put(owner,"status",all.toString());put(owner,"titles",obj(owner,"titles").put(manga,title).toString())
                    put(owner,"pending:status:"+manga,status)
                } else {
                    val marks=obj(owner,"read:"+manga)
                    if(read) marks.put(chapter,"1") else marks.remove(chapter)
                    put(owner,"read:"+manga,marks.toString());put(owner,"pending:read:$manga:$chapter",if(read)"1" else "0")
                }
            })
            revision.value++
        }
    }
    suspend fun flush(owner:String)=withContext(Dispatchers.IO){lock.withLock {flushLocked(owner)}}
    private suspend fun flushLocked(owner:String){
        for(edit in data.pending(owner)){
            val parts=edit.name.split(':')
            if(parts[1]=="status") api(owner,"/manga/${parts[2]}/status",body=JSONObject()
                .put("status",if(edit.value.isEmpty()) JSONObject.NULL else edit.value))
            else api(owner,"/manga/${parts[2]}/read",body=JSONObject()
                .put(if(edit.value=="1") "chapterIdsRead" else "chapterIdsUnread",JSONArray().put(parts[3])))
            data.acknowledge(owner,edit.name,edit.value);revision.value++
        }
    }
}

