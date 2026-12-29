package com.ks.streamflix.client

import com.ks.streamflix.client.settings.SettingsStore
import com.ks.utility.appupdate.DesktopInstaller
import com.ks.utility.appupdate.GitHubRepo
import com.ks.utility.appupdate.UpdateEngine
import com.ks.utility.appupdate.UpdatePlatform
import com.ks.utility.appupdate.ui.DesktopUpdateInstall
import com.ks.utility.appupdate.ui.HttpsUpdates
import com.ks.utility.appupdate.ui.SharedAppUpdates
import java.io.File

/**
 * Creates ks-core's [SharedAppUpdates] for either desktop app (macOS or Windows), or null on a
 * system without installers (Linux). [server] selects the manifest part (`server` vs `client`).
 */
fun createDesktopUpdates(
    settings: SettingsStore,
    version: String,
    bundleId: String,
    appName: String,
    folder: String,
    server: Boolean,
    isBusy: () -> Boolean = { false },
    beforeQuit: () -> Unit,
): SharedAppUpdates? {
    val platform = UpdatePlatform.current()?.takeIf { it != UpdatePlatform.ANDROID } ?: return null
    val repo = requireNotNull(GitHubRepo.parse(GRIHA_HUB_REPO))
    val engine = UpdateEngine(
        repo = repo,
        app = GRIHA_HUB_MANIFEST_APP,
        part = if (server) "server" else "client",
        platform = platform,
        currentVersion = version,
        store = SettingsUpdateStore(settings),
        http = HttpsUpdates(),
    )
    val install = DesktopUpdateInstall(
        bundleId = bundleId,
        currentVersion = version,
        dir = File(System.getProperty("java.io.tmpdir"), folder),
        installer = DesktopInstaller(appName = appName, beforeQuit = beforeQuit),
    )
    return SharedAppUpdates(engine, install, isBusy = isBusy)
}

/** The server app's shared updater, or null on a system without installers (Linux). [beforeQuit] stops the server. */
fun desktopUpdater(settings: SettingsStore, version: String, isBusy: () -> Boolean = { false }, beforeQuit: () -> Unit): SharedAppUpdates? {
    val app = DesktopVariant.current
    val bundleId = "com.ks.streamflix" + if (app.dev) ".dev" else ""
    return createDesktopUpdates(
        settings = settings,
        version = version,
        bundleId = bundleId,
        appName = app.displayName,
        folder = "ks-streamflix-update",
        server = true,
        isBusy = isBusy,
        beforeQuit = beforeQuit,
    )
}
