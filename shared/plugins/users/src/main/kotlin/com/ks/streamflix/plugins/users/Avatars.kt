package com.ks.streamflix.plugins.users

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.plugin.Core
import com.ks.utility.pictures.PictureReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.awt.Color
import java.awt.Font
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Base64
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeBytes
import kotlin.io.path.writeText

/** Served avatar image bytes and metadata. */
internal data class AvatarImage(val version: String, val contentType: String, val bytes: ByteArray)

/**
 * Profile pictures and built-in color presets, bound to each user's `createdAt` timestamp so a
 * reused SQLite user ID never inherits a deleted profile's picture.
 *
 * Uploaded images are validated (JPEG/PNG/WebP, max 5 MB), rotated upright from EXIF orientation,
 * center-cropped to a 256×256 square, and re-encoded as metadata-free JPEG under `dataDir/avatars/`.
 */
internal class Avatars(
    private val core: Core,
    private val dataDir: Path,
) {
    companion object {
        const val MAX_BYTES = ProfilesApi.AVATAR_MAX_BYTES
        const val SIZE = 256
        private const val INDEX_FILE = "avatars.json"
        private const val AVATARS_DIR = "avatars"
        private val presetIds: Set<String> = ProfilesApi.AVATAR_PRESETS.map { it.first }.toSet()

        /**
         * Exports `avatars.json` with uploaded avatar files embedded as Base64 so `BackupPlugin`
         * (which stores plugin settings as UTF-8 text) preserves both presets and uploaded pictures.
         */
        fun exportForBackup(dir: Path): ByteArray? {
            val index = dir.resolve(INDEX_FILE)
            if (!Files.isRegularFile(index)) return null
            val saved = runCatching { ApiV1.json.decodeFromString<Saved>(index.readText()) }.getOrNull() ?: return null
            if (saved.entries.isEmpty()) return null
            val avatarsDir = dir.resolve(AVATARS_DIR)
            val embedded = saved.entries.mapValues { (_, entry) ->
                val f = entry.file?.let { avatarsDir.resolve(it) }
                val b64 = if (f != null && Files.isRegularFile(f)) Base64.getEncoder().encodeToString(f.readBytes()) else entry.imageBase64
                entry.copy(imageBase64 = b64)
            }
            return ApiV1.json.encodeToString(Saved(embedded)).toByteArray()
        }

        /** Initials shown for a name (1–2 uppercase letters). */
        fun initials(name: String): String {
            val parts = name.trim().split(Regex("""\s+""")).filter { it.isNotEmpty() }
            if (parts.isEmpty()) return "?"
            return if (parts.size == 1) parts[0].take(1).uppercase()
            else (parts.first().take(1) + parts.last().take(1)).uppercase()
        }

        /** Sniffs JPEG, PNG, or WebP magic bytes; returns null for any other format. */
        internal fun sniffFormat(bytes: ByteArray): String? {
            if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) return "jpeg"
            if (bytes.size >= 8 &&
                bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() && bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() &&
                bytes[4] == 0x0D.toByte() && bytes[5] == 0x0A.toByte() && bytes[6] == 0x1A.toByte() && bytes[7] == 0x0A.toByte()
            ) return "png"
            if (bytes.size >= 12 &&
                bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() && bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
                bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() && bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
            ) return "webp"
            return null
        }

        /** Reads EXIF Orientation tag (1..8) from a JPEG byte array, or 1 when absent/unreadable. */
        internal fun jpegExifOrientation(bytes: ByteArray): Int = PictureReader.orientation(bytes)

        /** Applies EXIF orientation (1..8) so the resulting image is upright. */
        internal fun orient(source: BufferedImage, orientation: Int): BufferedImage = PictureReader.upright(source, orientation)

        /** Validates, orients upright, center-crops to square, scales to 256×256, and encodes metadata-free JPEG. */
        internal fun processUpload(raw: ByteArray): ByteArray {
            if (raw.isEmpty()) throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
            if (raw.size > MAX_BYTES) throw DomainException("profiles.error.avatarTooLarge", DomainException.Kind.BAD_REQUEST)
            val format = sniffFormat(raw) ?: throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
            val orientation = if (format == "jpeg") jpegExifOrientation(raw) else 1
            // PictureReader.read subsamples JPEGs down to >= 2×SIZE on both sides (so center-crop stays crisp) and orients upright.
            val upright = decodeImage(raw, format, orientation) ?: throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
            if (upright.width <= 0 || upright.height <= 0) {
                throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
            }
            val side = minOf(upright.width, upright.height)
            val x = (upright.width - side) / 2
            val y = (upright.height - side) / 2
            val cropped = upright.getSubimage(x, y, side, side)
            val out = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB)
            val g = out.createGraphics()
            try {
                g.color = Color(0x18, 0x18, 0x1B)
                g.fillRect(0, 0, SIZE, SIZE)
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.drawImage(cropped, 0, 0, SIZE, SIZE, null)
            } finally {
                g.dispose()
            }
            val baos = ByteArrayOutputStream()
            val writer = ImageIO.getImageWritersByFormatName("jpeg").next()
            try {
                val param = writer.defaultWriteParam.apply {
                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                    compressionQuality = 0.88f
                }
                ImageIO.createImageOutputStream(baos).use { ios ->
                    writer.output = ios
                    writer.write(null, IIOImage(out, null, null), param)
                }
            } finally {
                writer.dispose()
            }
            return baos.toByteArray()
        }

        /** The FFmpeg command that turns a WebP into a JPEG, using only an encoder the bundled FFmpeg has (MJPEG). */
        internal fun webpToJpegCommand(ffmpeg: String, input: String, output: String): List<String> = listOf(
            ffmpeg, "-y", "-v", "error", "-i", input, "-frames:v", "1", "-an", "-sn", "-dn",
            "-vf", "format=yuvj420p", "-c:v", "mjpeg", "-q:v", "2", "-map_metadata", "-1", "-f", "image2", "-update", "1", output,
        )

        private fun decodeImage(raw: ByteArray, format: String, orientation: Int): BufferedImage? {
            runCatching { PictureReader.read(raw, SIZE, SIZE, orientation) }.getOrNull()?.let { return it }
            if (format != "webp") return null
            // JVM ImageIO has no WebP decoder: convert to JPEG via FFmpeg (the desktop apps' bundled build
            // can write only MJPEG, no PNG encoder: SF-093).
            val ff = Ffmpeg.locate().ffmpeg ?: return null
            val inFile = Files.createTempFile("sf-avatar-in-", ".webp")
            val outFile = Files.createTempFile("sf-avatar-out-", ".jpg")
            return try {
                inFile.writeBytes(raw)
                val proc = ProcessBuilder(webpToJpegCommand(ff.toString(), inFile.toString(), outFile.toString()))
                    .redirectErrorStream(true).start()
                val done = proc.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)
                if (!done) { proc.destroyForcibly(); return null }
                if (proc.exitValue() != 0 || !Files.isRegularFile(outFile)) return null
                runCatching { PictureReader.read(outFile, SIZE, SIZE) }.getOrNull()
            } finally {
                inFile.deleteIfExists()
                outFile.deleteIfExists()
            }
        }

        /** Renders a clean 256×256 PNG for a built-in preset color + profile initials. */
        internal fun renderPresetPng(presetId: String, name: String): ByteArray {
            val rgb = ProfilesApi.avatarColor(presetId, 0L, name)
            val img = BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_RGB)
            val g = img.createGraphics()
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
                g.color = Color(rgb)
                g.fillRect(0, 0, SIZE, SIZE)
                val text = initials(name)
                g.color = Color.WHITE
                g.font = Font(Font.SANS_SERIF, Font.BOLD, if (text.length == 1) 116 else 92)
                val fm = g.fontMetrics
                val tx = (SIZE - fm.stringWidth(text)) / 2
                val ty = (SIZE - fm.height) / 2 + fm.ascent
                g.drawString(text, tx, ty)
            } finally {
                g.dispose()
            }
            val baos = ByteArrayOutputStream()
            ImageIO.write(img, "png", baos)
            return baos.toByteArray()
        }

        private fun hashPrefix(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).take(6).joinToString("") { "%02x".format(it) }
    }

    @Serializable
    data class Entry(
        val created: Long,
        val version: String,
        val preset: String? = null,
        val file: String? = null,
        val imageBase64: String? = null,
    )

    @Serializable
    data class Saved(val entries: Map<Long, Entry> = emptyMap())

    private val indexFile = dataDir.resolve(INDEX_FILE)
    private val avatarsDir = dataDir.resolve(AVATARS_DIR)
    private val lock = Mutex()
    @Volatile private var saved = Saved()

    init {
        Files.createDirectories(dataDir)
        Files.createDirectories(avatarsDir)
        if (indexFile.exists()) {
            runCatching { ApiV1.json.decodeFromString<Saved>(indexFile.readText()) }.onSuccess { loaded ->
                var unpacked = false
                val cleaned = loaded.entries.mapValues { (_, entry) ->
                    if (entry.imageBase64 != null && entry.file != null) {
                        val safeName = Path.of(entry.file).fileName.toString()
                        runCatching {
                            val bytes = Base64.getDecoder().decode(entry.imageBase64)
                            writeBytesAtomically(avatarsDir.resolve(safeName), bytes)
                            unpacked = true
                        }
                        entry.copy(file = safeName, imageBase64 = null)
                    } else {
                        entry.copy(imageBase64 = null)
                    }
                }
                saved = Saved(cleaned)
                if (unpacked) runCatching { save(saved) }
            }
        }
    }

    /** Current avatar version/preset for [userId], or null when unset or belonging to a previous user with that ID. */
    suspend fun versionOf(userId: Long): String? = entryOf(userId)?.version

    private suspend fun entryOf(userId: Long): Entry? {
        val entry = saved.entries[userId] ?: return null
        val created = core.auth.userCreatedAt(userId) ?: return null
        return entry.takeIf { it.created == created }
    }

    /** Sets a built-in color preset for [userId], removing any uploaded file. */
    suspend fun setPreset(userId: Long, presetId: String): String {
        if (presetId !in presetIds) throw DomainException("profiles.error.avatarFormat", DomainException.Kind.BAD_REQUEST)
        core.auth.user(userId)
        val created = core.auth.userCreatedAt(userId) ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
        return lock.withLock {
            deleteOldFile(saved.entries[userId])
            val next = Entry(created = created, version = presetId, preset = presetId, file = null)
            save(Saved(saved.entries + (userId to next)))
            presetId
        }
    }

    /** Processes and stores an uploaded image for [userId]; returns the new cache-busting version string. */
    suspend fun setUpload(userId: Long, rawBytes: ByteArray): String {
        core.auth.user(userId)
        return store(userId, withContext(Dispatchers.Default) { processUpload(rawBytes) })
    }

    /** Stores a picture [processUpload] made, so a refused picture can be found before anything else changes. */
    suspend fun store(userId: Long, processed: ByteArray): String {
        val created = core.auth.userCreatedAt(userId) ?: throw DomainException("users.error.notFound", DomainException.Kind.NOT_FOUND)
        val version = "img-${hashPrefix(processed)}"
        val fileName = "$userId-$version.jpg"
        return lock.withLock {
            val previous = saved.entries[userId]
            Files.createDirectories(avatarsDir)
            writeBytesAtomically(avatarsDir.resolve(fileName), processed)
            if (previous?.file != null && previous.file != fileName) deleteOldFile(previous)
            val next = Entry(created = created, version = version, preset = null, file = fileName)
            save(Saved(saved.entries + (userId to next)))
            version
        }
    }

    /** Removes the profile picture for [userId], falling back to initials. */
    suspend fun remove(userId: Long) {
        core.auth.user(userId)
        forget(userId)
    }

    /** Deletes any stored avatar entry and file for a removed user. */
    suspend fun forget(userId: Long) = lock.withLock {
        val old = saved.entries[userId] ?: return@withLock
        deleteOldFile(old)
        save(Saved(saved.entries - userId))
    }

    /** Reads the avatar image bytes for [userId], or null when unset. */
    suspend fun read(userId: Long): AvatarImage? {
        val entry = entryOf(userId) ?: return null
        if (entry.file != null) {
            val safe = Path.of(entry.file).fileName.toString()
            val path = avatarsDir.resolve(safe)
            if (!Files.isRegularFile(path)) return null
            val bytes = withContext(Dispatchers.IO) { path.readBytes() }
            return AvatarImage(entry.version, "image/jpeg", bytes)
        }
        val preset = entry.preset ?: return null
        val user = runCatching { core.auth.user(userId) }.getOrNull() ?: return null
        val png = withContext(Dispatchers.Default) { renderPresetPng(preset, user.name) }
        return AvatarImage(entry.version, "image/png", png)
    }

    private fun deleteOldFile(entry: Entry?) {
        val f = entry?.file ?: return
        val safe = Path.of(f).fileName.toString()
        runCatching { avatarsDir.resolve(safe).deleteIfExists() }
    }

    private fun writeBytesAtomically(target: Path, bytes: ByteArray) {
        val part = target.resolveSibling("${target.fileName}.part")
        part.writeBytes(bytes)
        runCatching { Files.move(part, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            .getOrElse { Files.move(part, target, StandardCopyOption.REPLACE_EXISTING) }
    }

    private fun save(next: Saved) {
        val part = indexFile.resolveSibling("${indexFile.fileName}.part")
        part.writeText(ApiV1.json.encodeToString(next))
        runCatching { Files.move(part, indexFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            .getOrElse { Files.move(part, indexFile, StandardCopyOption.REPLACE_EXISTING) }
        saved = next
    }
}
