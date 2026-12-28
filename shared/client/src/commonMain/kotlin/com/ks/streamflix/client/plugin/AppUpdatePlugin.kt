package com.ks.streamflix.client.plugin

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import com.ks.utility.appupdate.ui.AppUpdates
import com.ks.utility.appupdate.ui.UpdatePopup
import com.ks.utility.appupdate.ui.UpdatesSection

/** Set when Settings was opened via the desktop Help/Tray "Check for updates" menu item (SF-057). */
internal val LocalDevUpdateChecked = compositionLocalOf { false }

/**
 * Plugin `app-update`: renders ks-core's shared [UpdatesSection] in Settings and [UpdatePopup] at
 * the root of the app. [appName] is this app's visible name (client or server).
 */
class AppUpdatePlugin(
    private val updates: AppUpdates,
    private val appName: String = "Griha Hub Client",
    private val onForeground: () -> Unit = {},
    private val onBackground: () -> Unit = {},
    private val onClose: () -> Unit = {},
) : ClientPlugin {
    override val id = "app-update"

    override fun install(context: ClientPluginContext) {
        context.addSettingsSection {
            val checkedFromMenu = LocalDevUpdateChecked.current
            LaunchedEffect(checkedFromMenu) {
                if (checkedFromMenu) updates.checkNow()
            }
            UpdatesSection(updates)
        }
        context.setUpdatePopup { UpdatePopup(updates, appName) }
        context.showsVersion()
        context.addForegroundListener(onForeground)
        context.addBackgroundListener(onBackground)
        context.addCloseListener(onClose)
    }
}
