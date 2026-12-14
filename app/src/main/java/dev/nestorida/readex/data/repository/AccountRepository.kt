package dev.nestorida.readex.data.repository

import androidx.room.withTransaction
import dev.nestorida.readex.data.local.db.CustomListEntity
import dev.nestorida.readex.data.local.db.LibraryDao
import dev.nestorida.readex.data.local.db.LibraryEntryEntity
import dev.nestorida.readex.data.local.db.MangaDao
import dev.nestorida.readex.data.local.db.PendingMutationEntity
import dev.nestorida.readex.data.local.db.ReadMarkerEntity
import dev.nestorida.readex.data.local.db.ReadexDatabase
import dev.nestorida.readex.data.local.security.SessionStore
import dev.nestorida.readex.data.local.security.StoredOAuthSession
import dev.nestorida.readex.data.local.security.VaultReadResult
import dev.nestorida.readex.data.remote.MangaDexGateway
import dev.nestorida.readex.data.remote.OAuthErrorMapper
import dev.nestorida.readex.data.remote.OAuthTokenException
import dev.nestorida.readex.data.remote.RemoteApiException
import dev.nestorida.readex.data.remote.SessionExpiredException
import dev.nestorida.readex.domain.model.ContentRating
import dev.nestorida.readex.domain.model.CustomList
import dev.nestorida.readex.domain.model.LibraryEntryView
import dev.nestorida.readex.domain.model.LibrarySnapshot
import dev.nestorida.readex.domain.model.Manga
import dev.nestorida.readex.domain.model.ReadingStatus
import dev.nestorida.readex.domain.model.UserIdentity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

interface SyncScheduler {
    fun scheduleLibraryFlush()
}

