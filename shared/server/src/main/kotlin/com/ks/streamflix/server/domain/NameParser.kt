package com.ks.streamflix.server.domain

import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind

/** What a file's path says about it, before any metadata is read. */
data class ParsedName(
    val kind: ItemKind,
    val title: String,
    val year: Int? = null,
    val series: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
)

/**
 * Reads titles from file and folder names.
 *
 * Films: `Film Name (2019).mkv`, `Film.Name.2019.1080p.mkv`, or `Film Name (2019)/film.mkv`.
 * Series: `Show/Season 01/Show S01E02 Title.mkv`, `Show/Show 1x02.mkv`, `Show S01E02.mkv`.
 */
object NameParser {
    val videoExtensions = setOf(
        "mkv", "mp4", "m4v", "mov", "avi", "webm", "ts", "m2ts", "mts", "wmv", "mpg", "mpeg", "flv", "ogv", "3gp",
    )

    /** RAW camera files: listed, and shown by the preview inside them (the `photos` plugin). */
    val rawExtensions = setOf("dng", "cr2", "cr3", "nef", "arw", "orf", "rw2", "raf")

    /** The photo formats: Java reads some itself, the bundled FFmpeg the others. */
    val imageExtensions = setOf("jpg", "jpeg", "png", "gif", "bmp", "heic", "heif", "webp") + rawExtensions

    private val yearRegex = Regex("""(?<![0-9])[(\[]?((?:19|20)[0-9]{2})[)\]]?(?![0-9])""")
    // Matches S01E02, S1 - EP03, S2 Finale - EP05, Season 1 Episode 2, etc.
    private val episodeRegex = Regex(
        """(?i)(?<![a-z0-9])(?:s|season[ ._-]+)([0-9]{1,2})(?:[ ._-]+(?:finale|special|part[ ._-]*[0-9]+))?[ ._-]*(?:ep|episode|e)[ ._-]*([0-9]{1,3})(?![0-9])""",
    )
    private val crossRegex = Regex("""(?i)(?<![a-z0-9])([0-9]{1,2})x([0-9]{1,3})(?![0-9])""")
    private val episodeOnlyRegex = Regex("""(?i)(?<![a-z0-9])(?:ep|episode)[ ._-]*([0-9]{1,3})(?![0-9])""")
    private val seasonFolderRegex = Regex("""(?i)^(?:season|series|s)[ ._-]*([0-9]{1,2})$""")
    private val seasonMarkRegex = Regex("""(?i)(?:^|[ ._-]+)(?:s0*[0-9]{1,2}|season[ ._-]*[0-9]{1,2})(?:[ ._-]+(?:part|pt|vol|volume)[ ._-]*[0-9]+)?(?=$|[ ._-])""")
    // Strict `S01` token for loose files in a movie library (never matches "Open Season 2" or "S.W.A.T.").
    private val strictSeasonTokenRegex = Regex("""(?i)(?:^|[ ._-])s0*([0-9]{1,2})(?=$|[ ._-])""")

    /** A TMDB id the owner wrote into a file or folder name: `Name [tmdbid-12345]`, `Name {tmdb-12345}`. */
    private val tmdbRegex = Regex("""(?i)[\[{(]\s*tmdb(?:id)?\s*[-=]\s*([0-9]{1,9})\s*[\]})]""")
    private val folderYearRegex = Regex("""[(\[]((?:19|20)[0-9]{2})[)\]]""")

    /** The TMDB id in a path; the part nearest the file wins. */
    fun tmdbId(segments: List<String>): Long? =
        segments.asReversed().firstNotNullOfOrNull { tmdbRegex.find(it)?.groupValues?.get(1)?.toLong() }

    /** Strips repeated trailing video extensions (e.g. `Silver.Moon.S01.720p.mkv.mp4` -> `Silver.Moon.S01.720p`). */
    fun stripVideoExtensions(fileName: String): String {
        var result = fileName
        while (true) {
            val dot = result.lastIndexOf('.')
            if (dot <= 0) break
            if (result.substring(dot + 1).lowercase() in videoExtensions) {
                result = result.substring(0, dot)
            } else {
                break
            }
        }
        return result
    }

