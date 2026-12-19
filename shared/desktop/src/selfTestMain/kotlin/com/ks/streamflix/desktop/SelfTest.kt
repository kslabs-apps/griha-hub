package com.ks.streamflix.desktop

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.WindowExceptionHandler
import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemKind
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.client.DesktopSystem
import com.ks.streamflix.client.PairingKeys
import com.ks.streamflix.client.PinPairing
import com.ks.streamflix.client.UrlConnectionTransport
import com.ks.streamflix.client.net.ApiException
import com.ks.streamflix.client.net.StreamflixClient
import com.ks.streamflix.client.pinnedTransport
import com.ks.streamflix.client.plugin.ClientPlugin
import com.ks.streamflix.client.readServerKey
import com.ks.streamflix.client.resources.Res
import com.ks.streamflix.client.resources.client_desktop_tray_open
import com.ks.streamflix.client.resources.client_desktop_server_open
import com.ks.streamflix.client.resources.client_desktop_tray_quit
import com.ks.streamflix.client.resources.client_home_my_media
import com.ks.streamflix.client.resources.client_item_open_file
import com.ks.streamflix.client.resources.client_item_play
import com.ks.streamflix.client.resources.common_settings
import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.server.DevSeed
import com.ks.streamflix.server.SeedLibrary
import com.ks.streamflix.server.SeedUser
import com.ks.streamflix.server.ServerConfig
import com.ks.streamflix.server.ServerMain
import com.ks.streamflix.server.ServerPorts
import com.ks.streamflix.server.StreamflixServer
import com.ks.streamflix.server.domain.Passwords
import com.ks.streamflix.server.domain.localAddresses
import com.ks.streamflix.server.plugin.ServerPlugin
import com.ks.utility.selftest.LayoutAudit
import com.ks.utility.selftest.SelfTestEnvironment
import com.ks.utility.selftest.SelfTestResult
import com.ks.utility.selftest.SelfTestSandbox
import kotlinx.coroutines.runBlocking
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import java.awt.MenuItem
import java.awt.SystemTray
import java.awt.event.ActionEvent
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlin.system.exitProcess

/**
 * The built-in self-test (specs/self-test.md), compiled into a DEV build only and started by `KS_SELFTEST=1`: the real server,
 * window and tray item on a temporary folder, a generated library and free ports of this computer's loopback address. It never
 * returns: the program ends with 0 (PASS) or 1 (FAIL). False: this is an ordinary start.
 */
internal fun selfTest(serverPlugins: () -> List<ServerPlugin>, clientPlugins: List<ClientPlugin>): Boolean {
    val env = SelfTestEnvironment.read(defaultTimeoutSeconds = 240) ?: return false
    // Before anything of AWT starts: no Dock icon and no app menu, so macOS never brings the app to the front.
    System.setProperty("apple.awt.UIElement", "true")
    exitProcess(SelfTest(env, serverPlugins, clientPlugins).run())
}

private const val HOST = "127.0.0.1"
private const val FILM = "First Film"
private const val OTHER_FILM = "Second Film"
private const val SERIES = "Some Series"
private const val DOCUMENT = "Budget"
private const val CELL = "Groceries"
private const val SERVER_NAME = "Selftest"
private const val OWNER = "Asha"
private const val VIEWER = "Ravi"
private const val DEVICE = "Test phone"

/** The item of the old database that must keep its ID, and the library's. */
private const val OLD_ITEM = 41L
private const val OLD_LIBRARY = 7L

/** Words that are the same in Hindi: names, what the test made, and file types. */
private val SAME_IN_HINDI = listOf(
    "Griha Hub Server", "Griha Hub Client", "Griha Hub", "English", SERVER_NAME, OWNER, VIEWER, FILM, OTHER_FILM, SERIES, DOCUMENT, "Films", "localhost", "http", "S1", "E1", "MKV", "CSV", "MB", "KB", "dev",
)

