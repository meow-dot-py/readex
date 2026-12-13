package app.readex.reader

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll

@RunWith(AndroidJUnit4::class)
class LibrarySyncTest {
    @Test fun loginErrorsGiveSafeStageSpecificHints(){
        val raw=JSONObject().put("error","invalid_client").put("error_description","private-sample").toString()
        val client=tokenFailure(401,raw,false).message.orEmpty()
        assertTrue(client.contains("invalid_client"))
        assertFalse(client.contains("private-sample"))
        val grant=JSONObject().put("error","invalid_grant").toString()
        assertTrue(tokenFailure(400,grant,true).message.orEmpty().contains("renew"))
        assertTrue(tokenFailure(400,grant,false).message.orEmpty().contains("owns"))
        assertFalse(tokenFailure(400,"<html>private-sample</html>",false).message.orEmpty().contains("private-sample"))
        assertTrue(tokenFailure(400,"",false).message.orEmpty().contains("HTTP 400"))
    }
    @Test fun pageQueueHonorsSelectedLimit()=runBlocking {
        try {
            for(limit in 1..4){
                MangaDex.limitPages(limit)
                val active=AtomicInteger()
                val peak=AtomicInteger()
                val ready=CountDownLatch(limit)
                val jobs=(1..8).map {async(Dispatchers.IO){
                    MangaDex.withPageSlot {
                        val current=active.incrementAndGet()
                        peak.updateAndGet { old->maxOf(old,current) }
                        ready.countDown()
                        try {assertTrue(ready.await(5,TimeUnit.SECONDS));Thread.sleep(15)}
                        finally {active.decrementAndGet()}
                    }
                }}
                jobs.awaitAll()
                assertEquals(limit,peak.get())
            }
        } finally {MangaDex.limitPages(2)}
    }
    @Test fun offlineEditsAreAccountScopedAndReplayedAfterRefresh()=runBlocking {
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val db=Room.inMemoryDatabaseBuilder(ctx,LibraryDb::class.java).build()
        val vault=SessionVault(ctx,"instrumentation-session")
        val fake=Fixture()
        val repo=AccountRepo(vault,db,fake)
        try {
            repo.login("demo-client","sample-secret","alice","sample-password","")
            assertFalse(vault.read()!!.toString().contains("sample-password"))
            val raw=ctx.getSharedPreferences("instrumentation-session",0).all.toString()
            assertFalse(raw.contains("sample-secret"))
            val restored=AccountRepo(vault,db,fake)
            restored.initialize()
            assertEquals("alice",restored.identity.value!!.id)
            repo.downloadLibrary("alice")
            val initial=repo.library("alice")
            assertEquals("Reading fixture",initial.titles["book"])
            assertEquals("reading",initial.status["book"])
            assertEquals(setOf("book"),initial.follows)
            assertEquals("private",initial.lists.single().visibility)
            assertEquals(listOf("book"),initial.lists.single().members)
            repo.fetchMarkers("alice","book")
            assertTrue("a" in repo.markers("alice","book"))
            fake.offline=true
            repo.queue("alice","book","Reading fixture",status="completed")
            repo.queue("alice","book","Reading fixture",chapter="a",read=false)
            try {repo.flush("alice");fail("Expected offline failure")} catch(_:IOException){}
            assertEquals("completed",repo.library("alice").status["book"])
            assertTrue(repo.markers("alice","book").isEmpty())
            assertEquals(2,repo.library("alice").pending)
            repo.logout()
            fake.offline=false
            repo.login("demo-client","sample-secret","bob","temp","")
            repo.flush("bob")
            assertTrue(fake.writes.isEmpty())
            assertEquals(0,repo.library("bob").pending)
            repo.logout()
            repo.login("demo-client","sample-secret","alice","temp","")
            fake.expireNext=true
            repo.flush("alice")
            assertEquals(1,fake.refreshes)
            assertEquals(2,fake.writes.size)
            assertEquals(0,repo.library("alice").pending)
            repo.flush("alice")
            assertEquals(2,fake.writes.size)
        } finally {vault.clear();db.close()}
    }

    private class Fixture:DexGateway {
        var who="alice"
        var offline=false
        var expireNext=false
        var refreshes=0
        val writes=mutableListOf<String>()
        override suspend fun token(form:Map<String,String>):JSONObject {
            if(form["grant_type"]=="refresh_token") refreshes++ else who=form.getValue("username")
            return JSONObject().put("access_token","token").put("refresh_token","refresh").put("expires_in",900)
        }
        override suspend fun request(path:String,params:List<Pair<String,String>>,token:String?,body:JSONObject?):JSONObject {
            if(offline) throw IOException("offline")
            if(expireNext){expireNext=false;throw RemoteError(401,null)}
            if(body!=null){writes+=who+path+body.toString();return JSONObject()}
            val rows=JSONArray()
            when(path){
                "/user/me"->return JSONObject().put("data",JSONObject().put("id",who).put("attributes",JSONObject().put("username",who)))
                "/manga/status"->return JSONObject().put("statuses",JSONObject().put("book","reading"))
                "/manga/book/status"->return JSONObject().put("status","reading")
                "/manga/book/read"->return JSONObject().put("data",JSONArray().put("a"))
                "/user/list"->rows.put(JSONObject().put("id","list").put("attributes",JSONObject().put("name","Weekend").put("visibility","private"))
                    .put("relationships",JSONArray().put(JSONObject().put("type","manga").put("id","book"))))
                "/user/follows/manga"->rows.put(JSONObject().put("id","book").put("attributes",JSONObject().put("contentRating","safe")
                    .put("title",JSONObject().put("en","Reading fixture"))))
                else->error("Unexpected endpoint "+path)
            }
            return JSONObject().put("data",rows).put("total",rows.length())
        }
    }
}

