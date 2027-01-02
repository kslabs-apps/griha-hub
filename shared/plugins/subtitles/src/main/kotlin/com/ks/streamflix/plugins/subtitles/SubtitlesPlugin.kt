package com.ks.streamflix.plugins.subtitles

import com.ks.streamflix.server.plugin.StoredData
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.SubtitleList
import com.ks.streamflix.api.SubtitleTrack
import com.ks.streamflix.api.SubtitlesApi
import com.ks.streamflix.ffmpeg.Ffmpeg
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.http.visibleItem
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.SESSION_AUTH
import com.ks.streamflix.server.plugin.ServerPlugin
import io.ktor.http.ContentType
import io.ktor.server.auth.authenticate
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytes
import io.ktor.server.routing.get
import io.ktor.server.routing.route
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.Locale
import kotlin.io.path.exists
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readBytes

/** A subtitle file next to a video: `Film.srt`, `Film.hi.srt`, `Film.en.forced.vtt`. */
data class SideCar(val path: Path, val language: String?, val forced: Boolean)

object SubtitleFiles {
    private val extensions = setOf("srt", "vtt", "ass", "ssa")

    /** The subtitle files that belong to [video], in a stable order. */
    fun sideCars(video: Path): List<SideCar> {
        val stem = video.fileName.toString().substringBeforeLast('.')
        val dir = video.parent ?: return emptyList()
        return Files.list(dir).use { files ->
            files.filter { it.isRegularFile() }.toList()
                .filter { f ->
                    val name = f.name
                    name.substringAfterLast('.').lowercase() in extensions &&
                        (name.substringBeforeLast('.') == stem || name.startsWith("$stem."))
                }
                .sortedBy { it.name }
                .map { f ->
                    val middle = f.name.substringBeforeLast('.').removePrefix(stem).trim('.').split('.').filter { it.isNotEmpty() }
                    val forced = middle.any { it.equals("forced", true) }
                    val language = middle.firstOrNull { it.length in 2..3 && it.all(Char::isLetter) && !it.equals("forced", true) }?.lowercase()
                    SideCar(f, language, forced)
                }
        }
    }

    private val WINDOWS_1252: Charset = Charset.forName("windows-1252")