class AccountRepository(
    private val vault: SessionStore,
    private val db: ReadexDatabase,
    private val gateway: MangaDexGateway,
    private val syncScheduler: SyncScheduler = object : SyncScheduler {
        override fun scheduleLibraryFlush() = Unit
    },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) {
    private val libraryDao: LibraryDao = db.libraryDao()
    private val mangaDao: MangaDao = db.mangaDao()
    private val lock = Mutex()

    private var currentSession: StoredOAuthSession? = null
    private var initialized = false

    private val _identity = MutableStateFlow<UserIdentity?>(null)
    val identity: StateFlow<UserIdentity?> = _identity.asStateFlow()

    private val _sessionWarning = MutableStateFlow<String?>(null)
    val sessionWarning: StateFlow<String?> = _sessionWarning.asStateFlow()

    private fun publish(session: StoredOAuthSession?) {
        currentSession = session
        _identity.value = session?.let { UserIdentity(id = it.ownerId, username = it.username) }
    }

    suspend fun initialize() = withContext(Dispatchers.IO) {
        lock.withLock {
            if (initialized) return@withLock
            when (val result = vault.read()) {
                VaultReadResult.Empty -> publish(null)
                is VaultReadResult.Loaded -> publish(result.session)
                is VaultReadResult.Corrupted -> {
                    publish(null)
                    _sessionWarning.value = result.reason
                }
            }
            initialized = true
        }
    }

    fun dismissSessionWarning() {
        _sessionWarning.value = null
    }

    suspend fun login(
        clientId: String,
        clientSecret: String,
        username: String,
        password: String,
        totp: String = "",
    ): UserIdentity = withContext(Dispatchers.IO) {
        lock.withLock {
            val form = buildMap {
                put("grant_type", "password")
                put("client_id", clientId)
                put("client_secret", clientSecret)
                put("username", username)
                put("password", password)
                // Keycloak's direct-grant OTP parameter is `otp` (`totp` is only a legacy fallback).
                if (totp.isNotBlank()) put("otp", totp)
            }
            val token = try {
                gateway.requestToken(form)
            } catch (e: OAuthTokenException) {
                throw e
            } catch (e: IOException) {
                throw friendlyNetworkError(e)
            } catch (e: SerializationException) {
                throw IOException("MangaDex sent an unexpected sign-in response. Try again later.")
            }
            val me = try {
                gateway.getMe(token.accessToken)
            } catch (e: RemoteApiException) {
                throw OAuthErrorMapper.mapProfileFetchFailure(e)
            } catch (e: IOException) {
                throw friendlyNetworkError(e)
            } catch (e: SerializationException) {
                throw IOException("MangaDex sent an unexpected profile response. Try again later.")
            }
            val session = StoredOAuthSession(
                ownerId = me.id,
                username = me.attributes.username.ifBlank { username },
                clientId = clientId,
                clientSecret = clientSecret,
                accessToken = token.accessToken,
                refreshToken = token.refreshToken.orEmpty(),
                expiresAtMillis = nowMillis() + token.expiresIn * 1000L,
            )
            try {
                vault.save(session)
            } catch (e: Exception) {
                throw IOException("Signed in, but the session couldn't be stored securely on this device.")
            }
            publish(session)
            _sessionWarning.value = null
            initialized = true
            UserIdentity(session.ownerId, session.username)
        }
    }

    suspend fun logout() = withContext(Dispatchers.IO) {
        lock.withLock {
            vault.clear()
            publish(null)
            initialized = true
        }
    }

    fun observeLibrary(ownerId: String?): Flow<LibrarySnapshot> {
        if (ownerId.isNullOrBlank()) {
            return flowOf(LibrarySnapshot(emptyList(), emptyList(), emptyMap(), 0))
        }
        return combine(
            libraryDao.observeEntries(ownerId),
            libraryDao.observeCustomLists(ownerId),
            mangaDao.observeAll(),
            libraryDao.observePendingCount(ownerId),
        ) { entries, lists, mangaEntities, pendingCount ->
            val mangaMap = mangaEntities
                .map { it.toDomain() }
                .filter { ContentRating.isPermitted(it.contentRating.apiValue) }
                .associateBy { it.id }

            val entryViews = entries.mapNotNull { entry ->
                val manga = mangaMap[entry.mangaId] ?: return@mapNotNull null
                LibraryEntryView(
                    manga = manga,
                    status = ReadingStatus.fromApi(entry.readingStatus),
                    isFollowed = entry.isFollowed,
                )
            }.sortedBy { it.manga.title.lowercase() }

            val customLists = lists.map { entity ->
                CustomList(
                    id = entity.listId,
                    name = entity.name,
                    visibility = entity.visibility,
                    mangaIds = entity.memberIdsJoined
                        .split(",")
                        .filter { it.isNotBlank() && it in mangaMap },
                )
            }

            LibrarySnapshot(
                entries = entryViews,
                customLists = customLists,
                mangaById = mangaMap,
                pendingMutationsCount = pendingCount,
            )
        }
    }

    fun observeReadingStatus(ownerId: String?, mangaId: String): Flow<ReadingStatus?> {
        if (ownerId.isNullOrBlank()) return flowOf(null)
        return libraryDao.observeEntry(ownerId, mangaId).map { ReadingStatus.fromApi(it?.readingStatus) }
    }

    fun observeReadMarkers(ownerId: String?, mangaId: String): Flow<Set<String>> {
        if (ownerId.isNullOrBlank()) return flowOf(emptySet())
        return libraryDao.observeReadMarkers(ownerId, mangaId).map { it.toSet() }
    }

    suspend fun syncLibrary(ownerId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            flushLocked(ownerId)
            val statuses = withValidToken(ownerId) { gateway.getAllReadingStatuses(it) }
            val followed = withValidToken(ownerId) { gateway.getFollowedManga(it) }
            val customLists = withValidToken(ownerId) { gateway.getCustomLists(it) }

            val mangaMap = LinkedHashMap<String, Manga>()
            followed.forEach { mangaMap[it.id] = it }

            val allReferencedIds = LinkedHashSet<String>().apply {
                addAll(statuses.keys)
                followed.forEach { add(it.id) }
                customLists.forEach { addAll(it.mangaIds) }
            }
            val missingIds = allReferencedIds.filterNot { it in mangaMap }
            if (missingIds.isNotEmpty()) {
                val hydrated = gateway.getMangaByIds(missingIds, ContentRating.defaultEnabled)
                hydrated.forEach { mangaMap[it.id] = it }
            }

            val followedIds = followed.map { it.id }.toSet()
            val now = nowMillis()
            val libraryRows = allReferencedIds
                .filter { it in mangaMap }
                .map { id ->
                    LibraryEntryEntity(
                        ownerId = ownerId,
                        mangaId = id,
                        readingStatus = statuses[id],
                        isFollowed = id in followedIds,
                        updatedAt = now,
                    )
                }

            val listRows = customLists.map { list ->
                CustomListEntity(
                    ownerId = ownerId,
                    listId = list.id,
                    name = list.name,
                    visibility = list.visibility,
                    memberIdsJoined = list.mangaIds.joinToString(","),
                    updatedAt = now,
                )
            }

            db.withTransaction {
                if (mangaMap.isNotEmpty()) {
                    mangaDao.upsertAll(mangaMap.values.map { it.toEntity(now) })
                }
                libraryDao.clearEntries(ownerId)
                libraryDao.upsertEntries(libraryRows)
                libraryDao.clearCustomLists(ownerId)
                libraryDao.upsertCustomLists(listRows)
            }
        }
    }

    suspend fun refreshMangaState(ownerId: String, mangaId: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val remoteReadIds = withValidToken(ownerId) { gateway.getReadMarkers(it, mangaId) }.toMutableSet()
            val pending = libraryDao.getPendingMutations(ownerId)

            pending.filter { it.mutationType == TYPE_READ && it.mangaId == mangaId }.forEach { mutation ->
                val chId = mutation.chapterId ?: return@forEach
                if (mutation.payload == "1") remoteReadIds.add(chId) else remoteReadIds.remove(chId)
            }

            val hasPendingStatus = pending.any { it.mutationType == TYPE_STATUS && it.mangaId == mangaId }
            val remoteStatus = if (!hasPendingStatus) {
                withValidToken(ownerId) { gateway.getSingleReadingStatus(it, mangaId) }
            } else {
                null
            }

            db.withTransaction {
                libraryDao.clearReadMarkersForManga(ownerId, mangaId)
                if (remoteReadIds.isNotEmpty()) {
                    libraryDao.upsertReadMarkers(
                        remoteReadIds.map { ReadMarkerEntity(ownerId = ownerId, mangaId = mangaId, chapterId = it) },
                    )
                }
                if (!hasPendingStatus) {
                    val existing = libraryDao.getEntry(ownerId, mangaId)
                    if (remoteStatus != null || existing != null) {
                        libraryDao.upsertEntry(
                            LibraryEntryEntity(
                                ownerId = ownerId,
                                mangaId = mangaId,
                                readingStatus = remoteStatus,
                                isFollowed = existing?.isFollowed ?: false,
                                updatedAt = nowMillis(),
                            ),
                        )
                    }
                }
            }
        }
    }

    suspend fun setReadingStatus(ownerId: String, manga: Manga, status: ReadingStatus?) = withContext(Dispatchers.IO) {
        lock.withLock {
            check(currentSession?.ownerId == ownerId) { "Account mismatch for status update." }
            val now = nowMillis()
            db.withTransaction {
                mangaDao.upsert(manga.toEntity(now))
                val existing = libraryDao.getEntry(ownerId, manga.id)
                libraryDao.upsertEntry(
                    LibraryEntryEntity(
                        ownerId = ownerId,
                        mangaId = manga.id,
                        readingStatus = status?.apiValue,
                        isFollowed = existing?.isFollowed ?: false,
                        updatedAt = now,
                    ),
                )
                libraryDao.upsertMutation(
                    PendingMutationEntity(
                        ownerId = ownerId,
                        dedupeKey = "status:${manga.id}",
                        mutationType = TYPE_STATUS,
                        mangaId = manga.id,
                        chapterId = null,
                        payload = status?.apiValue.orEmpty(),
                        createdAt = now,
                    ),
                )
            }
        }
        tryFlushOrSchedule(ownerId)
    }

    suspend fun setChapterRead(ownerId: String, mangaId: String, chapterId: String, read: Boolean) =
        withContext(Dispatchers.IO) {
            lock.withLock {
                check(currentSession?.ownerId == ownerId) { "Account mismatch for read marker update." }
                val now = nowMillis()
                db.withTransaction {
                    if (read) {
                        libraryDao.upsertReadMarkers(listOf(ReadMarkerEntity(ownerId, mangaId, chapterId)))
                    } else {
                        libraryDao.deleteReadMarker(ownerId, mangaId, chapterId)
                    }
                    libraryDao.upsertMutation(
                        PendingMutationEntity(
                            ownerId = ownerId,
                            dedupeKey = "read:$mangaId:$chapterId",
                            mutationType = TYPE_READ,
                            mangaId = mangaId,
                            chapterId = chapterId,
                            payload = if (read) "1" else "0",
                            createdAt = now,
                        ),
                    )
                }
            }
            tryFlushOrSchedule(ownerId)
        }

    suspend fun flushPending(ownerId: String): Int = withContext(Dispatchers.IO) {
        lock.withLock { flushLocked(ownerId) }
    }

    private suspend fun tryFlushOrSchedule(ownerId: String) {
        try {
            flushPending(ownerId)
        } catch (_: IOException) {
            syncScheduler.scheduleLibraryFlush()
        }
    }

    private suspend fun flushLocked(ownerId: String): Int {
        val pending = libraryDao.getPendingMutations(ownerId)
        if (pending.isEmpty()) return 0
        var flushed = 0
        for (mutation in pending) {
            try {
                when (mutation.mutationType) {
                    TYPE_STATUS -> {
                        val statusOrNull = mutation.payload.ifBlank { null }
                        withValidToken(ownerId) { token ->
                            gateway.updateReadingStatus(token, mutation.mangaId, statusOrNull)
                        }
                    }
                    TYPE_READ -> {
                        val chapterId = mutation.chapterId ?: continue
                        val read = mutation.payload == "1"
                        withValidToken(ownerId) { token ->
                            gateway.updateReadMarker(token, mutation.mangaId, chapterId, read)
                        }
                    }
                }
            } catch (e: RemoteApiException) {
                // A mutation MangaDex will never accept (deleted title, bad payload) must not block the queue forever.
                if (e.statusCode !in PERMANENT_MUTATION_FAILURES) throw e
            }
            libraryDao.acknowledgeMutation(ownerId, mutation.dedupeKey, mutation.payload)
            flushed++
        }
        return flushed
    }

    private suspend fun <T> withValidToken(ownerId: String, block: suspend (String) -> T): T {
        val session = currentSession?.takeIf { it.ownerId == ownerId }
            ?: throw IOException("Connect this MangaDex account to sync.")

        val active = if (nowMillis() + REFRESH_SKEW_MILLIS >= session.expiresAtMillis) {
            refreshSessionLocked(session)
        } else {
            session
        }

        return try {
            block(active.accessToken)
        } catch (e: RemoteApiException) {
            if (e.statusCode != 401) throw e
            val refreshed = refreshSessionLocked(active)
            block(refreshed.accessToken)
        }
    }

    private suspend fun refreshSessionLocked(session: StoredOAuthSession): StoredOAuthSession {
        if (session.refreshToken.isBlank()) expireSessionLocked()
        val reply = try {
            gateway.requestToken(
                mapOf(
                    "grant_type" to "refresh_token",
                    "client_id" to session.clientId,
                    "client_secret" to session.clientSecret,
                    "refresh_token" to session.refreshToken,
                ),
            )
        } catch (e: OAuthTokenException) {
            if (e.isSessionDead) expireSessionLocked() else throw e
        }
        val updated = session.copy(
            accessToken = reply.accessToken,
            refreshToken = reply.refreshToken?.takeIf { it.isNotBlank() } ?: session.refreshToken,
            expiresAtMillis = nowMillis() + reply.expiresIn * 1000L,
        )
        vault.save(updated)
        publish(updated)
        return updated
    }

    /**
     * Drops a session that can no longer be refreshed. Pending mutations stay in Room scoped to the
     * owner ID, so they flush again only if the same account reconnects.
     */
    private fun expireSessionLocked(): Nothing {
        vault.clear()
        publish(null)
        val message = "Your MangaDex session expired. Reconnect your account to keep syncing."
        _sessionWarning.value = message
        throw SessionExpiredException(message)
    }

    private fun friendlyNetworkError(e: IOException): IOException = when (e) {
        is UnknownHostException, is ConnectException ->
            IOException("Couldn't reach MangaDex. Check your internet connection and try again.")
        is SocketTimeoutException ->
            IOException("MangaDex took too long to respond. Try again.")
        is SSLException ->
            IOException("Secure connection to MangaDex failed. Check the device date/time and network.")
        else ->
            IOException("Network error while contacting MangaDex. Try again.")
    }

    companion object {
        private const val REFRESH_SKEW_MILLIS = 20_000L
        private const val TYPE_STATUS = "STATUS"
        private const val TYPE_READ = "READ_MARKER"
        private val PERMANENT_MUTATION_FAILURES = setOf(400, 403, 404, 410)
    }
}
