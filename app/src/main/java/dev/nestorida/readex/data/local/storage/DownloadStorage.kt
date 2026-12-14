package dev.nestorida.readex.data.local.storage

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile
import dev.nestorida.readex.domain.rules.CbzLocation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.UUID

sealed interface FolderAccessState {
    data object NotConfigured : FolderAccessState
    data class PermissionLost(val displayPath: String) : FolderAccessState
    data class Ready(val displayPath: String) : FolderAccessState
}

data class PublishedCbz(
    val documentUri: String,
    val relativePath: String,
    val sizeBytes: Long,
)

interface DownloadStorage {
    fun stagingDirFor(chapterId: String): File
    fun deleteStaging(chapterId: String)
    fun deleteReaderCache(chapterId: String) = Unit
    fun cleanupOrphanStaging(activeChapterIds: Set<String>)
    fun checkFolderAccess(treeUriString: String): FolderAccessState
    suspend fun publishCbz(treeUriString: String, location: CbzLocation, localCbzFile: File): PublishedCbz
    suspend fun exists(documentUri: String): Boolean
    suspend fun openInputStream(documentUri: String): InputStream?
    suspend fun deleteDocument(documentUri: String): Boolean
    fun formatFolderDisplayName(treeUriString: String): String
}

class SafDownloadStorage(context: Context) : DownloadStorage {
    private val appContext = context.applicationContext
    private val stagingRoot = File(appContext.cacheDir, "download_staging").apply { mkdirs() }
    private val readerCacheRoot = File(appContext.cacheDir, "cbz_reader")

    override fun stagingDirFor(chapterId: String): File {
        val safeId = chapterId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        return File(stagingRoot, safeId).apply { mkdirs() }
    }

    override fun deleteStaging(chapterId: String) {
        val safeId = chapterId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        runCatching { File(stagingRoot, safeId).deleteRecursively() }
    }

    override fun deleteReaderCache(chapterId: String) {
        val safeId = chapterId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
        runCatching { File(readerCacheRoot, safeId).deleteRecursively() }
    }

    override fun cleanupOrphanStaging(activeChapterIds: Set<String>) {
        val allowed = activeChapterIds.map { it.replace(Regex("[^a-zA-Z0-9_-]"), "_") }.toSet()
        stagingRoot.listFiles()?.forEach { entry ->
            if (entry.name !in allowed) {
                runCatching { entry.deleteRecursively() }
            }
        }
    }

    override fun checkFolderAccess(treeUriString: String): FolderAccessState {
        if (treeUriString.isBlank()) return FolderAccessState.NotConfigured
        val display = formatFolderDisplayName(treeUriString)
        val uri = runCatching { Uri.parse(treeUriString) }.getOrNull()
            ?: return FolderAccessState.PermissionLost(display)

        val hasGrant = appContext.contentResolver.persistedUriPermissions.any { perm ->
            perm.uri == uri && perm.isReadPermission && perm.isWritePermission
        }
        if (!hasGrant) return FolderAccessState.PermissionLost(display)

        val root = DocumentFile.fromTreeUri(appContext, uri)
        if (root == null || !root.exists() || !root.isDirectory || !root.canWrite()) {
            return FolderAccessState.PermissionLost(display)
        }
        return FolderAccessState.Ready(display)
    }

    override suspend fun publishCbz(
        treeUriString: String,
        location: CbzLocation,
        localCbzFile: File,
    ): PublishedCbz = withContext(Dispatchers.IO) {
        if (!localCbzFile.isFile || localCbzFile.length() <= 0L) {
            throw IOException("Local CBZ archive is missing before publish.")
        }
        if (treeUriString.isBlank()) {
            throw FolderAccessException("Choose a download folder first.")
        }
        val treeUri = Uri.parse(treeUriString)
        val root = DocumentFile.fromTreeUri(appContext, treeUri)
        if (root == null || !root.exists() || !root.isDirectory || !root.canWrite()) {
            throw FolderAccessException("Download folder access was lost. Choose your folder again.")
        }

        val readexDir = findOrCreateDirectory(root, location.rootDir)
        val mangaDir = findOrCreateDirectory(readexDir, location.mangaDir)

        // Clean any stale leftover file with the exact target name before replacing.
        mangaDir.findFile(location.fileName)?.let { existing ->
            runCatching { existing.delete() }
        }

        // Use generic octet-stream for temp doc so providers do not auto-append `.cbz` to `.tmp-xxxx`.
        val tempName = ".${location.fileName}.tmp-${UUID.randomUUID().toString().take(8)}"
        val tempDoc = mangaDir.createFile("application/octet-stream", tempName)
            ?: throw IOException("Could not create file inside download folder.")

        var written = 0L
        try {
            val out = appContext.contentResolver.openOutputStream(tempDoc.uri, "w")
                ?: throw IOException("Could not open output stream for download folder.")
            out.use { output ->
                FileInputStream(localCbzFile).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        coroutineContext.ensureActive()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                    }
                }
                output.flush()
            }

