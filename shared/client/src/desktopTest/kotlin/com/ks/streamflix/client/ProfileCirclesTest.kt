package com.ks.streamflix.client

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ks.streamflix.api.Profile
import com.ks.streamflix.client.ui.AppViewModel
import com.ks.streamflix.client.ui.LocalAppLanguage
import com.ks.streamflix.client.ui.ProfileEditRequest
import com.ks.streamflix.client.ui.ProfilesScreen
import com.ks.streamflix.client.ui.StreamflixTheme
import com.ks.streamflix.client.ui.UiState
import com.ks.streamflix.client.ui.pickerSizes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** "Who's watching?" as circles: the sizes per screen, the remote, the Add circle and the Sanskrit name (specs/viewing-profiles.md). */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
class ProfileCirclesTest {
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val apps = TestApps()
    @BeforeTest fun setUp() = Dispatchers.setMain(main)
    @AfterTest fun tearDown() = apps.release(main)

    private val owner = Profile(1, "Ravi", pin = true, owner = true, displayNames = mapOf("hi" to "रवि", "sa" to "रविः"))
    private val kid = Profile(2, "Kiran", kids = true)
    private val guest = Profile(3, "Guest")

    private fun ComposeUiTest.picker(vm: AppViewModel, state: UiState, language: String = "en", isTv: Boolean = true) {
        setContent {
            CompositionLocalProvider(LocalAppLanguage provides language) {
                ProvideLanguage(language) { StreamflixTheme(isTv = isTv) { ProfilesScreen(vm, state) } }
            }
        }
        waitForIdle()
    }

    private fun near(expected: Dp, actual: Dp) = assertTrue((actual - expected).value in -1f..1f, "expected $expected, was $actual")

    @Test fun theSizesFollowTheScreen() {
        // A 1080p TV is 960×540 dp at density 2; inside the overscan margins 864 dp are left: 85 dp = 170 px, 100 dp = 200 px.
        pickerSizes(864.dp, true).let { near(85.dp, it.avatar); near(100.dp, it.selected) }
        pickerSizes(1248.dp, false).let { near(140.dp, it.avatar); near(160.dp, it.selected) }
        pickerSizes(379.dp, false).let { near(96.dp, it.avatar); near(108.dp, it.selected); assertEquals(3, it.perRow) }
        // The narrowest phones still take three in a row.
        pickerSizes(328.dp, false).let { assertTrue(it.cell * 3 + it.gap * 2 <= 328.dp) }
    }

