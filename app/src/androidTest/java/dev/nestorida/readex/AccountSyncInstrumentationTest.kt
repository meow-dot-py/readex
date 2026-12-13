package dev.nestorida.readex

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.nestorida.readex.data.local.db.ReadexDatabase
import dev.nestorida.readex.data.local.security.KeystoreSessionVault
import dev.nestorida.readex.data.local.security.VaultReadResult
import dev.nestorida.readex.data.remote.MangaDexGateway
import dev.nestorida.readex.data.remote.RemoteApiException
import dev.nestorida.readex.data.remote.TokenResponse
import dev.nestorida.readex.data.remote.UserAttributesDto
import dev.nestorida.readex.data.remote.UserDataDto
import dev.nestorida.readex.data.repository.AccountRepository
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.CustomList
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class AccountSyncInstrumentationTest {

    @Test
    fun keystoreEncryptionOfflineQueueAndAccountIsolationWork() = runBlocking {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(ctx, ReadexDatabase::class.java).build()
        val vault = KeystoreSessionVault(ctx, prefsName = "readex_test_vault", keyAlias = "dev.nestorida.readex.test.v1")
        val fake = FakeGateway()
        val repo = AccountRepository(vault = vault, db = db, gateway = fake)

        try {
            repo.login("client-1", "super-secret-xyz", "alice", "my-raw-password", "")
            val rawPrefs = ctx.getSharedPreferences("readex_test_vault", 0).all.toString()
            assertFalse(rawPrefs.contains("super-secret-xyz"))
            assertFalse(rawPrefs.contains("my-raw-password"))

            val loaded = vault.read() as VaultReadResult.Loaded
            assertEquals("alice", loaded.session.ownerId)

            repo.syncLibrary("alice")
            val snap = repo.observeLibrary("alice").first()
            assertEquals(1, snap.entries.size)
            assertEquals(ReadingStatus.READING, snap.entries.single().status)
            assertEquals("Weekend", snap.customLists.single().name)

            repo.refreshMangaState("alice", "book-1")
            assertTrue("ch-a" in repo.observeReadMarkers("alice", "book-1").first())

            // Queue offline changes for alice
            fake.offline = true
            val manga = snap.entries.single().manga
            repo.setReadingStatus("alice", manga, ReadingStatus.COMPLETED)
            repo.setChapterRead("alice", "book-1", "ch-a", read = false)
            assertEquals(2, repo.observeLibrary("alice").first().pendingMutationsCount)
            assertTrue(repo.observeReadMarkers("alice", "book-1").first().isEmpty())

            // Switch to bob: alice's pending changes must never replay under bob
            repo.logout()
            fake.offline = false
            repo.login("client-1", "super-secret-xyz", "bob", "temp", "")
            assertEquals(0, repo.flushPending("bob"))
            assertTrue(fake.writes.isEmpty())

            // Switch back to alice with expired token: refresh once and replay both mutations
            repo.logout()
            repo.login("client-1", "super-secret-xyz", "alice", "temp", "")
            fake.expireNext = true
            assertEquals(2, repo.flushPending("alice"))
            assertEquals(1, fake.refreshes)
            assertEquals(2, fake.writes.size)
            assertEquals(0, repo.observeLibrary("alice").first().pendingMutationsCount)
        } finally {
            vault.clear()
            db.close()
        }
    }

    private class FakeGateway : MangaDexGateway {
        var who = "alice"
        var offline = false
        var expireNext = false
        var refreshes = 0
        val writes = mutableListOf<String>()

        private fun checkOnline() {
            if (offline) throw IOException("offline")
            if (expireNext) {
                expireNext = false
                throw RemoteApiException(401)
            }
        }

        override suspend fun requestToken(form: Map<String, String>): TokenResponse {
            if (form["grant_type"] == "refresh_token") refreshes++ else who = form.getValue("username")
            return TokenResponse(accessToken = "tok-$who", refreshToken = "ref-$who", expiresIn = 900)
        }

        override suspend fun getMe(accessToken: String): UserDataDto {
            checkOnline()
            return UserDataDto(id = who, attributes = UserAttributesDto(username = who))
        }

        override suspend fun getAllReadingStatuses(accessToken: String): Map<String, String> {
            checkOnline()
            return mapOf("book-1" to "reading")
        }

        override suspend fun getSingleReadingStatus(accessToken: String, mangaId: String): String? {
            checkOnline()
            return "reading"
        }

        override suspend fun getFollowedManga(accessToken: String): List<Manga> {
            checkOnline()
            return listOf(Manga(id = "book-1", title = "Witch Hat Atelier", coverUrl = ""))
        }

        override suspend fun getCustomLists(accessToken: String): List<CustomList> {
            checkOnline()
            return listOf(CustomList(id = "list-1", name = "Weekend", visibility = "Private", mangaIds = listOf("book-1")))
        }

        override suspend fun getMangaByIds(ids: List<String>, ratings: Set<ContentRating>): List<Manga> {
            checkOnline()
            return ids.map { Manga(id = it, title = "Title $it", coverUrl = "") }
        }

        override suspend fun getReadMarkers(accessToken: String, mangaId: String): List<String> {
            checkOnline()
            return listOf("ch-a")
        }

        override suspend fun updateReadingStatus(accessToken: String, mangaId: String, status: String?) {
            checkOnline()
            writes += "$who:status:$mangaId:$status"
        }

        override suspend fun updateReadMarker(accessToken: String, mangaId: String, chapterId: String, read: Boolean) {
            checkOnline()
            writes += "$who:read:$mangaId:$chapterId:$read"
        }
    }
}