    /** Decodes subtitle bytes via BOM sniff (UTF-8, UTF-16LE, UTF-16BE), strict UTF-8, then Windows-1252. */
    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        return try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: CharacterCodingException) {
            String(bytes, WINDOWS_1252)
        }
    }

    /** SRT to WebVTT: a header, `.` for the milliseconds comma, no byte-order mark, LF line ends. */
    fun srtToVtt(srt: String): String {
        val text = srt.removePrefix("﻿").replace("\r\n", "\n").replace('\r', '\n')
        val body = Regex("""(\d{1,2}:\d{2}:\d{2}),(\d{3})""").replace(text) { "${it.groupValues[1]}.${it.groupValues[2]}" }
        return "WEBVTT\n\n" + body.trim() + "\n"
    }

    /** A display label from a language code (`hi` → `Hindi`), with "forced" when it is. */
    fun label(language: String?, title: String?, forced: Boolean, fallback: String): String {
        val name = title ?: language?.let { code ->
            Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() && it != code } ?: code
        } ?: fallback
        return if (forced) "$name (forced)" else name
    }

    /** Counts subtitle dialogue cues in SRT/VTT (`-->`) or ASS/SSA (`Dialogue:`) text. */
    fun countCues(text: String): Int = text.lineSequence().count { line ->
        val trimmed = line.trimStart()
        "-->" in trimmed || trimmed.startsWith("Dialogue:", ignoreCase = true)
    }

    /**
     * When another track of the same language has at least [FEW_LINES_RATIO]x more lines, mark the
     * nearly empty track `fewLines = true` with `" (few lines)"` in its label. If the nearly empty
     * track carried `default = true`, move `default = true` to the fullest track of that language.
     */
    fun resolveFewLines(tracks: List<SubtitleTrack>): List<SubtitleTrack> {
        fun normLang(code: String?): String? =
            code?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "und" }
        val maxByLang = mutableMapOf<String, Int>()
        val bestByLang = mutableMapOf<String, Int>()
        tracks.forEachIndexed { idx, t ->
            val lang = normLang(t.language) ?: return@forEachIndexed
            val count = t.lineCount?.takeIf { it > 0 } ?: return@forEachIndexed
            val prev = maxByLang[lang]
            if (prev == null || count > prev) {
                maxByLang[lang] = count
                bestByLang[lang] = idx
            }
        }
        val langCounts = tracks.mapNotNull { normLang(it.language) }.groupingBy { it }.eachCount()
        val fewIndices = mutableSetOf<Int>()
        val promoteDefault = mutableSetOf<Int>()
        tracks.forEachIndexed { idx, t ->
            val lang = normLang(t.language) ?: return@forEachIndexed
            if ((langCounts[lang] ?: 0) < 2) return@forEachIndexed
            val count = t.lineCount?.takeIf { it > 0 } ?: return@forEachIndexed
            val max = maxByLang[lang] ?: return@forEachIndexed
            if (max >= count * FEW_LINES_RATIO) {
                fewIndices += idx
                if (t.default) {
                    val hasOtherDefault = tracks.withIndex().any { (i, other) ->
                        i != idx && normLang(other.language) == lang && other.default && (other.lineCount ?: 0) * FEW_LINES_RATIO > max
                    }
                    if (!hasOtherDefault) bestByLang[lang]?.let { promoteDefault += it }
                }
            }
        }
        return tracks.mapIndexed { idx, t ->
            when {
                idx in fewIndices -> {
                    val suffix = " (few lines)"
                    val newLabel = if (t.label.endsWith(suffix, ignoreCase = true)) t.label else t.label + suffix
                    t.copy(label = newLabel, default = false, fewLines = true)
                }
                idx in promoteDefault -> t.copy(default = true)
                else -> t
            }
        }
    }

    const val FEW_LINES_RATIO = 20
}

/**
 * Plugin `subtitles`: lists an item's side-car files and embedded text tracks and serves each as
 * WebVTT. Side-car SRT and VTT need nothing else; ASS files and embedded tracks need FFmpeg. Image
 * subtitles (PGS, DVD) are left to transcoding (burned in, stage 4).
 */
