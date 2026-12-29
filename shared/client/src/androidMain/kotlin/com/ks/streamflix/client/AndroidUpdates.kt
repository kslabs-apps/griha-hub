package com.ks.streamflix.client

import android.content.Context
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdatePlatform
import com.ks.utility.appupdate.ui.AndroidUpdateInstall
import com.ks.utility.appupdate.ui.HttpsUpdates
import com.ks.utility.appupdate.ui.SharedAppUpdates

/** Bundles ks-core's [SharedAppUpdates] with its [AndroidUpdateInstall] so `MainActivity` can attach itself. */
class AndroidUpdater(val updates: SharedAppUpdates, val install: AndroidUpdateInstall)

/** Creates ks-core's shared updater for Android phone or Google TV. */
fun androidUpdater(
    context: Context,
    settings: SettingsStore,
    version: String,
    platform: UpdatePlatform = UpdatePlatform.ANDROID,
    isBusy: () -> Boolean = { false },
): AndroidUpdater {
    val repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO))
    val engine = UpdateEngine(
        repo = repo,
        app = GRIHA_HUB_MANIFEST_APP,
        part = "client",
        platform = platform,
        currentVersion = version,
        store = SettingsUpdateStore(settings),
        http = HttpsUpdates(),
    )
    val install = AndroidUpdateInstall(context)
    return AndroidUpdater(SharedAppUpdates(engine, install, isBusy = isBusy), install)
}