    /** The year a series folder names, as in `Love (2020)/Season 01/…`: the folders nearest the file first. */
    fun seriesYear(segments: List<String>): Int? {
        val stem = stripVideoExtensions(segments.last())
        val before = (episodeRegex.find(stem) ?: crossRegex.find(stem) ?: episodeOnlyRegex.find(stem))?.let { stem.substring(0, it.range.first) }
        val folders = segments.dropLast(1).takeLast(2).asReversed().filterNot { seasonFolderRegex.matches(it.trim()) }
        return (folders + listOfNotNull(before)).firstNotNullOfOrNull { folderYearRegex.find(it)?.groupValues?.get(1)?.toInt() }
    }

    /** Words that start the release details of a name (quality, source, codec); the title ends before them. */
    private val tags = setOf(
        "2160p", "1080p", "1080i", "720p", "576p", "480p", "4k", "uhd", "hdr", "hdr10", "dv",
        "bluray", "blu-ray", "bdrip", "brrip", "webrip", "web-dl", "webdl", "web", "hdtv", "dvdrip", "dvd", "remux",
        "x264", "x265", "h264", "h265", "hevc", "avc", "xvid", "aac", "ac3", "dts", "atmos",
        "proper", "repack", "extended", "unrated", "remastered", "imax",
    )

    /** A title with `S01E02` in it: in a film library, most likely an episode of a series. */
    fun looksLikeEpisode(title: String): Boolean = episodeRegex.containsMatchIn(title)

    fun isVideo(fileName: String): Boolean =
        !fileName.startsWith(".") && fileName.substringAfterLast('.', "").lowercase() in videoExtensions

    /** The phone videos a photo library lists among its pictures. */
    val photoVideoExtensions = setOf("mov", "mp4")

    /** The audio files a songs library lists, beside its music videos. */
    val songExtensions = setOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

    /**
     * Whether a file belongs in a library of [kind]: pictures and phone videos in a photo library,
     * songs and music videos in a songs library, videos in the others.
     */
    fun belongs(segments: List<String>, kind: LibraryKind): Boolean {
        val name = segments.last()
        val extension = name.substringAfterLast('.', "").lowercase()
        return when (kind) {
            LibraryKind.MOVIES, LibraryKind.SHOWS -> isVideo(name) && !isExtra(segments)
            LibraryKind.PHOTOS -> !name.startsWith(".") && (extension in imageExtensions || extension in photoVideoExtensions)
            // A music video may be named "… trailer" or sit in "Extras": nothing is skipped.
            LibraryKind.SONGS -> !name.startsWith(".") && (extension in songExtensions || extension in videoExtensions)
            LibraryKind.MUSIC_VIDEOS -> !name.startsWith(".") && extension in videoExtensions
            LibraryKind.DOCUMENTS -> !name.startsWith(".") && !name.equals("thumbs.db", true) && !name.equals("desktop.ini", true)
        }
    }

    /** A sample or trailer next to the real file, skipped by the scanner. */
    fun isExtra(segments: List<String>): Boolean {
        val stem = stripVideoExtensions(segments.last()).lowercase()
        if (segments.dropLast(1).any { it.lowercase() in setOf("sample", "samples", "trailers", "extras") }) return true
        return Regex("""(?:^|[ ._-])(sample|trailer)$""").containsMatchIn(stem)
    }

    /**
     * Parses [segments], the path of a file relative to its library folder (folders first, the file
     * name last), for a library of [kind].
     */
    fun parse(segments: List<String>, kind: LibraryKind, folderVideoCount: Int = 1): ParsedName {
        require(segments.isNotEmpty())
        return when (kind) {
            LibraryKind.MOVIES -> movie(segments, folderVideoCount)
            LibraryKind.SHOWS -> episode(segments) ?: unnumberedEpisode(segments)
            // A photo, and a video among photos, keeps its file name.
            LibraryKind.PHOTOS -> {
                val video = segments.last().substringAfterLast('.', "").lowercase() in photoVideoExtensions
                ParsedName(if (video) ItemKind.VIDEO else ItemKind.PHOTO, segments.last().substringBeforeLast('.'), null)
            }
            // The file name; the `songs` plugin shows what the file's tags say.
            LibraryKind.SONGS -> {
                val audio = segments.last().substringAfterLast('.', "").lowercase() in songExtensions
                ParsedName(if (audio) ItemKind.SONG else ItemKind.MUSIC_VIDEO, segments.last().substringBeforeLast('.'), null)
            }
            LibraryKind.MUSIC_VIDEOS -> ParsedName(ItemKind.MUSIC_VIDEO, segments.last().substringBeforeLast('.'), null)
            LibraryKind.DOCUMENTS -> {
                val name = segments.last()
                val stem = name.substringBeforeLast('.').ifEmpty { name }
                ParsedName(ItemKind.DOCUMENT, stem, null)
            }
        }
    }