private class SelfTest(private val env: SelfTestEnvironment, private val serverPlugins: () -> List<ServerPlugin>, private val clientPlugins: List<ClientPlugin>) {
    private val version = ServerConfig(Path.of("unused")).version
    private val result = SelfTestResult("ks-streamflix", SelfTestResult.platform(), version)
    private val out = env.out?.let(::File)
    private val written = AtomicBoolean(false)
    private val sandbox = SelfTestSandbox.create("ks-selftest-streamflix-")
    private val media = sandbox.resolve("media")
    private val data = sandbox.resolve("data")
    private val ownerPassword = Passwords.newToken()
    private val viewerPassword = Passwords.newToken()
    private val pin = "%04d".format(Random.nextInt(10_000))
    private val wrongPin = "%04d".format((pin.toInt() + 1) % 10_000)
    private lateinit var film: ByteArray

    @Volatile private var current = "start"
    @Volatile private var failure: Throwable? = null
    @Volatile private var shot: String? = null
    @Volatile private var driver: WindowDriver? = null
    /**
     * The first error in the window's own code, which Compose would show in a dialog, or in its drawing loop. That loop ends with
     * the error and the window stands still, so the step that follows only says what it did not find.
     */
    @Volatile private var windowError: Throwable? = null

    private fun windowFailed(e: Throwable) {
        if (windowError != null) return
        windowError = e
        // In full, first line and causes included, before anything else is written: the runner shows only the last lines.
        val text = "window error in $current:\n${e.stackTraceToString()}"
        System.err.println(text)
        runCatching { env.shots?.let { File(it, "window-error.txt").apply { parentFile.mkdirs() }.writeText(text) } }
    }

    private fun step(id: String, block: () -> Unit) {
        current = id
        result.progress(id)
        block()
        windowError?.let { throw IllegalStateException("the window failed: $it", it) }
        result.step(id)
    }

    fun run(): Int {
        Thread.setDefaultUncaughtExceptionHandler { _, e -> windowFailed(e) }
        thread(name = "selftest-watchdog", isDaemon = true) {
            Thread.sleep(env.timeoutMillis)
            if (!written.compareAndSet(false, true)) return@thread
            runCatching { takeShot() }
            runCatching { sandbox.close() }
            result.fail(current, "not finished within ${env.timeoutMillis / 1000} s", out, shot)
            Runtime.getRuntime().halt(1)
        }
        try {
            testAll()
        } catch (e: Throwable) {
            failure = failure ?: e
        }
        windowError?.let { e -> if (failure?.cause !== e) failure = IllegalStateException("the window failed: $e", e).apply { failure?.let(::addSuppressed) } }
        try {
            sandbox.close()
        } catch (e: IOException) {
            if (failure == null) { current = "cleanup"; failure = e }
        }
        if (!written.compareAndSet(false, true)) Thread.sleep(Long.MAX_VALUE) // the watchdog ends the program
        val failed = failure
        if (failed == null) result.pass(out) else {
            failed.printStackTrace()
            result.fail(current, failed.message ?: failed.toString(), out, shot)
        }
        return if (failed == null) 0 else 1
    }

    private fun takeShot() {
        val folder = env.shots ?: return
        val file = File(folder, "failure.png")
        if (driver?.save(file) == true) shot = file.path
    }

    private fun testAll() {
        makeMedia()
        makeOldData()
        val device = runWindow()
        restart(device)
    }

    // ---- What the test is made of ----------------------------------------------------------------

    private fun makeMedia() {
        film = Random.nextBytes(300_000)
        write("films/$FILM (2001).mkv", film)
        write("films/$OTHER_FILM (2002).mkv", Random.nextBytes(20_000))
        write("series/$SERIES/Season 1/$SERIES S01E01.mkv", Random.nextBytes(20_000))
        write("documents/$DOCUMENT.csv", "What,Amount\n$CELL,120\nRent,900\n".toByteArray())
    }

    private fun write(name: String, bytes: ByteArray) {
        val file = media.resolve(name)
        Files.createDirectories(file.parent)
        Files.write(file, bytes)
    }