            if (written != localCbzFile.length()) {
                throw IOException("Incomplete write to download folder ($written / ${localCbzFile.length()} bytes).")
            }

            coroutineContext.ensureActive()
            // Atomically rename temp document to final .cbz name.
            val finalUri = renameSafDocument(tempDoc.uri, location.fileName)
                ?: fallbackCopyToFinal(mangaDir, location.fileName, tempDoc)

            val verifiedLength = DocumentFile.fromSingleUri(appContext, finalUri)?.length() ?: written
            if (verifiedLength <= 0L) {
                runCatching { DocumentsContract.deleteDocument(appContext.contentResolver, finalUri) }
                throw IOException("Published CBZ file could not be verified in the chosen folder.")
            }

            PublishedCbz(
                documentUri = finalUri.toString(),
                relativePath = location.relativePath,
                sizeBytes = written,
            )
        } catch (e: CancellationException) {
            runCatching { tempDoc.delete() }
            throw e
        } catch (e: Exception) {
            runCatching { tempDoc.delete() }
            throw if (e is IOException) e else IOException("Failed to publish CBZ to folder.", e)
        }
    }

    override suspend fun exists(documentUri: String): Boolean = withContext(Dispatchers.IO) {
        if (documentUri.isBlank()) return@withContext false
        runCatching {
            val uri = Uri.parse(documentUri)
            val doc = DocumentFile.fromSingleUri(appContext, uri)
            doc != null && doc.exists() && doc.length() > 0L
        }.getOrDefault(false)
    }

    override suspend fun openInputStream(documentUri: String): InputStream? = withContext(Dispatchers.IO) {
        if (documentUri.isBlank()) return@withContext null
        runCatching {
            appContext.contentResolver.openInputStream(Uri.parse(documentUri))
        }.getOrNull()
    }

    override suspend fun deleteDocument(documentUri: String): Boolean = withContext(Dispatchers.IO) {
        if (documentUri.isBlank()) return@withContext false
        runCatching {
            val uri = Uri.parse(documentUri)
            val doc = DocumentFile.fromSingleUri(appContext, uri)
            if (doc == null || !doc.exists()) true else doc.delete()
        }.getOrDefault(false)
    }

    override fun formatFolderDisplayName(treeUriString: String): String =
        formatSafUriForDisplay(treeUriString)

    private fun findOrCreateDirectory(parent: DocumentFile, name: String): DocumentFile {
        parent.findFile(name)?.takeIf { it.isDirectory }?.let { return it }
        return parent.createDirectory(name)
            ?: throw IOException("Could not create folder '$name' in download directory.")
    }

    private fun renameSafDocument(tempUri: Uri, targetFileName: String): Uri? {
        return runCatching {
            DocumentsContract.renameDocument(appContext.contentResolver, tempUri, targetFileName)
        }.getOrNull()
    }

    private fun fallbackCopyToFinal(
        mangaDir: DocumentFile,
        targetFileName: String,
        tempDoc: DocumentFile,
    ): Uri {
        val finalDoc = mangaDir.createFile(MIME_CBZ, targetFileName)
            ?: throw IOException("Could not create final CBZ file '$targetFileName'.")
        try {
            val input = appContext.contentResolver.openInputStream(tempDoc.uri)
                ?: throw IOException("Could not read staged SAF file.")
            val output = appContext.contentResolver.openOutputStream(finalDoc.uri, "w")
                ?: throw IOException("Could not write final CBZ file.")
            input.use { ins -> output.use { outs -> ins.copyTo(outs) } }
            runCatching { tempDoc.delete() }
            return finalDoc.uri
        } catch (e: Exception) {
            runCatching { finalDoc.delete() }
            throw e
        }
    }

    companion object {
        private const val MIME_CBZ = "application/vnd.comicbook+zip"

        fun formatSafUriForDisplay(treeUriString: String): String {
            if (treeUriString.isBlank()) return "No download folder chosen yet"
            val decoded = runCatching { URLDecoder.decode(treeUriString, "UTF-8") }.getOrDefault(treeUriString)
            val afterTree = decoded.substringAfter("/tree/", missingDelimiterValue = decoded)
            val cleaned = when {
                afterTree.startsWith("primary:", ignoreCase = true) ->
                    afterTree.removePrefix("primary:").ifBlank { "Internal storage" }
                afterTree.contains(':') -> {
                    val vol = afterTree.substringBefore(':')
                    val path = afterTree.substringAfter(':')
                    if (path.isBlank()) vol else "$vol/$path"
                }
                else -> afterTree
            }
            return cleaned.trimStart('/')
        }
    }
}

class FolderAccessException(message: String) : IOException(message)