    private fun movie(segments: List<String>, folderVideoCount: Int = 1): ParsedName {
        val stem = stripVideoExtensions(segments.last())
        val fromFile = titleAndYear(stem)
        val fromFolder = if (segments.size >= 2) titleAndYear(segments[segments.size - 2]) else null
        val sameNameAndYear = fromFolder != null && fromFile.second != null &&
            fromFolder.second == fromFile.second && fromFolder.first.equals(fromFile.first, ignoreCase = true)
        if (segments.size >= 2 && !sameNameAndYear) {
            // Clear episode mark in the file itself (`S01E02`, `1x02`) always groups as an episode.
            episode(segments, strictPair = true)?.let { return it }
            // Season-marked folder only groups as a series when it holds two or more videos.
            if (folderVideoCount >= 2 && segments.dropLast(1).any {
                    val c = clean(it)
                    seasonMarkRegex.containsMatchIn(c) || seasonFolderRegex.matches(it.trim())
                }
            ) {
                return episode(segments) ?: unnumberedEpisode(segments)
            }
        }
        // Loose file with a clear `S01` token and no episode pair (e.g. `Frost.Vow.S01.1080p.mkv`).
        if (fromFolder?.second == null) {
            val seasonMatch = strictSeasonTokenRegex.find(clean(stem))
            if (seasonMatch != null) {
                val series = cleanSeriesName(stem).takeIf { it.isNotEmpty() } ?: fromFile.first
                val season = seasonMatch.groupValues[1].toInt()
                return ParsedName(ItemKind.EPISODE, series, null, series, season, null)
            }
        }
        if (fromFile.second != null || segments.size == 1) return ParsedName(ItemKind.MOVIE, fromFile.first, fromFile.second)
        // `Film Name (2019)/film.mkv`: the folder has the better name.
        return if (fromFolder != null && fromFolder.second != null) ParsedName(ItemKind.MOVIE, fromFolder.first, fromFolder.second)
        else ParsedName(ItemKind.MOVIE, fromFile.first, null)
    }

    private fun episode(segments: List<String>, strictPair: Boolean = false): ParsedName? {
        val stem = stripVideoExtensions(segments.last())
        val parents = segments.dropLast(1)
        val folders = parents.filterNot { seasonFolderRegex.matches(it.trim()) }
        val seasonFolder = parents.asReversed().firstNotNullOfOrNull { seasonFolderRegex.matchEntire(it.trim())?.groupValues?.get(1)?.toInt() }
        val pair = episodeRegex.find(stem) ?: crossRegex.find(stem)
        val match = if (strictPair) (pair ?: return null) else (pair ?: episodeOnlyRegex.find(stem) ?: return null)
        val season = if (pair != null) pair.groupValues[1].toInt() else seasonFolder
        val episode = if (pair != null) pair.groupValues[2].toInt() else match.groupValues[1].toInt()
        val before = clean(stem.substring(0, match.range.first))
        val after = cutAtTags(clean(stem.substring(match.range.last + 1)), title = false)
        val series = folders.firstOrNull()?.let(::cleanSeriesName)?.takeIf { it.isNotEmpty() }
            ?: cleanSeriesName(before).takeIf { it.isNotEmpty() }
            ?: stem
        val title = after.ifEmpty {
            if (season != null) "$series S%02dE%02d".format(season, episode) else "$series E%02d".format(episode)
        }
        return ParsedName(ItemKind.EPISODE, title, null, series, season, episode)
    }