    /** The data folder of the first release: its database (schema 1) with an owner, a library and a film. */
    private fun makeOldData() {
        Files.createDirectories(data)
        val database = data.resolve("streamflix.db")
        checkNotNull(javaClass.getResourceAsStream("/selftest/1.db")) { "the old database is not in this build" }.use { Files.copy(it, database) }
        val file = media.resolve("films/$FILM (2001).mkv")
        DriverManager.getConnection("jdbc:sqlite:$database").use { db ->
            fun insert(sql: String, vararg values: Any?) = db.prepareStatement(sql).use { s ->
                values.forEachIndexed { i, v -> s.setObject(i + 1, v) }
                s.executeUpdate()
            }
            insert("INSERT INTO user(id, name, password_hash, is_owner, created_at) VALUES (1, ?, ?, 1, 1)", OWNER, Passwords.hash(ownerPassword))
            insert("INSERT INTO library(id, name, kind, created_at) VALUES (?, 'Films', 'MOVIES', 1)", OLD_LIBRARY)
            insert("INSERT INTO library_folder(library_id, path) VALUES (?, ?)", OLD_LIBRARY, media.resolve("films").toString())
            insert(
                "INSERT INTO item(id, library_id, path, size, modified, kind, title, year, added_at) VALUES (?, ?, ?, ?, ?, 'MOVIE', ?, 2001, 1)",
                OLD_ITEM, OLD_LIBRARY, file.toString(), film.size, Files.getLastModifiedTime(file).toMillis(), FILM,
            )
            db.createStatement().use { it.execute("PRAGMA user_version = 1") }
        }
    }

    /** Free ports of the loopback address; keys in files of the sandbox, never in the system's secure store. */
    private fun config() = ServerConfig(dataDir = data, port = 0, localPort = 0, host = HOST, name = SERVER_NAME, version = version, dev = true)

    /** This app's plugins but the answer to the home network's broadcasts, the one thing that listens there. */
    private fun plugins() = serverPlugins().filter { it.id != "discovery" }

    /** Nothing of the owner's system is read or changed: no start at login, no staying awake, no firewall. */
    private object NoSystem : DesktopSystem {
        override val canStartAtLogin = false
        override fun isStartAtLogin() = false
        override fun setStartAtLogin(on: Boolean) = Unit
        override fun keepAwake(on: Boolean) = Unit
    }

    // ---- The app, from its start to Quit ---------------------------------------------------------

    /** The device that paired: what it needs to come back after the restart. */
    private class Paired(val serverId: String, val credential: String, val items: List<Item>)

    @OptIn(ExperimentalComposeUiApi::class)
    private fun runWindow(): Paired {
        val seed = DevSeed(
            owner = SeedUser(OWNER, ownerPassword), viewer = SeedUser(VIEWER, viewerPassword), pin = pin,
            libraries = listOf(
                SeedLibrary("Films", "movies", listOf(media.resolve("films").toString())),
                SeedLibrary("Series", "shows", listOf(media.resolve("series").toString())),
                SeedLibrary("Documents", "documents", listOf(media.resolve("documents").toString())),
            ),
        )
        // The window's settings as a version before 1.5 left them: the address then was the home-network port.
        val settings = MemorySettings().apply {
            putString(SettingKeys.SERVER, "http://localhost:${ServerConfig.DEFAULT_PORT}")
            putString(SettingKeys.TOKEN, "old")
            putString(SettingKeys.LANGUAGE, "en")
            putString(SettingKeys.THEME, "light")
            // No notification on the owner's screen when the window closes.
            putString(TRAY_HINT_SHOWN, "true")
        }
        var paired: Paired? = null
        var ports: ServerPorts? = null
        current = "app.start"
        runDesktop(
            ServerMain.Options(config(), emptyList(), headless = false, seed = seed), plugins(), clientPlugins, NoSystem,
            background = false, prefs = settings, attended = false, log = { System.err.println(it) },
        ) { app ->
            app.window.exceptionHandler = WindowExceptionHandler { e -> windowFailed(e) }
            app.window.toBack()
            ports = app.ports
            // A new language makes a new window: the test goes on in it.
            driver?.let { it.window = app.window; return@runDesktop }
            val window = WindowDriver(app.window).also { driver = it }
            thread(name = "selftest") {
                try {
                    paired = server(app)
                    screens(app, window)
                    tray(app, window)
                } catch (e: Throwable) {
                    failure = e
                    runCatching { takeShot() }
                    // The app's own Quit, so the window thread goes on to the result; where that fails, the watchdog ends the run.
                    onWindowThread { quitItem()?.let(::choose) }
                }
            }
        }
        failure?.let { throw it }
        // The app has ended: nothing of it listens any more.
        val was = checkNotNull(ports)
        check(!answers(HOST, was.local) && !answers(HOST, was.network)) { "the server still listens after Quit" }
        result.step("tray.quit")
        return checkNotNull(paired)
    }

