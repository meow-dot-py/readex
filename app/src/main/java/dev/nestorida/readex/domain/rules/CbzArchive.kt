package dev.nestorida.readex.domain.rules

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class CbzPageInput(
    val index: Int,
    val file: File,
    val sourceHint: String = "",
)

data class CbzBuildResult(
    val archiveFile: File,
    val pageCount: Int,
    val sizeBytes: Long,
)

/**
 * Pure JVM CBZ (ZIP-stored image archive) builder, validator, and image-header checker.
 * Uses `ZipEntry.STORED` with precomputed CRC-32 so already-compressed manga images
 * pack rapidly without burning CPU/battery and verify cleanly.
 */
object CbzArchive {
    private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "avif")

    /**
     * Infers the real image extension from file magic bytes, returning `null` if the bytes
     * do not match a recognized image format (e.g. HTML error page or truncated zero-byte file).
     */
    fun detectImageExtension(header: ByteArray, length: Int = header.size): String? {
        if (length < 4) return null
        // JPEG: FF D8 FF
        if (header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
            return "jpg"
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if (length >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return "png"
        }
        // WebP: RIFF....WEBP
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "webp"
        }
        // GIF87a / GIF89a
        if (length >= 6 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte() &&
            (header[4] == '7'.code.toByte() || header[4] == '9'.code.toByte()) &&
            header[5] == 'a'.code.toByte()
        ) {
            return "gif"
        }
        // BMP: BM
        if (header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) {
            return "bmp"
        }
        // AVIF / HEIF ISO BMFF: ....ftyp(avif|avis)
        if (length >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            val brand = String(header, 8, 4, Charsets.US_ASCII)
            if (brand.startsWith("avi", ignoreCase = true)) return "avif"
        }
        return null
    }

    fun detectImageExtension(file: File): String? {
        if (!file.isFile || file.length() < 12L) return null
        val header = ByteArray(16)
        val read = runCatching {
            FileInputStream(file).use { it.read(header) }
        }.getOrDefault(-1)
        if (read < 4) return null
        return detectImageExtension(header, read)
    }

    fun isValidImageBytes(bytes: ByteArray): Boolean =
        bytes.size >= 12 && detectImageExtension(bytes, minOf(bytes.size, 16)) != null

    fun isValidImageFile(file: File): Boolean = detectImageExtension(file) != null

    fun pageEntryName(pageIndexZeroBased: Int, totalPages: Int, extension: String): String {
        val width = maxOf(3, totalPages.toString().length)
        val num = (pageIndexZeroBased + 1).toString().padStart(width, '0')
        val cleanExt = extension.lowercase(Locale.ROOT).takeIf { it in IMAGE_EXTENSIONS } ?: "jpg"
        return "$num.$cleanExt"
    }

    /**
     * Packs ordered page files into [targetFile] (via an adjacent temp file + atomic rename)
     * and verifies the resulting archive before returning.
     */
    fun buildAndVerify(
        pages: List<CbzPageInput>,
        targetFile: File,
    ): CbzBuildResult {
        if (pages.isEmpty()) {
            throw IOException("Cannot create CBZ archive with zero pages.")
        }
        val ordered = pages.sortedBy { it.index }
        ordered.forEachIndexed { pos, item ->
            if (item.index != pos) {
                throw IOException("Missing page ${pos + 1} while assembling CBZ archive.")
            }
            if (!item.file.isFile || item.file.length() < 12L) {
                throw IOException("Page ${pos + 1} is missing or empty.")
            }
        }

        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.building")
        if (tempFile.exists()) tempFile.delete()

        val expectedNames = ArrayList<String>(ordered.size)
        try {
            ZipOutputStream(FileOutputStream(tempFile)).use { zos ->
                ordered.forEachIndexed { pos, item ->
                    val bytes = item.file.readBytes()
                    val ext = detectImageExtension(bytes, minOf(bytes.size, 16))
                        ?: throw IOException("Page ${pos + 1} is not a valid image file.")
                    val entryName = pageEntryName(pos, ordered.size, ext)
                    expectedNames += entryName

                    val crc = CRC32().apply { update(bytes) }.value
                    val entry = ZipEntry(entryName).apply {
                        method = ZipEntry.STORED
                        size = bytes.size.toLong()
                        compressedSize = bytes.size.toLong()
                        this.crc = crc
                    }
                    zos.putNextEntry(entry)
                    zos.write(bytes)
                    zos.closeEntry()
                }
            }

            verifyArchive(tempFile, expectedPageCount = ordered.size, expectedNames = expectedNames)

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return CbzBuildResult(
                archiveFile = targetFile,
                pageCount = ordered.size,
                sizeBytes = targetFile.length(),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            tempFile.delete()
            throw e
        } catch (e: Exception) {
            tempFile.delete()
            throw if (e is IOException) e else IOException("Failed to package CBZ archive.", e)
        }
    }

    /**
     * Verifies a CBZ archive on disk: opens cleanly, has the expected entry count, exact ordering,
     * and non-empty image entries matching valid image headers.
     */
    fun verifyArchive(
        archiveFile: File,
        expectedPageCount: Int,
        expectedNames: List<String>? = null,
    ) {
        if (!archiveFile.isFile || archiveFile.length() == 0L) {
            throw IOException("CBZ archive is missing or empty.")
        }
        ZipFile(archiveFile).use { zip ->
            val imageEntries = zip.entries().asSequence()
                .filter { !it.isDirectory && isImageEntryName(it.name) }
                .toList()

            if (imageEntries.size != expectedPageCount) {
                throw IOException(
                    "CBZ verification failed: expected $expectedPageCount pages, found ${imageEntries.size}.",
                )
            }
            if (expectedNames != null && imageEntries.map { it.name } != expectedNames) {
                throw IOException("CBZ verification failed: page order mismatch.")
            }
            for (entry in imageEntries) {
                if (entry.size < 12L) {
                    throw IOException("CBZ verification failed: entry ${entry.name} is empty.")
                }
                val header = ByteArray(16)
                val read = zip.getInputStream(entry).use { it.read(header) }
                if (read < 4 || detectImageExtension(header, read) == null) {
                    throw IOException("CBZ verification failed: entry ${entry.name} has an invalid image header.")
                }
            }
        }
    }

    /**
     * Extracts sorted image entries from any CBZ [InputStream] (including SAF content streams)
     * into [targetDir] atomically, returning the sorted extracted page files.
     */
    fun extractImagesFromStream(input: InputStream, targetDir: File): List<File> {
        val tempDir = File(targetDir.parentFile, "${targetDir.name}.extracting")
        if (tempDir.exists()) tempDir.deleteRecursively()
        tempDir.mkdirs()

        val extracted = mutableListOf<Pair<String, File>>()
        try {
            ZipInputStream(input).use { zis ->
                var index = 0
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (!entry.isDirectory && isImageEntryName(entry.name)) {
                        val safeName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                        val outFile = File(tempDir, "${index.toString().padStart(4, '0')}_${CbzNaming.sanitizeSegment(safeName, "page.jpg", 64)}")
                        FileOutputStream(outFile).use { out ->
                            zis.copyTo(out)
                        }
                        if (isValidImageFile(outFile)) {
                            extracted += entry.name to outFile
                            index++
                        } else {
                            outFile.delete()
                        }
                    }
                    zis.closeEntry()
                }
            }
            if (extracted.isEmpty()) {
                throw IOException("CBZ file contains no readable manga pages.")
            }
            val orderedNames = extracted.sortedWith(compareBy { naturalSortKey(it.first) })
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            val finalFiles = orderedNames.mapIndexed { idx, (_, tmpFile) ->
                val ext = detectImageExtension(tmpFile) ?: "jpg"
                val dest = File(targetDir, pageEntryName(idx, orderedNames.size, ext))
                if (!tmpFile.renameTo(dest)) {
                    tmpFile.copyTo(dest, overwrite = true)
                    tmpFile.delete()
                }
                dest
            }
            tempDir.deleteRecursively()
            return finalFiles
        } catch (e: kotlinx.coroutines.CancellationException) {
            tempDir.deleteRecursively()
            throw e
        } catch (e: Exception) {
            tempDir.deleteRecursively()
            throw if (e is IOException) e else IOException("Could not open local CBZ archive.", e)
        }
    }

    fun isImageEntryName(entryName: String): Boolean {
        val base = entryName.substringAfterLast('/').substringAfterLast('\\')
        if (base.isBlank() || base.startsWith(".") || entryName.contains("__MACOSX")) return false
        val ext = base.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return ext in IMAGE_EXTENSIONS
    }

    private fun naturalSortKey(name: String): String =
        name.lowercase(Locale.ROOT).replace(Regex("\\d+")) { it.value.padStart(10, '0') }
}
