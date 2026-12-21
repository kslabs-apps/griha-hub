package com.ks.streamflix.client

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import com.ks.streamflix.client.ui.DropDownOption
import com.ks.streamflix.client.ui.SettingDropDown
import com.ks.streamflix.client.ui.SettingRow
import com.ks.streamflix.client.ui.StreamflixTheme
import kotlin.test.Test
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DropDownResizeTest {
    /**
     * The list is still on the screen (it fades out) when the window gets wider and the control moves beside its label.
     * The row used to make its control anew while it was laid out; Compose then measured the list it had just closed
     * ("RootNodeOwner is already disposed") and the window stood still.
     */
    // issue: SF-113
    @Test fun aDropDownOutlivesANewWindowSize() = runDesktopComposeUiTest(width = 1280, height = 800) {
        var width by mutableStateOf(280.dp)
        setContent {
            StreamflixTheme(isTv = false) {
                Box(Modifier.width(width)) {
                    SettingRow("Theme") { SettingDropDown(1, listOf(DropDownOption(1, "Light"), DropDownOption(2, "Dark")), {}, "drop") }
                }
            }
        }
        assertTrue(onNodeWithTag("drop").getBoundsInRoot().top >= onNodeWithText("Theme").getBoundsInRoot().bottom, "narrow: under its label")
        onNodeWithTag("drop").performClick()
        onNodeWithTag("drop-1").assertIsDisplayed()
        width = 900.dp
        onNodeWithTag("drop-1").assertIsDisplayed()
        val (label, control) = onNodeWithText("Theme").getBoundsInRoot() to onNodeWithTag("drop").getBoundsInRoot()
        assertTrue(control.top < label.bottom && control.left >= label.right, "wide: beside its label")
        assertTrue(control.right in 895.dp..901.dp, "at the right edge: $control")
        // Back to narrow while the list closes.
        onNodeWithTag("drop-1").performClick()
        width = 280.dp
        waitForIdle()
        onNodeWithTag("drop-1").assertDoesNotExist()
    }
}