    private fun answers(host: String, port: Int): Boolean = try {
        Socket().use { it.connect(InetSocketAddress(host, port), 2_000) }
        true
    } catch (_: IOException) {
        false
    }

    /** The server as a phone and a browser on this computer use it. */
    private fun server(app: OpenDesktop): Paired {
        val server = app.server
        val local = StreamflixClient(UrlConnectionTransport(), "http://$HOST:${app.ports.local}")
        val address = "https://$HOST:${app.ports.network}"
        step("app.start") {
            check(app.ports.local != ServerConfig.DEFAULT_PORT + 1 && app.ports.network != ServerConfig.DEFAULT_PORT) { "not free ports: ${app.ports}" }
            val info = runBlocking { local.info() }
            check(info.name == SERVER_NAME && info.dev && !info.setupNeeded) { "the server says $info" }
        }
        step("server.loopback-only") {
            for (host in localAddresses()) for (port in listOf(app.ports.local, app.ports.network)) check(!answers(host, port)) { "port $port answers on the home network" }
        }
        step("u4.upgrade") {
            val old = runBlocking { server.libraries.library(OLD_LIBRARY) }
            check(old.name == "Films" && old.displayName == "Films" && old.kind == LibraryKind.MOVIES) { "the library of the first release became $old" }
            check(runBlocking { server.libraries.item(OLD_ITEM) }.title == FILM) { "the film of the first release is gone" }
            check(runBlocking { local.signIn(OWNER, ownerPassword) }.user.owner) { "the owner of the first release is not the owner" }
        }
        step("library.scan") {
            runBlocking { for (library in server.libraries.libraries()) server.libraries.scan(library.id) }
            val kinds = runBlocking { server.libraries.libraries().associate { it.kind to server.libraries.items(it.id) } }
            val films = kinds[LibraryKind.MOVIES].orEmpty()
            check(films.map { it.title }.sorted() == listOf(FILM, OTHER_FILM)) { "films: $films" }
            check(films.single { it.title == FILM }.id == OLD_ITEM) { "the film of the first release has a new ID" }
            check(kinds[LibraryKind.SHOWS].orEmpty().single().let { it.series == SERIES && it.season == 1 && it.episode == 1 }) { "series: ${kinds[LibraryKind.SHOWS]}" }
            check(kinds[LibraryKind.DOCUMENTS].orEmpty().single().title == DOCUMENT) { "documents: ${kinds[LibraryKind.DOCUMENTS]}" }
        }
        step("sign-in.wrong-password") { refused("auth.error.wrong", "a wrong password") { local.signIn(VIEWER, viewerPassword + "x") } }
        step("sign-in") {
            val session = runBlocking { local.signIn(VIEWER, viewerPassword) }
            check(session.user.name == VIEWER && !session.user.owner) { "signed in as ${session.user}" }
            runBlocking { local.signOut() }
        }

        val keys = object : PairingKeys {
            var seen: String? = null
            var pinned: String? = null
            override fun pin(serverId: String) { pinned = serverId }
            override fun trustOnly(serverId: String?) { pinned = serverId }
            override fun beginPairing(host: String, port: Int) { seen = readServerKey(host, port) }
            override fun seenDuringPairing() = seen
            override fun endPairing() = Unit
        }
        val pairing = PinPairing(DEVICE, keys)
        fun pair(pin: String) = runBlocking {
            pairing.begin(address)
            pairing.pair(StreamflixClient(pinnedTransport(checkNotNull(keys.seen) { "the server showed no key" }), address), pin, DEVICE)
        }
        step("pair.wrong-pin") {
            refused("pair.error.wrongPin", "a wrong PIN") { pair(wrongPin) }
            check(keys.pinned == null && runBlocking { server.auth.devices() }.isEmpty()) { "a wrong PIN left a device behind" }
        }
        lateinit var credential: String
        step("pair") {
            val done = pair(pin)
            check(done.serverId == server.identity.id && keys.pinned == server.identity.id) { "paired with another key" }
            check(runBlocking { server.auth.devices() }.single().name == DEVICE) { "the device is not listed" }
            credential = done.credential
        }
        val device = device(address, server.identity.id, credential)
        lateinit var items: List<Item>
        step("library.browse") {
            items = runBlocking { device.libraries().flatMap { library -> check(library.folders.isEmpty()) { "a device sees the server's folders" }; device.items(library.id) } }
            check(items.map { it.kind }.toSet() == setOf(ItemKind.MOVIE, ItemKind.EPISODE, ItemKind.DOCUMENT) && items.size == 4) { "the device sees $items" }
        }
        step("stream.range") {
            val path = address + ApiV1.stream(OLD_ITEM)
            val from = 1_000
            val to = 70_000
            val part = runBlocking { device.transport.request("GET", path, device.authHeaders + ("Range" to "bytes=$from-$to"), null) }
            check(part.status == 206 && part.bytes.contentEquals(film.copyOfRange(from, to + 1))) { "bytes $from-$to: status ${part.status}, ${part.bytes.size} bytes" }
            val stranger = runBlocking { device.transport.request("GET", path, mapOf("Range" to "bytes=0-9"), null) }
            check(stranger.status == 401) { "without a credential: status ${stranger.status}" }
            runBlocking { device.saveProgress(OLD_ITEM, 61_000, 5_400_000) }
        }
        return Paired(server.identity.id, credential, items)
    }