    @Test fun theRemoteMovesBetweenTheCirclesAndOkOnAddSaysWhereProfilesAreManaged() = runDesktopComposeUiTest(960, 540) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        picker(vm, UiState(profiles = listOf(owner, kid, guest), activeProfile = owner))
        onNodeWithTag("profile-1").assertIsFocused().assertIsSelected().performKeyInput { pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag("profile-2").assertIsFocused().assertIsSelected()
        onNodeWithTag("profile-1").assertIsNotSelected()
        onNodeWithTag("profile-2").performKeyInput { pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) }
        waitForIdle()
        onNodeWithTag("profileAdd").assertIsFocused().assertIsSelected().performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
        onNodeWithTag("manageProfilesOk").assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        waitForIdle()
        onAllNodesWithTag("manageProfilesOk").assertCountEquals(0)
        onNodeWithTag("profileAdd").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        waitForIdle()
        onNodeWithTag("profile-3").assertIsFocused()
    }

    @Test fun onlyTheOwnerHasTheAddCircle() = runDesktopComposeUiTest(960, 540) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        picker(vm, UiState(profiles = listOf(owner, kid), activeProfile = kid))
        onAllNodesWithTag("profileAdd").assertCountEquals(0)
    }

    @Test fun aPhoneShowsThreeInARow() = runDesktopComposeUiTest(411, 891) {
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        picker(vm, UiState(profiles = listOf(owner, kid, guest, Profile(4, "Asha")), activeProfile = owner), isTv = false)
        val tops = (1..4).map { onNodeWithTag("profile-$it").getBoundsInRoot().top }
        assertEquals(tops[0], tops[2])
        assertTrue(tops[3] > tops[0])
    }

    @Test fun theSanskritNameIsASecondLineAndOthersIgnoreIt() = runDesktopComposeUiTest(960, 540) {
        val vm = apps.keep(AppViewModel(TvHost(), emptyList()))
        picker(vm, UiState(profiles = listOf(owner, kid)), "hi")
        onNodeWithText("रवि", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("रविः", useUnmergedTree = true).assertIsDisplayed()
        onNodeWithText("मालिक · PIN", useUnmergedTree = true).assertIsDisplayed()
        // It is not the shown name in any app language there is.
        assertEquals("Ravi", owner.shownName("en"))
        assertEquals("रवि", owner.shownName("hi"))
    }

    // An older app shows a name by its own language (English or Hindi), never "sa", and reads nothing new on the wire.
    @Test fun anOlderClientIgnoresTheSanskritName() {
        val sent = Json { ignoreUnknownKeys = true }.decodeFromString(
            Profile.serializer(), """{"id":1,"name":"Ravi","displayNames":{"sa":"रविः"},"somethingNewer":true}""",
        )
        assertEquals("Ravi", sent.shownName("en"))
        assertEquals("Ravi", sent.shownName("hi"))
    }

    @Test fun editProfilesShowsServerOnlyNoticeWhenReadOnlyAndSavesWhenCallbackProvided() = runDesktopComposeUiTest(1280, 800) {
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        picker(vm, UiState(profiles = listOf(owner, kid, guest), activeProfile = owner), isTv = false)
        onNodeWithTag("profileEdit").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag("editProfileServerOnly").assertIsDisplayed()
        onNodeWithTag("editProfileClose").performClick()
        waitForIdle()
        onAllNodesWithTag("editProfileServerOnly").assertCountEquals(0)

        var saved: ProfileEditRequest? = null
        val noPinOwner = owner.copy(pin = false)
        setContent {
            CompositionLocalProvider(LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false) {
                        ProfilesScreen(
                            vm,
                            UiState(profiles = listOf(noPinOwner, kid, guest), activeProfile = noPinOwner),
                            onSaveProfile = { req ->
                                saved = req
                                Result.success(Unit)
                            },
                        )
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("profileEdit").performClick()
        waitForIdle()
        onNodeWithTag("editProfileChip-2").performClick()
        waitForIdle()
        onNodeWithTag("avatarPreset-teal").performClick()
        onNodeWithTag("editProfileName").performTextClearance()
        onNodeWithTag("editProfileName").performTextInput("Kiran S")
        onNodeWithTag("editProfileHindiName").performTextInput("किरण")
        onNodeWithTag("editProfileSave").performClick()
        waitForIdle()
        assertEquals(ProfileEditRequest(2L, "Kiran S", mapOf("hi" to "किरण", "sa" to ""), "preset:teal"), saved)
    }

    @Test fun editProfileDialogSubmitsOwnerPinAndPhotoAndShowsErrorFeedback() = runDesktopComposeUiTest(1280, 800) {
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        val pinOwner = owner.copy(pin = true)
        val photoBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        var attempts = 0
        var lastSaved: ProfileEditRequest? = null
        setContent {
            CompositionLocalProvider(LocalAppLanguage provides "en") {
                ProvideLanguage("en") {
                    StreamflixTheme(isTv = false) {
                        ProfilesScreen(
                            vm,
                            UiState(profiles = listOf(pinOwner, kid), activeProfile = pinOwner),
                            onSaveProfile = { req ->
                                attempts++
                                lastSaved = req
                                if (attempts == 1) Result.failure(Exception("profiles.error.wrongPin")) else Result.success(Unit)
                            },
                            onPickPhoto = { photoBytes },
                        )
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("profileEdit").performClick()
        waitForIdle()
        onNodeWithTag("editProfileOwnerPin").assertIsDisplayed()
        onNodeWithTag("editProfileChoosePhoto").assertIsDisplayed().performClick()
        waitForIdle()
        onNodeWithTag("editProfilePhotoSelected").assertIsDisplayed()
        onNodeWithTag("editProfileChip-2").performClick()
        waitForIdle()
        // Pick photo again on the newly selected profile chip.
        onNodeWithTag("editProfileChoosePhoto").performClick()
        waitForIdle()
        onNodeWithTag("editProfilePhotoSelected").assertIsDisplayed()
        onNodeWithTag("editProfileOwnerPin").performTextInput("9999")
        onNodeWithTag("editProfileSave").performClick()
        waitForIdle()
        assertEquals(1, attempts)
        // Dialog stays open after server error.
        onNodeWithTag("editProfileSave").assertIsDisplayed()

        onNodeWithTag("editProfileOwnerPin").performTextClearance()
        onNodeWithTag("editProfileOwnerPin").performTextInput("2468")
        onNodeWithTag("editProfileSave").performClick()
        waitForIdle()
        assertEquals(2, attempts)
        assertEquals(
            ProfileEditRequest(
                profileId = 2L,
                name = kid.name,
                displayNames = mapOf("hi" to "", "sa" to ""),
                avatar = null,
                ownerPin = "2468",
                avatarBytes = photoBytes,
            ),
            lastSaved,
        )
    }

    @Test fun fiveProfilesFitSideBySideOnDesktopWithoutOverlap() = runDesktopComposeUiTest(1280, 800) {
        val vm = apps.keep(AppViewModel(LocalNetworkHost(), emptyList()))
        val five = listOf(
            owner,
            kid,
            guest,
            Profile(4, "Asha", avatar = "preset:emerald"),
            Profile(5, "Dev", avatar = "preset:rose"),
        )
        picker(vm, UiState(profiles = five, activeProfile = owner), isTv = false)
        val boxes = (1..5).map { onNodeWithTag("profile-$it").assertIsDisplayed().getBoundsInRoot() }
        for (i in 0 until boxes.lastIndex) {
            assertTrue(boxes[i + 1].left >= boxes[i].right, "cards ${i + 1} and ${i + 2} should not overlap: ${boxes[i]} vs ${boxes[i + 1]}")
        }
        assertTrue(boxes.all { it.top == boxes[0].top }, "all 5 cards fit on one desktop row: $boxes")
    }
}
