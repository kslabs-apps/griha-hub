package com.ks.streamflix.server

import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.server.domain.NameParser
import com.ks.streamflix.server.domain.ParsedName
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NameParserTest {
    private fun movie(vararg path: String) = NameParser.parse(path.toList(), LibraryKind.MOVIES)
    private fun show(vararg path: String) = NameParser.parse(path.toList(), LibraryKind.SHOWS)

    @Test fun filmWithYearInBrackets() =
        assertEquals(ParsedName(ItemKind.MOVIE, "The Long Road", 2019), movie("The Long Road (2019).mkv"))

    @Test fun filmWithDotsAndReleaseTags() =
        assertEquals(ParsedName(ItemKind.MOVIE, "The Long Road", 2019), movie("The.Long.Road.2019.1080p.BluRay.x264.mkv"))

    @Test fun filmNamedByItsFolder() =
        assertEquals(ParsedName(ItemKind.MOVIE, "Quiet Hills", 2008), movie("Quiet Hills (2008)", "qh-1080p.mp4"))

    @Test fun titleThatIsAYearKeepsIt() =
        assertEquals(ParsedName(ItemKind.MOVIE, "2001 A Space Trip", 1968), movie("2001 A Space Trip (1968).mkv"))

    @Test fun titleStartingWithATagWord() =
        assertEquals(ParsedName(ItemKind.MOVIE, "DTS Test", 2025), movie("DTS Test (2025)", "DTS Test (2025).mkv"))

    @Test fun filmWithoutYear() =
        assertEquals(ParsedName(ItemKind.MOVIE, "Home Video"), movie("Home_Video.mp4"))

    @Test fun episodeInSeasonFolder() = assertEquals(
        ParsedName(ItemKind.EPISODE, "The Pilot", null, "Night Shift", 1, 2),
        show("Night Shift", "Season 01", "Night Shift S01E02 The Pilot.mkv"),
    )

    @Test fun episodeWithDotsAndTags() = assertEquals(
        ParsedName(ItemKind.EPISODE, "Night Shift S03E10", null, "Night Shift", 3, 10),
        show("Night.Shift.S03E10.720p.WEB-DL.mkv"),
    )

    @Test fun episodeCrossFormat() = assertEquals(
        ParsedName(ItemKind.EPISODE, "Rain", null, "Garden Tales", 2, 5),
        show("Garden Tales (2015)", "2x05 - Rain.mp4"),
    )

    // issue: SF-069
    @Test fun episodesWithSpacedEpFinaleAndSeriesFoldersGroupUnderOneSeries() {
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Jaali Note - Ft. Shrikant Verma, Garima Vikrant Singh", null, "Family Kirana Store", 1, 1),
            show("Family Kirana Store S1 - EP01 - Jaali Note - Ft. Shrikant Verma, Garima Vikrant Singh.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Mohalle Ki Shaadi - Ft. Shrikant Verma, Garima, Hemant - TVF", null, "Family Kirana Store", 2, 5),
            show("Family Kirana Store S2 Finale - EP05 - Mohalle Ki Shaadi - Ft. Shrikant Verma, Garima, Hemant - TVF.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Mohalle Ki Diwali - Ft. Shrikant Verma, Garima, Hemant - TVF", null, "Family Kirana Store", 3, 5),
            show("Family Kirana Store", "Family Kirana Store S3 Finale - EP05 - Mohalle Ki Diwali - Ft. Shrikant Verma, Garima, Hemant - TVF.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Digital Scam", null, "Family Kirana Store", 2, 3),
            show("Family Kirana Store Season 2 Episode 3 - Digital Scam.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Digital Scam", null, "Family Kirana Store", 2, 3),
            show("Family Kirana Store", "Season 02", "EP03 - Digital Scam.mkv"),
        )
        // Even an unnumbered video inside a series folder stays under that series.
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Behind The Scenes", null, "Family Kirana Store", 2, null),
            show("Family Kirana Store", "Season 2", "Behind The Scenes.mkv"),
        )
    }

    @Test fun aTmdbIdInANameIsNoPartOfTheTitle() {
        assertEquals(ParsedName(ItemKind.MOVIE, "Quiet Hills", 2008), movie("Quiet Hills (2008) [tmdbid-12345]", "film.mkv"))
        assertEquals("Night Shift", show("Night Shift {tmdb-77}", "Season 01", "Night Shift S01E02.mkv").series)
        assertEquals(12345L, NameParser.tmdbId(listOf("Quiet Hills [tmdbid=12345]", "film.mkv")))
        // The part nearest the file wins.
        assertEquals(2L, NameParser.tmdbId(listOf("Box [tmdbid-1]", "Film (tmdb-2).mkv")))
        assertEquals(null, NameParser.tmdbId(listOf("Film 12345.mkv")))
    }

    @Test fun aSeriesYearComesFromItsFolderOrTheNameBeforeTheEpisode() {
        assertEquals(2015, NameParser.seriesYear(listOf("Garden Tales (2015)", "Season 02", "2x05.mp4")))
        assertEquals(2020, NameParser.seriesYear(listOf("Love [2020]", "Love S01E01.mkv")))
        assertEquals(2020, NameParser.seriesYear(listOf("Love (2020) S01E01.mkv")))
        assertEquals(null, NameParser.seriesYear(listOf("Love", "Season 1", "Love S01E01 (1999).mkv")))
    }

    @Test fun anEpisodeInAFilmLibraryIsNoticed() {
        assertTrue(NameParser.looksLikeEpisode(movie("Night.Shift.S03E10.720p.mkv").title))
        assertFalse(NameParser.looksLikeEpisode(movie("Seven Samurai (1954).mkv").title))
    }

    // Spec 57 B5(b): untidy season/part/quality tags stripped cleanly from series names
    @Test fun untidySeriesFoldersStripSeasonPartAndQualityTags() {
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Harbor Lights S01E01", null, "Harbor Lights", 1, 1),
            show("Harbor Lights S01 PART-1 720p WEB-DL", "Harbor.Lights.S01E01.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Harbor Lights S01E02", null, "Harbor Lights", 1, 2),
            show("Harbor.Lights.S01.1080p.WEB-DL", "Harbor.Lights.S01E02.720p.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "River Watch S02E03", null, "River Watch", 2, 3),
            show("River Watch (2024) S02 720p.WEB-DL", "River Watch S02E03.mkv"),
        )
    }

    // Spec 57 B5(c) & I1: films stay films; clear episode marks and multi-video season folders group as episodes
    @Test fun seriesFolderInsideMoviesParsesAsEpisodes() {
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Harbor Lights S01E01", null, "Harbor Lights", 1, 1),
            movie("Harbor.Lights.S01.720p", "Harbor.Lights.S01E01.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "My Show S01E02", null, "My Show", 1, 2),
            movie("My.Show.S01.720p.WEB-DL", "My.Show.S01E02.mkv"),
        )
        // Single video in a season-marked folder stays a movie (only >= 2 videos group without SxxExx / NxNN).
        assertEquals(
            ItemKind.MOVIE,
            movie("Harbor.Lights.S01.WEB-DL", "Special Clip.mkv").kind,
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Special Clip", null, "Harbor Lights", 1, null),
            NameParser.parse(listOf("Harbor.Lights.S01.WEB-DL", "Special Clip.mkv"), LibraryKind.MOVIES, folderVideoCount = 2),
        )
        // Spec 57 I1: normal film folders whose names contain "Season" or "Episode" stay movies.
        assertEquals(
            ParsedName(ItemKind.MOVIE, "Open Season 2", 2008),
            movie("Open Season 2 (2008)", "Open Season 2 (2008).mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.MOVIE, "Star Wars Episode 4 A New Hope", 1977),
            movie("Star Wars Episode 4 A New Hope (1977)", "Star Wars Episode 4 A New Hope (1977).mkv"),
        )
    }

    // Spec 57 I3: initialism dots (S.W.A.T) stay intact; no trailing dot before a year.
    @Test fun initialismDotsAreKeptWithoutTrailingDot() {
        assertEquals(ParsedName(ItemKind.MOVIE, "S.W.A.T"), movie("S.W.A.T.mkv"))
        assertEquals(ParsedName(ItemKind.MOVIE, "S.W.A.T", 2017), movie("S.W.A.T. (2017).mkv"))
        assertEquals(ParsedName(ItemKind.MOVIE, "S.W.A.T", 2017), movie("S.W.A.T.2017.1080p.mkv"))
        assertEquals(
            ParsedName(ItemKind.EPISODE, "S.W.A.T S01E02", null, "S.W.A.T", 1, 2),
            show("S.W.A.T. (2017)", "S.W.A.T.S01E02.mkv"),
        )
    }

    // Spec 57 I1: end-to-end Movies scan distinguishes single-file film folder vs multi-file season folder.
    @Test fun moviesScanCountsVideosPerFolder() {
        TestServer().use { s ->
            val media = mediaFolder(
                "Open Season 2 (2008)/Open Season 2 (2008).mkv" to 100,
                "Star Wars Episode 4 A New Hope (1977)/Star Wars Episode 4 A New Hope (1977).mkv" to 101,
                "Harbor.Lights.S01.WEB-DL/Clip 1.mkv" to 102,
                "Harbor.Lights.S01.WEB-DL/Clip 2.mkv" to 103,
            )
            val items = runBlocking {
                val lib = s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString())
                s.server.libraries.scan(lib.id)
                s.server.libraries.items(lib.id).sortedBy { it.title }
            }
            assertEquals(4, items.size)
            val openSeason = items.single { it.title == "Open Season 2" }
            assertEquals(ItemKind.MOVIE, openSeason.kind)
            assertEquals(2008, openSeason.year)
            val starWars = items.single { it.title == "Star Wars Episode 4 A New Hope" }
            assertEquals(ItemKind.MOVIE, starWars.kind)
            assertEquals(1977, starWars.year)
            val clips = items.filter { it.title.startsWith("Clip ") }
            assertEquals(2, clips.size)
            assertTrue(clips.all { it.kind == ItemKind.EPISODE && it.series == "Harbor Lights" && it.season == 1 })
        }
    }

    @Test fun videoAndExtras() {
        assertTrue(NameParser.isVideo("a.MKV"))
        assertFalse(NameParser.isVideo("a.srt"))
        assertFalse(NameParser.isVideo("._a.mkv"))
        assertTrue(NameParser.isExtra(listOf("Film (2019)", "Sample", "f.mkv")))
        assertTrue(NameParser.isExtra(listOf("film-sample.mkv")))
        assertFalse(NameParser.isExtra(listOf("Sampled Lives (2020).mkv")))
    }

    @Test fun stripVideoExtensionsRemovesRepeatedExtensions() {
        assertEquals("Silver.Moon.S01.720p", NameParser.stripVideoExtensions("Silver.Moon.S01.720p.mkv.mp4"))
        assertEquals("Frost.Vow.S01.1080p", NameParser.stripVideoExtensions("Frost.Vow.S01.1080p.mkv"))
        assertEquals("S.W.A.T", NameParser.stripVideoExtensions("S.W.A.T.mkv"))
        assertEquals("notes.txt", NameParser.stripVideoExtensions("notes.txt"))
    }

    @Test fun looseSeasonOnlyAndDoubleExtensionFilesParseAsEpisodes() {
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Silver Moon", null, "Silver Moon", 1, null),
            show("Silver.Moon.S01.720p.mkv.mp4"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Silver Moon", null, "Silver Moon", 1, null),
            movie("Silver.Moon.S01.720p.mkv.mp4"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Frost Vow", null, "Frost Vow", 1, null),
            show("Frost.Vow.S01.1080p.mkv"),
        )
        assertEquals(
            ParsedName(ItemKind.EPISODE, "Frost Vow", null, "Frost Vow", 1, null),
            movie("Frost.Vow.S01.1080p.mkv"),
        )
        // Regressions: film titles containing Season/Episode words or initialisms stay movies.
        assertEquals(ParsedName(ItemKind.MOVIE, "Open Season 2"), movie("Open Season 2.mkv"))
        assertEquals(ParsedName(ItemKind.MOVIE, "Star Wars Episode 4"), movie("Star Wars Episode 4.mkv"))
        assertEquals(ParsedName(ItemKind.MOVIE, "S.W.A.T"), movie("S.W.A.T.mkv"))
        assertEquals(ParsedName(ItemKind.MOVIE, "S.W.A.T", 2017), movie("S.W.A.T. (2017).mkv"))
    }

    @Test fun moviesScanGroupsSevenEpisodeSeasonFolder() {
        TestServer().use { s ->
            val files = (1..7).map { n -> "Shadow.Cipher.S01/Shadow.Cipher.S01E0$n.mkv" to (100 + n) }
            val media = mediaFolder(*files.toTypedArray())
            val items = runBlocking {
                val lib = s.server.ensureLibrary("Movies", LibraryKind.MOVIES, media.toString())
                s.server.libraries.scan(lib.id)
                s.server.libraries.items(lib.id).sortedBy { it.episode }
            }
            assertEquals(7, items.size)
            assertTrue(items.all { it.kind == ItemKind.EPISODE && it.series == "Shadow Cipher" && it.season == 1 })
            assertEquals((1..7).toList(), items.map { it.episode })
        }
    }
}