    /** The paired device's client, with its viewing profile chosen where the server has them. */
    private fun device(address: String, serverId: String, credential: String) = StreamflixClient(pinnedTransport(serverId), address, credential).also { c ->
        runBlocking { c.profiles()?.profiles?.single { it.name == VIEWER }?.let { c.selectProfile(it.id, null) } }
    }

    private fun refused(code: String, what: String, block: suspend () -> Unit) {
        val error = runBlocking { runCatching { block() }.exceptionOrNull() }
        check(error is ApiException && code in error.code) { "$what was not refused with $code: $error" }
    }

    // ---- The window ------------------------------------------------------------------------------

    private fun text(resource: StringResource) = runBlocking { getString(resource) }

    private fun screens(app: OpenDesktop, window: WindowDriver) {
        step("window.home") {
            window.waitForText(text(Res.string.client_home_my_media))
            window.waitForText("Films")
            check(app.vm.client?.server == "http://localhost:${app.ports.local}") { "the window uses ${app.vm.client?.server}, not its own server" }
            check(!window.hasFocus) { "the window took the focus" }
        }
        step("window.film") {
            window.press(FILM)
            window.waitForText(text(Res.string.client_item_play))
            check(window.texts().none { OTHER_FILM in it }) { "the page of one film shows ${window.texts()}" }
            onWindowThread { while (app.vm.back()) Unit }
            window.waitForText(OTHER_FILM)
        }
        step("window.document") {
            onWindowThread { app.vm.openItem(runBlocking { app.server.libraries.libraries().first { it.kind == LibraryKind.DOCUMENTS }.let { app.server.libraries.items(it.id) } }.single()) }
            window.press(text(Res.string.client_item_open_file))
            window.waitForTag("sheet")
            window.waitForText(CELL)
            onWindowThread { while (app.vm.back()) Unit }
            window.waitForText(text(Res.string.client_home_my_media))
        }
        step("u2.theme") {
            fun drawn(dark: Boolean) = eventually("a ${if (dark) "dark" else "light"} window") { window.brightness()?.takeIf { if (dark) it < 0.3f else it > 0.7f } }
            drawn(dark = false)
            window.press(text(Res.string.common_settings))
            window.pressTagged("settingTheme")
            window.pressTagged("settingTheme-2")
            drawn(dark = true)
            window.pressTagged("settingTheme")
            window.pressTagged("settingTheme-1")
            drawn(dark = false)
        }
        // The Settings are open, in English; then the same in Hindi.
        step("u3.window") { sizes(app, window) }
        step("u1.language") {
            window.pressTagged("settingLanguage")
            window.pressTagged("settingLanguage-2")
            window.waitForText("सेटिंग्स")
            sizes(app, window) {
                // One letter is the picture of a name.
                val english = LayoutAudit.englishInHindi(window.texts().filter { it.length > 1 }, SAME_IN_HINDI + version)
                check(english.isEmpty()) { "English while Hindi is on: $english" }
            }
            window.pressTagged("settingLanguage")
            window.pressTagged("settingLanguage-1")
            window.waitForText("Settings")
            onWindowThread { while (app.vm.back()) Unit }
        }
    }