    /** A video in a series library with no episode number still belongs to its series folder (or season-marked filename). */
    private fun unnumberedEpisode(segments: List<String>): ParsedName {
        val stem = stripVideoExtensions(segments.last())
        val (fileTitle, fileYear) = titleAndYear(stem)
        val parents = segments.dropLast(1)
        val seasonFromParents = parents.asReversed().firstNotNullOfOrNull {
            seasonFolderRegex.matchEntire(it.trim())?.groupValues?.get(1)?.toInt()
                ?: seasonMarkRegex.find(clean(it))?.value?.let { m -> Regex("[0-9]{1,2}").find(m)?.value?.toInt() }
        }
        val seriesFromParents = parents.firstOrNull { !seasonFolderRegex.matches(it.trim()) }?.let(::cleanSeriesName)?.takeIf { it.isNotEmpty() }
        if (seriesFromParents == null) {
            val stemSeasonMatch = seasonMarkRegex.find(clean(stem))
            if (stemSeasonMatch != null) {
                val stemSeries = cleanSeriesName(stem).takeIf { it.isNotEmpty() } ?: fileTitle
                val stemSeason = Regex("[0-9]{1,2}").find(stemSeasonMatch.value)?.value?.toInt()
                return ParsedName(ItemKind.EPISODE, stemSeries, null, stemSeries, stemSeason, null)
            }
        }
        return ParsedName(ItemKind.EPISODE, fileTitle, fileYear, seriesFromParents, seasonFromParents, null)
    }

    private fun isInitialismDot(s: String, i: Int): Boolean {
        val prevLetter = i > 0 && s[i - 1].isLetter()
        val prevBefore = i < 2 || !s[i - 2].isLetterOrDigit()
        val nextLetter = i + 1 < s.length && s[i + 1].isLetter()
        val nextAfter = i + 2 >= s.length || !s[i + 2].isLetterOrDigit()
        return prevLetter && prevBefore && nextLetter && nextAfter
    }

    private fun replaceSeparatorDots(s: String, onlyBetweenAlnum: Boolean): String = buildString(s.length) {
        for (i in s.indices) {
            val c = s[i]
            if (c == '.') {
                val betweenAlnum = i > 0 && s[i - 1].isLetterOrDigit() && i + 1 < s.length && s[i + 1].isLetterOrDigit()
                val shouldReplace = (!onlyBetweenAlnum || betweenAlnum) && !isInitialismDot(s, i)
                append(if (shouldReplace) ' ' else '.')
            } else {
                append(c)
            }
        }
    }

    /** Cleans a series folder or name: cuts at the first season/part marker (`S01`, `S01 PART-1`, `Season 2`) or release tag (`720p`, `WEB-DL`). */
    private fun cleanSeriesName(raw: String): String {
        val spaced = replaceSeparatorDots(clean(raw), onlyBetweenAlnum = true)
        val cutSeason = seasonMarkRegex.find(spaced)?.takeIf { it.range.first > 0 }?.let { spaced.substring(0, it.range.first) } ?: spaced
        return titleAndYear(cutSeason).first.let(::cutAtTags).trim(' ', '-', '(', '[', '.')
    }

    /** The title and year in a name such as `Film.Name.2019.1080p` or `Film Name (2019)`. */
    private fun titleAndYear(name: String): Pair<String, Int?> {
        val text = clean(name)
        // The last year-like number is the year, so `2001 A Space Odyssey (1968)` keeps its title.
        val match = yearRegex.findAll(text).lastOrNull { it.range.first > 0 }
        if (match != null) {
            val title = cutAtTags(text.substring(0, match.range.first).trim(' ', '-', '(', '[', '.'))
            if (title.isNotEmpty()) return title to match.groupValues[1].toInt()
        }
        return cutAtTags(text).ifEmpty { text } to null
    }

    /** Dots and underscores become spaces when the name has no spaces of its own. */
    private fun clean(raw: String): String {
        // The id is for the details plugin; it is no part of the title.
        val name = tmdbRegex.replace(raw, "").trim()
        val spaced = if (' ' !in name) replaceSeparatorDots(name, onlyBetweenAlnum = false).replace('_', ' ') else name.replace('_', ' ')
        return spaced.replace(Regex("""\s+"""), " ").trim(' ', '-', '.')
    }

    /**
     * The text before the first release tag. A film or series title never starts with release
     * details, so its first word ("DTS", "4K") is kept ([title]); after an episode number it is not.
     */
    private fun cutAtTags(text: String, title: Boolean = true): String {
        val words = text.split(' ')
        val end = words.withIndex().indexOfFirst { (i, w) -> (i > 0 || !title) && w.lowercase().trim('[', ']', '(', ')') in tags }
        val kept = if (end < 0) words else words.take(end)
        return kept.joinToString(" ").trim(' ', '-', '(', '[', '.')
    }
}
