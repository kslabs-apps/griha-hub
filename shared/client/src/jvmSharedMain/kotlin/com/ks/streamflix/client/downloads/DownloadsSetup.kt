package com.ks.streamflix.client.downloads

import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.utility.file.crypto.KeyWrapper
import java.nio.file.Path
import java.util.concurrent.ConcurrentHashMap

/** The server and profile in use, from the app's own settings; null without a paired server. */
internal fun viewerOf(settings: SettingsStore): DownloadViewer? {
    val server = settings.getString(SettingKeys.SERVER_ID) ?: return null
    // With several servers, each keeps its name under its own key.
    val name = settings.getString("servers.current")?.let { settings.getString("server.$it.name") }
        ?: settings.getString(SettingKeys.SERVER_NAME).orEmpty()
    return DownloadViewer(server, name, settings.getString(SettingKeys.PROFILE)?.toLongOrNull() ?: 0)
}

/** One manager per folder and process: an activity made again finds the downloads that are running. */
private val managers = ConcurrentHashMap<Path, DownloadManager>()

/**
 * The downloads plugin of a phone or desktop app, keeping its files in [folder] (the app's private
 * storage). [wrapper] wraps the download keys with a key from the OS's secure store. Nothing of it
 * runs until a download, a records file or a server with the feature calls for it.
 */
fun downloadsPlugin(
    folder: Path,
    settings: SettingsStore,
    wrapper: () -> KeyWrapper,
    source: () -> DownloadSource = { HttpDownloadSource() },
): DownloadsPlugin = DownloadsPlugin(
    exists = { DownloadManager.exists(folder) },
    engine = { managers.getOrPut(folder.toAbsolutePath()) { DownloadManager(folder, wrapper, source(), viewer = { viewerOf(settings) }) } },
)