class SubtitlesPlugin(
    private val ffmpeg: Ffmpeg = Ffmpeg.locate(),
    private val emptyCountsRetryMillis: Long = DEFAULT_EMPTY_COUNTS_RETRY_MILLIS,
    private val clock: () -> Long = System::currentTimeMillis,
) : ServerPlugin {
    override val id = "subtitles"

    override fun storedData(dir: java.nio.file.Path, secrets: com.ks.streamflix.secrets.ProtectedSecrets?) = StoredData(replaced = listOf("vtt", "counts"))

    override fun install(context: PluginContext) {
        val cache = context.dataDir.resolve("vtt")
        val countsDir = context.dataDir.resolve("counts")
        Files.createDirectories(cache)
        Files.createDirectories(countsDir)
        val libraries = context.core.libraries
        val emptyPacketCounts = object : LinkedHashMap<Pair<String, Long>, Long>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Long>, Long>) = size > MAX_EMPTY_COUNTS_ENTRIES
        }

        fun fileMtime(source: Path): Long = runCatching { Files.getLastModifiedTime(source).toMillis() }.getOrDefault(0L)

        fun countsFile(source: Path): Path {
            val mtime = fileMtime(source)
            val key = MessageDigest.getInstance("SHA-256")
                .digest("${source.toAbsolutePath()}|$mtime".toByteArray())
                .joinToString("") { "%02x".format(it) }
            return countsDir.resolve("$key.json")
        }

        fun readCachedCounts(source: Path): Map<Int, Int>? = runCatching {
            val f = countsFile(source)
            if (!f.exists()) return null
            com.ks.streamflix.api.ApiV1.json.decodeFromString<Map<Int, Int>>(Files.readString(f))
        }.getOrNull()

        fun writeCachedCounts(source: Path, counts: Map<Int, Int>) {
            runCatching {
                Files.writeString(countsFile(source), com.ks.streamflix.api.ApiV1.json.encodeToString(kotlinx.serialization.serializer<Map<Int, Int>>(), counts))
            }
        }

        fun sideCarLineCount(side: Path): Int? = runCatching {
            val f = countsFile(side)
            if (f.exists()) {
                return@runCatching Files.readString(f).trim().toIntOrNull()
            }
            val n = SubtitleFiles.countCues(SubtitleFiles.decodeText(side.readBytes()))
            runCatching { Files.writeString(f, n.toString()) }
            n
        }.getOrNull()

        suspend fun tracks(itemId: Long, file: Path): List<Pair<SubtitleTrack, suspend () -> ByteArray?>> {
            val result = mutableListOf<Pair<SubtitleTrack, suspend () -> ByteArray?>>()
            SubtitleFiles.sideCars(file).forEachIndexed { n, side ->
                val ext = side.path.name.substringAfterLast('.').lowercase()
                if (ext in setOf("ass", "ssa") && ffmpeg.ffmpeg == null) return@forEachIndexed
                val id = "file-$n"
                val lineCount = sideCarLineCount(side.path)
                val track = SubtitleTrack(id, side.language, SubtitleFiles.label(side.language, null, side.forced, side.path.name), side.forced, false, SubtitlesApi.track(itemId, id), lineCount = lineCount)
                result += track to suspend {
                    when (ext) {
                        "vtt" -> SubtitleFiles.decodeText(side.path.readBytes()).toByteArray(Charsets.UTF_8)
                        "srt" -> SubtitleFiles.srtToVtt(SubtitleFiles.decodeText(side.path.readBytes())).toByteArray(Charsets.UTF_8)
                        else -> cached(cache, side.path, "file") { ffmpeg.ffmpegOutput(listOf("-i", side.path.toString(), "-f", "webvtt", "-")) }
                    }
                }
            }
            val streams = ffmpeg.probe(itemId, file)?.subtitles.orEmpty()
            // Count embedded subtitle packets once and cache ONLY when a language has >= 2 tracks and at least one lacks container lineCount.
            val langGroups = streams.mapNotNull { s -> s.language?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() && it != "und" } }
                .groupingBy { it }.eachCount()
            val needsPacketCount = streams.any { s ->
                val lang = s.language?.trim()?.lowercase(Locale.ROOT)
                lang != null && (langGroups[lang] ?: 0) >= 2 && s.lineCount == null
            }
            val packetCounts = if (needsPacketCount) {
                readCachedCounts(file) ?: run {
                    val key = file.toAbsolutePath().toString() to fileMtime(file)
                    val now = clock()
                    val skipRetry = synchronized(emptyPacketCounts) {
                        val recorded = emptyPacketCounts[key]
                        if (recorded != null && now - recorded < emptyCountsRetryMillis) {
                            true
                        } else {
                            if (recorded != null) emptyPacketCounts.remove(key)
                            false
                        }
                    }
                    if (skipRetry) {
                        emptyMap()
                    } else {
                        ffmpeg.subtitlePacketCounts(file).also { counts ->
                            if (counts.isNotEmpty()) {
                                synchronized(emptyPacketCounts) { emptyPacketCounts.remove(key) }
                                writeCachedCounts(file, counts)
                            } else {
                                synchronized(emptyPacketCounts) { emptyPacketCounts[key] = clock() }
                            }
                        }
                    }
                }
            } else emptyMap()
            // Picture tracks are listed for burning in (by the transcode plugin); they have no WebVTT.
            streams.filter { it.codec in Ffmpeg.IMAGE_SUBTITLES }.forEach { s ->
                val label = SubtitleFiles.label(s.language, s.title, s.forced, "Track ${s.index}")
                val count = s.lineCount ?: packetCounts[s.index]
                result += SubtitleTrack("stream-${s.index}", s.language, label, s.forced, s.default, "", burnIn = true, streamIndex = s.index, lineCount = count) to suspend { null }
            }
            streams.filter { it.codec in Ffmpeg.TEXT_SUBTITLES }.forEach { s ->
                val id = "stream-${s.index}"
                val count = s.lineCount ?: packetCounts[s.index]
                val track = SubtitleTrack(id, s.language, SubtitleFiles.label(s.language, s.title, s.forced, "Track ${s.index}"), s.forced, s.default, SubtitlesApi.track(itemId, id), streamIndex = s.index, lineCount = count)
                result += track to suspend {
                    cached(cache, file, id) { ffmpeg.ffmpegOutput(listOf("-i", file.toString(), "-map", "0:${s.index}", "-f", "webvtt", "-")) }
                }
            }
            val resolved = SubtitleFiles.resolveFewLines(result.map { it.first })
            return resolved.zip(result) { updated, (_, loader) -> updated to loader }
        }

        // Also away from home (phase 2, train D).
        context.openToRemote("GET ${SubtitlesApi.BASE}/items/{id}", "GET ${SubtitlesApi.BASE}/items/{id}/tracks/{name}.vtt")
        context.openToBrowser("GET ${SubtitlesApi.BASE}/items/{id}", "GET ${SubtitlesApi.BASE}/items/{id}/tracks/{name}.vtt")
        context.routes {
            authenticate(SESSION_AUTH) {
                route(SubtitlesApi.BASE) {
                    get("items/{id}") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("item.error.notFound", DomainException.Kind.NOT_FOUND)
                        // A video among photos has no subtitles; a text track there can hold where it was filmed.
                        val kind = call.visibleItem(context.core, id).kind
                        if (kind == ItemKind.VIDEO || kind == ItemKind.DOCUMENT) return@get call.respond(SubtitleList(emptyList()))
                        call.respond(SubtitleList(tracks(id, libraries.fileOf(id)).map { it.first }))
                    }
                    get("items/{id}/tracks/{track}.vtt") {
                        val id = call.parameters["id"]?.toLongOrNull() ?: throw DomainException("item.error.notFound", DomainException.Kind.NOT_FOUND)
                        val kind = call.visibleItem(context.core, id).kind
                        if (kind == ItemKind.VIDEO || kind == ItemKind.DOCUMENT) throw DomainException("subtitles.error.notFound", DomainException.Kind.NOT_FOUND)
                        val wanted = call.parameters["track"]
                        val loader = tracks(id, libraries.fileOf(id)).firstOrNull { it.first.id == wanted }?.second
                            ?: throw DomainException("subtitles.error.notFound", DomainException.Kind.NOT_FOUND)
                        val bytes = loader() ?: throw DomainException("subtitles.error.notFound", DomainException.Kind.NOT_FOUND)
                        call.respondBytes(bytes, ContentType("text", "vtt").withParameter("charset", "utf-8"))
                    }
                }
            }
        }
    }

    /** Converted subtitles are kept, keyed by the source file, its time and the track. */
    private suspend fun cached(dir: Path, source: Path, track: String, make: suspend () -> ByteArray?): ByteArray? {
        val key = MessageDigest.getInstance("SHA-256")
            .digest("${source.toAbsolutePath()}|${Files.getLastModifiedTime(source).toMillis()}|$track".toByteArray())
            .joinToString("") { "%02x".format(it) }
        val file = dir.resolve("$key.vtt")
        if (file.exists()) return file.readBytes()
        return make()?.also { Files.write(file, it) }
    }

    companion object {
        const val DEFAULT_EMPTY_COUNTS_RETRY_MILLIS = 10 * 60 * 1000L
        const val MAX_EMPTY_COUNTS_ENTRIES = 512
    }
}