    /** Settings, the home screen and a library in a small and a large window; [also] looks at each. Ends in the Settings. */
    private fun sizes(app: OpenDesktop, window: WindowDriver, also: () -> Unit = {}) {
        for ((width, height) in listOf(480 to 560, 1280 to 860)) {
            window.resize(width, height)
            fun look(screen: String) {
                val problems = window.layoutProblems()
                check(problems.isEmpty()) { "$screen at $width x $height: ${problems.take(5)}" }
                val keys = window.texts().filter { Regex("""(client|common|server|pair|users)\.[a-z]\S*""").matches(it) }
                check(keys.isEmpty()) { "texts with no translation: $keys" }
                also()
            }
            look("Settings")
            onWindowThread { while (app.vm.back()) Unit }
            window.waitForText(text(Res.string.client_home_my_media))
            look("Home")
            onWindowThread { app.vm.openLibrary(app.vm.state.value.rows.first { it.library.kind == LibraryKind.MOVIES }.library) }
            window.waitForText(OTHER_FILM)
            look("Films")
            onWindowThread { while (app.vm.back()) Unit; app.vm.openSettings() }
            window.waitForTag("settingLanguage")
        }
    }

    // ---- The tray item ---------------------------------------------------------------------------

    private fun trayItem(label: String): MenuItem? = SystemTray.getSystemTray().trayIcons.firstNotNullOfOrNull { icon ->
        icon.popupMenu?.let { menu -> (0 until menu.itemCount).map(menu::getItem).firstOrNull { it.label == label } }
    }

    private fun quitItem() = trayItem(text(Res.string.client_desktop_tray_quit))

    private fun choose(item: MenuItem) = item.actionListeners.forEach { it.actionPerformed(ActionEvent(item, ActionEvent.ACTION_PERFORMED, item.label)) }

    private fun tray(app: OpenDesktop, window: WindowDriver) {
        val client = StreamflixClient(UrlConnectionTransport(), "http://$HOST:${app.ports.local}")
        step("tray.close-window") {
            window.close()
            eventually("the window closed") { (!window.isShown).takeIf { it } }
            // Longer than an app that ends with its window takes.
            Thread.sleep(1_500)
            check(runBlocking { client.info() }.name == SERVER_NAME) { "the server does not answer with the window closed" }
        }
        step("tray.open-window") {
            val open = if (com.ks.streamflix.api.Trains.A) Res.string.client_desktop_server_open else Res.string.client_desktop_tray_open
            onWindowThread { choose(checkNotNull(trayItem(text(open))) { "the tray menu has no Open" }) }
            eventually("the window opened from the tray") { window.isShown.takeIf { it } }
            onWindowThread { window.window.toBack() }
            check(!window.hasFocus) { "the window took the focus" }
        }
        // Its step is passed once the app has ended ([runWindow]).
        current = "tray.quit"
        result.progress("tray.quit")
        onWindowThread { choose(checkNotNull(quitItem()) { "the tray menu has no Quit" }) }
    }

    // ---- Started again on the same data ----------------------------------------------------------

    private fun restart(paired: Paired) = step("restart.data-kept") {
        StreamflixServer(config(), plugins()).use { server ->
            val ports = server.start()
            check(server.identity.id == paired.serverId) { "the server has a new key" }
            val device = device("https://$HOST:${ports.network}", paired.serverId, paired.credential)
            runBlocking {
                check(device.libraries().flatMap { device.items(it.id) } == paired.items) { "the libraries changed" }
                check(device.progress(OLD_LIBRARY).single().let { it.itemId == OLD_ITEM && it.positionMs == 61_000L }) { "the watch progress is gone" }
            }
        }
    }
}
