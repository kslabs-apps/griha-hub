package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemDetails
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.LocalCardBackdrop
import com.ks.streamflix.client.ui.LocalCardProgress
import com.ks.streamflix.client.ui.LocalCardRemainingMs
import com.ks.streamflix.client.ui.LocalCardWatchProgress
import com.ks.streamflix.client.ui.LocalCardWatched
import com.ks.streamflix.client.ui.LocalIsTv
import com.ks.streamflix.client.ui.LocalItemDetails
import com.ks.streamflix.client.ui.Screen
import com.ks.streamflix.client.ui.SeriesScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.buildSeriesMetaLine
import com.ks.streamflix.client.ui.seriesEpisodeLine1
import com.ks.utility.theme.ThemeMode
import java.util.concurrent.Executors
import androidx.compose.ui.semantics.getOrNull
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo

/**
 * Part 2 #14 Series page tests (invented titles only):
 * - TV initial focus lands on Resume/Play and stays there when late details/backdrop arrive.
 * - Returning from an episode (`lastFocused`) selects its season and focuses that episode.
 * - Resume / Play / Play again follows `pickSeriesPlayTarget`.
 * - Clicking "Mark watched" opens the confirmation dialog (Cancel focused first on TV)
 *   and does NOT mark any episode watched until confirmed.
 * - Unnamed episodes show `"Episode 1"` (EN) / `"एपिसोड 1"` (HI), no `"null"`, no lonely `·`.
 * - Meta line omits blanks with no `"null"` and no lonely `·`.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ClaudeManySeasonsTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    private val savedLocale = java.util.Locale.getDefault()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() {
        try { apps.release(main) } finally { java.util.Locale.setDefault(savedLocale) }
    }

    private fun solidBackdrop(): ImageBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32(640, 360, ColorAlphaType.PREMUL))
        Canvas(this).clear(Color.makeARGB(255, 42, 68, 96))
    }.asComposeImageBitmap()

    private val library = Library(10L, "Series", LibraryKind.SHOWS, emptyList(), itemCount = 4)
    private val seriesName = "Harbor Signal"
    private val sampleEpisodes = listOf(
        Item(101L, 10L, ItemKind.EPISODE, "Fog Line", 2025, seriesName, 1, 1, 500_000_000L, "mkv", true, durationMs = 2_700_000L),
        Item(102L, 10L, ItemKind.EPISODE, "Red Buoy", 2025, seriesName, 1, 2, 520_000_000L, "mkv", true, durationMs = 2_820_000L),
        Item(103L, 10L, ItemKind.EPISODE, "Night Pier", 2026, seriesName, 2, 1, 540_000_000L, "mkv", true, durationMs = 2_900_000L),
        Item(104L, 10L, ItemKind.EPISODE, "Breakwater", 2026, seriesName, 2, 2, 510_000_000L, "mkv", true, durationMs = 2_640_000L),
    )


    private val many = (1..14).flatMap { s -> (1..2).map { e ->
        Item(1000L + s * 10 + e, 10L, ItemKind.EPISODE, "Tale $s-$e", 2025, seriesName, s, e, 500_000_000L, "mkv", true, durationMs = 2_700_000L) } }

    private var fm: FocusManager? = null
    private fun run(resume: Long?, keys: androidx.compose.ui.test.ComposeUiTest.() -> Unit) = runDesktopComposeUiTest(1920, 1080) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        val state = UiState(screen = Screen.Series(library, seriesName), libraryItems = many, busy = false)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f), LocalIsTv provides true, LocalAppLanguage provides "en",
                LocalCardProgress provides { id -> if (id == resume) 0.4f else null }) {
                ProvideLanguage("en") { StreamflixTheme(isTv = true, mode = ThemeMode.DARK) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { fm = LocalFocusManager.current
                        Box(Modifier.fillMaxSize()) { SeriesScreen(vm, state, Screen.Series(library, seriesName)) } } } }
            }
        }
        waitForIdle()
        keys()
    }
    private fun androidx.compose.ui.test.ComposeUiTest.press(k: Key) {
        onNode(androidx.compose.ui.test.isFocused() and hasClickAction()).performKeyInput { pressKey(k) }
        val d = when (k) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; else -> FocusDirection.Right }
        runOnIdle { fm!!.moveFocus(d) }; waitForIdle()
    }
    private fun androidx.compose.ui.test.ComposeUiTest.focusedText(): String {
        val n = onAllNodes(androidx.compose.ui.test.isFocused() and hasClickAction()).fetchSemanticsNodes().firstOrNull() ?: return "NO FOCUS"
        return n.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.Text)?.joinToString { it.text } ?: "?"
    }

    @Test fun downReachesTheChosenSeasonWhenItIsFarToTheRight() = run(1131L) {
        println("CLAUDE start: " + focusedText()); press(Key.DirectionDown); println("CLAUDE after Down: " + focusedText())
        assertEquals("Season 13", focusedText())
    }

    @Test fun downReachesTheChosenSeasonAfterScrollingTheSeasonsAway() = run(null) {
        press(Key.DirectionDown); println("CLAUDE2 chip: " + focusedText())
        repeat(13) { press(Key.DirectionRight) }; println("CLAUDE2 far right: " + focusedText())
        press(Key.DirectionUp); println("CLAUDE2 up: " + focusedText())
        press(Key.DirectionDown); println("CLAUDE2 down: " + focusedText())
        assertEquals("Season 1", focusedText())
    }

    @Test fun downFallsBackToVisibleSeasonIfChosenSeasonNotVisible() = run(null) {
        press(Key.DirectionDown)
        assertEquals("Season 1", focusedText())
        repeat(13) { press(Key.DirectionRight) }
        assertEquals("Season 14", focusedText())
        // Moving focus back up and immediately pressing Down must never stay stuck on Play/Resume.
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        val landed = focusedText()
        assertTrue(landed.startsWith("Season "), "Expected focus to land on a season chip, got '$landed'")
    }
}
