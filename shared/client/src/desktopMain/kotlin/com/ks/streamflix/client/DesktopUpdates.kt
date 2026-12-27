package com.ks.streamflix.client

import com.ks.streamflix.api.Trains
import com.ks.streamflix.client.plugin.OpenedOn
import com.ks.utility.appupdate.DesktopInstaller
import com.ks.utility.appupdate.UpdatePlatform
import java.io.File

/**
 * macOS and Windows: the .dmg or .msi goes to ks-utility's [DesktopInstaller.install], which first
 * checks the release's signature and the file's checksum; an update that fails is refused and nothing
 * is opened. Then the Mac app replaces itself and opens again; on Windows, and on a Mac where that is
 * not possible, the file is marked as downloaded (Gatekeeper, SmartScreen) and opened, and the app
 * quits so it can be replaced. [trust] holds the keys, this app's version and its own macOS bundle ID:
 * an update that is another app is refused.
 */
class DesktopUpdateInstaller(
    private val installer: DesktopInstaller,
    private val trust: DesktopInstaller.Trust,
    private val folder: String,
) : UpdateInstaller {
    /** For [version] of the app [appName] with the macOS [bundleId]; [beforeQuit] stops the server or the player first. */
    constructor(version: String, bundleId: String, appName: String, folder: String, beforeQuit: () -> Unit) :
        this(DesktopInstaller(appName = appName, beforeQuit = beforeQuit), DesktopInstaller.Trust(bundleId, version), folder)

    override fun downloadDir() = File(System.getProperty("java.io.tmpdir"), folder)

    /** Never: `DesktopInstaller.open` checks nothing. */
    override fun open(file: File): OpenedOn = throw UpdateRefused("not checked")

    override fun install(file: File, signed: SignedSums): OpenedOn = try {
        // The person asked for this version, also when it was rolled back before.
        when (val result = installer.install(file, signed.sums, signed.signature, trust, retryFailed = true)) {
            DesktopInstaller.Installation.Installing -> OpenedOn.MacInstalling
            is DesktopInstaller.Installation.Handed -> handedOn(result.how, result.why)
        }
    } catch (e: DesktopInstaller.RefusedException) {
        throw UpdateRefused(e.reason.name)
    }

    /** KU-038: an update that could not be cleared of macOS's quarantine mark says so, with what to do. */
    internal fun handedOn(how: DesktopInstaller.Opened, why: DesktopInstaller.Why) =
        if (why == DesktopInstaller.Why.QUARANTINE_REMAINS) OpenedOn.MacQuarantined else openedOn(how)

    private fun openedOn(how: DesktopInstaller.Opened) = when (how) {
        DesktopInstaller.Opened.MAC -> OpenedOn.Mac
        DesktopInstaller.Opened.WINDOWS -> OpenedOn.Windows
    }
}

/**
 * The release file of one of the two desktop apps (phase 2, train A): the server's is
 * `ks-streamflix-vX.Y.Z-server-macos-arm64.dmg`, the client's `…-vX.Y.Z-macos-arm64.dmg`, and the
 * same for Windows (`-windows-x64.msi`). Each app takes only its own.
 *
 * The files keep the app's first name (specs/names.md), or every desktop app installed before would
 * stop finding updates. SF-072: `ks-homehub-…`, a rename that was planned and not made, is taken too.
 */
fun desktopReleaseFile(platform: UpdatePlatform, server: Boolean): Regex {
    val end = when (platform) {
        UpdatePlatform.MACOS_ARM64 -> "macos-arm64.dmg"
        UpdatePlatform.WINDOWS_X64 -> "windows-x64.msi"
        // Nothing is released for it.
        else -> return Regex("(?!)")
    }
    return Regex("""ks-(?:streamflix|homehub)-v\d+\.\d+\.\d+-""" + (if (server) "server-" else "") + Regex.escape(end))
}

/** The server app's updater, or null on a system without installers (Linux). [beforeQuit] stops the server. */
fun desktopUpdater(settings: com.ks.streamflix.client.settings.SettingsStore, version: String, beforeQuit: () -> Unit): GitHubUpdater? {
    val platform = UpdatePlatform.current()?.takeIf { it != UpdatePlatform.ANDROID } ?: return null
    val app = DesktopVariant.current
    val bundleId = "com.ks.streamflix" + if (app.dev) ".dev" else ""
    return GitHubUpdater(
        GitHubUpdater.REPO, version, platform, settings,
        DesktopUpdateInstaller(version, bundleId, app.displayName, "ks-streamflix-update", beforeQuit),
        file = if (Trains.A) desktopReleaseFile(platform, server = true) else null,
    ).also { it.start() }
}
