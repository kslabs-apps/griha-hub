package com.ks.streamflix.client

import androidx.compose.runtime.Composable
import com.ks.streamflix.client.net.HttpTransport
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.Screen
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain

@OptIn(ExperimentalCoroutinesApi::class)
class BackStackStateTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()

    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    private class TvTestHost(override val settings: SettingsStore = MemorySettings()) : PlatformHost {
        override val isTv = true
        override val transport: HttpTransport = UrlConnectionTransport()
        override val preferredLanguages = listOf("en")
        override val appVersion = "test"
        override val hasPlayer = true
        override suspend fun discover() = emptyList<FoundServer>()
        override fun openExternally(url: String) = false
        @Composable override fun Player(
            request: PlayRequest,
            onProgress: (Long, Long) -> Unit,
            onExit: (Long, Long) -> Unit,
            onFailure: (PlaybackProblem, Long) -> Boolean,
            onNext: (Long, com.ks.streamflix.client.playback.Viewer) -> Unit,
        ) = Unit
    }

    @Test fun savedStateKeysStayBoundedAndFocusedItemRestoresPerDepth() {
        val vm = apps.keep(AppViewModel(TvTestHost(), emptyList()))

        // Depth 0: Connect (root)
        assertEquals(0, vm.backStackDepth)
        vm.rememberFocus("home", 100L)
        assertEquals("100", vm.focusedItemIdAt(0))

        // Navigate deeper through screens using public actions
        vm.openSettings()
        assertEquals(1, vm.backStackDepth)
        vm.rememberFocusedItem("settings-row", depth = 1)
        val key1 = vm.currentSavedStateKey()

        vm.openReportProblem()
        assertEquals(2, vm.backStackDepth)
        vm.rememberFocusedItem("report-submit", depth = 2)

        assertTrue(vm.back())
        assertEquals(1, vm.backStackDepth)
        assertEquals(key1, vm.currentSavedStateKey())
        assertEquals("settings-row", vm.focusedItemIdAt(1))
        assertNull(vm.focusedItemIdAt(2), "popped depth focus entry must be cleared")
        assertTrue(vm.stateKeysToRemove.value.any { it.startsWith("d2:") })
        vm.acknowledgeRemovedStateKeys(vm.stateKeysToRemove.value)
        assertTrue(vm.stateKeysToRemove.value.isEmpty())

        // Back to root restores depth 0 focus entry
        assertTrue(vm.back())
        assertEquals(0, vm.backStackDepth)
        assertEquals("100", vm.focusedItemIdAt(0))

        // Bounded cache never exceeds MAX_SAVED_STATE_KEYS (5)
        repeat(7) { step ->
            vm.openPage(object : com.ks.streamflix.client.plugin.PluginPage {
                override fun onBack() = false
                override fun onOpen(vm: AppViewModel) = Unit
                @Composable override fun Content(vm: AppViewModel, state: com.ks.streamflix.client.ui.UiState) = Unit
            })
            assertTrue(vm.retainedSavedStateKeys().size <= AppViewModel.MAX_SAVED_STATE_KEYS, "step $step exceeded max keys")
        }
        assertTrue(vm.stateKeysToRemove.value.isNotEmpty(), "evicted keys must be queued for removeState")
        assertEquals(Screen.Page::class, vm.state.value.screen::class)
    }
}
