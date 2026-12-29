package com.ks.streamflix.plugins.web

import com.ks.streamflix.server.ServerConfig
import com.ks.streamflix.server.StreamflixServer
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.ServerPlugin
import kotlinx.coroutines.runBlocking
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WebPluginTest {
    private val server = StreamflixServer(
        ServerConfig(Files.createTempDirectory("sf-web"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
        listOf(WebPlugin()),
    )
    private val base = "http://127.0.0.1:${server.start().local}"
    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
    private var cookie = ""
    /** The CSRF token from the last page, sent with the next post (specs/plan-phase1-security.md). */
    private var csrf = ""

    /** Keeps the CSRF cookie and the form field from a page. */
    private fun HttpResponse<String>.keepCsrf(): HttpResponse<String> {
        headers().allValues("Set-Cookie").firstOrNull { it.startsWith("sf_csrf=") }?.let { c ->
            val pair = c.substringBefore(';')
            cookie = (cookie.split("; ").filter { it.isNotEmpty() && !it.startsWith("sf_csrf=") } + pair).joinToString("; ")
        }
        Regex("name=csrf value=\"([^\"]+)\"").find(body())?.let { csrf = it.groupValues[1] }
        return this
    }

    private fun get(path: String, lang: String = "en") = http.send(
        HttpRequest.newBuilder(URI("$base$path")).header("Accept-Language", lang)
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }.build(),
        HttpResponse.BodyHandlers.ofString(),
    ).keepCsrf()

    private fun post(path: String, form: Map<String, String>, origin: String? = null, withCsrf: Boolean = true) = http.send(
        HttpRequest.newBuilder(URI("$base$path"))
            .header("Content-Type", "application/x-www-form-urlencoded")
            .apply { if (cookie.isNotEmpty()) header("Cookie", cookie) }
            .apply { origin?.let { header("Origin", it) } }
            .POST(HttpRequest.BodyPublishers.ofString((form + if (withCsrf) mapOf("csrf" to csrf) else emptyMap()).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }))
            .build(),
        HttpResponse.BodyHandlers.ofString(),
    ).keepCsrf()

    private fun HttpResponse<String>.location() = headers().firstValue("Location").orElse("")

    @Test fun onlyADevServersPagesSayDev() = server.use {
        val prod = get("/setup").body()
        assertContains(prod, " · Griha Hub</title>")
        assertContains(prod, ">Griha Hub</a>")
        assertFalse("Griha Hub DEV" in prod)
        StreamflixServer(
            ServerConfig(Files.createTempDirectory("sf-web-dev"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000, dev = true),
            listOf(WebPlugin()),
        ).use { dev ->
            val page = http.send(HttpRequest.newBuilder(URI("http://127.0.0.1:${dev.start().local}/setup")).build(), HttpResponse.BodyHandlers.ofString()).body()
            assertContains(page, " · Griha Hub DEV</title>")
            assertContains(page, ">Griha Hub DEV</a>")
        }
    }

    @Test fun setupAddLibraryBrowseAndWatch() = server.use {
        assertEquals("/setup", get("/").location())
        val setup = get("/setup", lang = "hi-IN,en;q=0.5")
        assertContains(setup.body(), "मालिक का अकाउंट बनाएं", message = "the browser's language is followed")
        assertContains(setup.body(), "<html lang=hi>")

        assertEquals(403, post("/setup", mapOf("name" to "owner", "password" to "secret-pass"), withCsrf = false).statusCode(), "a form without the CSRF token is refused")
        val created = post("/setup", mapOf("name" to "owner", "password" to "secret-pass"))
        assertEquals("/", created.location())
        val setCookie = created.headers().allValues("Set-Cookie").first { it.startsWith("sf_session=") }
        assertTrue("HttpOnly" in setCookie && "SameSite=Strict" in setCookie, setCookie)
        cookie = (cookie.split("; ").filter { it.startsWith("sf_csrf=") } + setCookie.substringBefore(';')).joinToString("; ")
        get("/")

        val media = Files.createDirectory(Files.createTempDirectory("sf-media").resolve("Cinema"))
        Files.write(media.resolve("The Long Road (2019).mp4"), ByteArray(1000))
        assertEquals(403, post("/libraries", mapOf("name" to "x"), origin = "http://evil.example").statusCode(), "posts from other sites are refused")
        val added = post("/libraries", mapOf("name" to "Films <b>", "kind" to "movies", "folder" to media.toString()))
        assertContains(added.body(), "Scan finished: 1 added, 0 updated, 0 removed.")
        assertContains(added.body(), "Films &lt;b&gt;", message = "names are escaped")
        assertFalse("Films <b>" in added.body())

        // The dashboard always shows the six libraries, each with Add folder; one without a folder says it is not used (owner, 2026-12-14).
        for (kind in listOf("movies", "shows", "songs", "musicVideos", "photos", "documents")) {
            assertContains(added.body(), "<li class=card id=\"library-$kind\">", message = "$kind has its own section")
            assertContains(added.body(), "<input type=hidden name=kind value=\"$kind\">")
        }
        assertEquals(6, Regex("""<button>Add folder</button>""").findAll(added.body()).count())
        assertEquals(5, Regex("Not used on this server\\. Add a folder to use it\\.").findAll(added.body()).count(), "only Movies has a folder")
        assertContains(added.body(), "<b class=title>Series</b>", message = "Series is the default name of the shows kind")
        assertFalse("TV Shows" in added.body())
        assertContains(get("/", lang = "hi").body(), "<b class=title>सीरीज़</b>")
        assertContains(get("/", lang = "hi").body(), "इस सर्वर पर इस्तेमाल में नहीं है। इसे इस्तेमाल करने के लिए फ़ोल्डर जोड़ें।")
        // An unknown kind is refused, not made a Movies library.
        assertContains(post("/libraries", mapOf("name" to "x", "kind" to "books", "folder" to media.toString())).body(), "This kind of library does not exist.")
        assertContains(added.body(), "Movies · 1 video", message = "each library card shows its kind and count")
        val mvFolder = Files.createDirectory(Files.createTempDirectory("sf-mv").resolve("MV"))
        Files.write(mvFolder.resolve("Live Concert.mp4"), ByteArray(500))
        val addedMv = post("/libraries", mapOf("name" to "Concerts", "kind" to "musicVideos", "folder" to mvFolder.toString()))
        assertContains(addedMv.body(), "Music Videos · 1 video")
        val mvLibId = Regex("""href="/library/(\d+)">Concerts""").find(addedMv.body())!!.groupValues[1]
        assertContains(get("/library/$mvLibId").body(), """class="posters wide"""", message = "music videos use wide 16:9 cards (G4)")
        val docsFolder = Files.createDirectory(Files.createTempDirectory("sf-docs").resolve("Docs"))
        Files.write(docsFolder.resolve("Manual.pdf"), ByteArray(500))
        val addedDocs = post("/libraries", mapOf("name" to "My Docs", "kind" to "documents", "folder" to docsFolder.toString()))
        assertContains(addedDocs.body(), "Documents &amp; Files · 1 file")
        val docsLibId = Regex("""href="/library/(\d+)">My Docs""").find(addedDocs.body())!!.groupValues[1]
        val docsList = get("/library/$docsLibId").body()
        assertContains(docsList, "Manual")
        val docItemId = Regex("""href="/watch/(\d+)"""").find(docsList)!!.groupValues[1]
        assertContains(get("/watch/$docItemId").body(), "Open or download file")
        assertContains(added.body(), ">Browse</button>")
        // Appearance comes first: Language and Theme, each a drop-down; the header has no language links.
        val body = added.body()
        assertTrue(body.indexOf("id=box-appearance") in 0 until body.indexOf("id=box-server"))
        assertTrue(body.indexOf("id=box-server") < body.indexOf("id=box-devices") && body.indexOf("id=box-devices") < body.indexOf("id=box-libraries"))
        assertContains(body, "<select name=theme aria-label=\"Theme\"><option value=system>System default</option><option value=light>Light</option><option value=dark>Dark</option></select>")
        assertContains(body, "<form method=get action=\"/lang\">")
        assertContains(body, "<option value=\"hi\">हिंदी</option>")
        assertFalse("class=lang" in body || "name=theme value=" in body)
        // Without the backup plugin there is nothing to reset; without an offline plugin no offline link.
        assertFalse("box-backup" in body || "/plugins/backup/clear" in body || "/plugins/offline" in body)
        assertContains(body, "localStorage.getItem('theme')", message = "the choice is read before the page is drawn")
        assertContains(body, ":root[data-theme=dark]{", message = "a chosen Dark does not wait for the system")
        val hindiHome = get("/", lang = "hi").body()
        assertContains(hindiHome, "दिखावट")
        assertContains(hindiHome, "सिस्टम डिफ़ॉल्ट")
        assertContains(hindiHome, "जुड़े हुए डिवाइस")
        val folders = get("/folders?path=" + URLEncoder.encode(media.parent.toString(), Charsets.UTF_8))
        assertEquals(200, folders.statusCode())
        assertContains(folders.body(), "\"name\":\"Cinema\"")
        val library = Regex("""href="/library/(\d+)"""").find(added.body())!!.groupValues[1]
        val list = get("/library/$library")
        assertContains(list.body(), "The Long Road (2019)")
        val item = Regex("""href="/watch/(\d+)"""").find(list.body())!!.groupValues[1]
        val watchPage = get("/watch/$item").body()
        assertContains(watchPage, """data-src="/api/v1/items/$item/stream"""")
        assertContains(watchPage, "/api/v1/plugins/watch-state/items/", message = "browser player syncs progress back to watch-state")
        assertContains(list.body(), "class=posters", message = "movie library renders a frameless poster grid")

        // Pairing PIN page uses lightweight JSON polling instead of meta refresh blinking.
        post("/devices/pair", mapOf("user" to "1"))
        val pinHtml = get("/devices/pin").body()
        assertFalse("http-equiv=refresh" in pinHtml, "pin page must not blink via meta refresh")
        assertContains(pinHtml, "/devices/pin/status")
        val pinStatusOpen = get("/devices/pin/status")
        assertEquals(200, pinStatusOpen.statusCode())
        assertContains(pinStatusOpen.body(), "\"open\":true")
        post("/devices/cancel", emptyMap())
        val pinStatusClosed = get("/devices/pin/status")
        assertEquals(200, pinStatusClosed.statusCode())
        assertEquals("""{"open":false}""", pinStatusClosed.body())

        val hindi = get("/lang?set=hi&back=/library/$library")
        assertEquals("/library/$library", hindi.location())
        cookie += "; " + hindi.headers().allValues("Set-Cookie").first { it.startsWith("sf_lang=") }.substringBefore(';')
        assertContains(get("/", lang = "en").body(), "लाइब्रेरी", message = "the saved choice wins over the browser")
        assertEquals("/", get("/lang?set=hi&back=//evil.example").location(), "no redirect to another site")

        get("/")
        assertEquals("/login", post("/logout", emptyMap()).location())
        cookie = cookie.split("; ").filter { it.startsWith("sf_csrf=") }.joinToString("; ")
        assertEquals("/login", get("/").location())
        assertEquals(403, get("/folders?path=").statusCode(), "folders are listed to the signed-in owner only")
        get("/login")
        assertEquals(401, post("/login", mapOf("name" to "owner", "password" to "nope-nope")).statusCode())
    }

    @Test fun otherPluginsPagesGoIntoTheirBoxesAndResetIsADropDown() {
        val probe = object : ServerPlugin {
            override val id = "probe"
            override fun install(context: PluginContext) {
                context.addAdminPage("backup.title", "/plugins/backup")
                context.addAdminPage("remote.title", "/plugins/remote-access")
                context.addAdminPage("common.save", "/plugins/other")
                context.addDevicePage("common.open", "/plugins/offline/devices/{id}")
            }
        }
        val other = StreamflixServer(
            ServerConfig(Files.createTempDirectory("sf-web"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
            listOf(WebPlugin(), probe),
        )
        other.use {
            val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            val at = "http://127.0.0.1:${other.start().local}"
            val device = runBlocking {
                other.auth.createOwner("owner", "secret-pass")
                other.auth.addDevice(1, "Kitchen <TV>").first
            }
            val session = runBlocking { other.auth.ownerSession() }
            val body = http.send(
                HttpRequest.newBuilder(URI("$at/")).header("Cookie", "sf_session=$session").header("Accept-Language", "en").build(),
                HttpResponse.BodyHandlers.ofString(),
            ).body()
            fun box(id: String) = body.substringAfter("id=box-$id>").substringBefore("</section>")
            assertContains(box("server"), "href=\"/plugins/remote-access\"")
            assertContains(box("backup"), "href=\"/plugins/backup\"")
            assertContains(box("backup"), "<form method=get action=\"/plugins/backup/clear\"><select name=what required")
            for (what in listOf("devices", "profiles", "server")) assertContains(box("backup"), "<option value=$what>")
            assertContains(box("more"), "href=\"/plugins/other\"")
            val devices = box("devices")
            assertContains(devices, "<b>Kitchen &lt;TV&gt;</b>")
            assertContains(devices, "href=\"/plugins/offline/devices/$device\"", message = "a plugin's page about this device")
            assertContains(devices, "action=\"/devices/$device/revoke\"")
            assertTrue(devices.indexOf("/revoke") < devices.indexOf("action=\"/devices/pair\""), "pairing is the last row")
        }
    }

    @Test fun theDashboardTokenOpensTheOwnersSessionOnce() = server.use {
        get("/setup")
        post("/setup", mapOf("name" to "owner", "password" to "secret-pass"))
        cookie = ""
        val link = server.dashboardLink()
        val path = link.substringAfter(base.substringAfter("127.0.0.1")).let { "/admin?" + link.substringAfter("?") }
        val opened = get(path)
        assertEquals("/", opened.location())
        val session = opened.headers().allValues("Set-Cookie").first { it.startsWith("sf_session=") }
        assertTrue("HttpOnly" in session && "SameSite=Strict" in session, session)
        assertEquals(403, get(path).statusCode(), "the token works once")
        assertEquals(403, get("/admin?t=made-up").statusCode())
    }

    @Test fun anEpisodesPageLeadsToTheNextOneOnlyWithTrainA() {
        for (on in listOf(true, false)) {
            val other = StreamflixServer(
                ServerConfig(Files.createTempDirectory("sf-web"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
                listOf(WebPlugin(trainA = on)),
            )
            val at = "http://127.0.0.1:${other.start().local}"
            try {
                val media = Files.createTempDirectory("sf-shows")
                val season = Files.createDirectories(media.resolve("Show/Season 01"))
                listOf(1, 2).forEach { Files.write(season.resolve("Show S01E0$it.mp4"), ByteArray(1000 + it)) }
                val browser = HttpClient.newBuilder().cookieHandler(java.net.CookieManager()).followRedirects(HttpClient.Redirect.NORMAL).build()
                fun send(request: HttpRequest.Builder) = browser.send(request.build(), HttpResponse.BodyHandlers.ofString()).body()
                fun open(path: String) = send(HttpRequest.newBuilder(URI("$at$path")).header("Accept-Language", "en"))
                fun submit(path: String, form: Map<String, String>, token: String) = send(
                    HttpRequest.newBuilder(URI("$at$path")).header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString((form + ("csrf" to token)).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" })),
                )
                fun token(page: String) = Regex("name=csrf value=\"([^\"]+)\"").find(page)!!.groupValues[1]
                val home = submit("/setup", mapOf("name" to "owner", "password" to "secret-pass"), token(open("/setup")))
                val added = submit("/libraries", mapOf("name" to "Shows", "kind" to "shows", "folder" to media.toString()), token(open("/").ifEmpty { home }))
                val library = Regex("""href="/library/(\d+)"""").find(added)!!.groupValues[1]
                val seriesPage = open("/library/$library")
                assertContains(seriesPage, "class=list", message = "series episodes use compact list, not 100 upright posters (G4)")
                assertFalse("class=posters" in seriesPage, "series episodes must not render upright poster grid (G4)")
                val ids = Regex("""href="/watch/(\d+)"""").findAll(seriesPage).map { it.groupValues[1] }.toList()
                assertEquals(2, ids.size)
                val first = open("/watch/${ids[0]}")
                val last = open("/watch/${ids[1]}")
                if (on) {
                    assertContains(first, "const next={id:${ids[1]},")
                    assertContains(first, "Skip intro")
                    assertContains(last, "const next=null,")
                } else {
                    assertFalse("id=guide" in first)
                }
            } finally {
                other.close()
            }
        }
    }

    @Test fun pluginPageHiddenUntilMatchingLibraryExists() {
        val gatePlugin = object : com.ks.streamflix.server.plugin.ServerPlugin {
            override val id = "test-gate"
            override fun install(context: com.ks.streamflix.server.plugin.PluginContext) {
                context.addPage("web.library.kind.photos", "/plugins/photos/timeline") { libs ->
                    libs.any { it.kind == com.ks.streamflix.api.LibraryKind.PHOTOS }
                }
            }
        }
        StreamflixServer(
            ServerConfig(Files.createTempDirectory("sf-web-gate"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
            listOf(WebPlugin(), gatePlugin),
        ).use { gated ->
            val at = "http://127.0.0.1:${gated.start().local}"
            val browser = HttpClient.newBuilder().cookieHandler(java.net.CookieManager()).followRedirects(HttpClient.Redirect.NORMAL).build()
            fun open(path: String) = browser.send(HttpRequest.newBuilder(URI("$at$path")).header("Accept-Language", "en").build(), HttpResponse.BodyHandlers.ofString()).body()
            fun token(page: String) = Regex("name=csrf value=\"([^\"]+)\"").find(page)!!.groupValues[1]
            fun submit(path: String, form: Map<String, String>, t: String) = browser.send(
                HttpRequest.newBuilder(URI("$at$path")).header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString((form + ("csrf" to t)).entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, Charsets.UTF_8)}" }))
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            ).body()

            val home = submit("/setup", mapOf("name" to "owner", "password" to "secret-pass"), token(open("/setup")))
            assertFalse("/plugins/photos/timeline" in home, "timeline link stays hidden when no Photos library exists")

            val showsDir = Files.createTempDirectory("sf-shows-only")
            val afterShows = submit("/libraries", mapOf("name" to "Tv Series", "kind" to "shows", "folder" to showsDir.toString()), token(home))
            assertFalse("/plugins/photos/timeline" in afterShows, "timeline link stays hidden with only a Series library")

            val photosDir = Files.createTempDirectory("sf-photos")
            val afterPhotos = submit("/libraries", mapOf("name" to "Photos", "kind" to "photos", "folder" to photosDir.toString()), token(afterShows))
            assertContains(afterPhotos, "/plugins/photos/timeline", message = "timeline link appears once a Photos library exists")
        }
    }

    // Spec 57 G1, G2 & I2: real behavioural execution of playerScript in Node.js verifying:
    // (1) open half-seen film + leave at once keeps saved position
    // (2) open watched film + leave at once keeps watched tick
    // (3) resume at saved position + play 20 s saves new position
    // (4a) converted stream.mp4 (true-timestamp browser like Chromium -output_ts_offset, v.duration = Infinity)
    //      opens ?at=120, starts at currentTime = 120, plays 20 s -> saves 140000 ms (not 260000!)
    // (4b) converted stream.mp4 (zero-based browser like Firefox, v.duration = Infinity)
    //      opens ?at=120, starts at currentTime = 0, plays 20 s -> saves 140000 ms
    // (4c) seeking after resume in both true-timestamp and zero-based modes targets 300 s and saves 320000 ms
    // (4d) Start over in both modes loads ?at=0 and saves 20000 ms after 20 s played
    // (5) unreadable saved position (404) sends zero PUTs even after 20 s
    @Test fun playerScriptPreservesSavedPositionWatchedAndSavesConvertedProgress() {
        val node = listOf("/opt/homebrew/bin/node", "/usr/local/bin/node", "/usr/bin/node")
            .firstOrNull { java.io.File(it).canExecute() }
            ?: return
        val script = playerScript(42L, playerMessages { it })
        val harness = """
            const assert = require('node:assert/strict');
            const playerCode = ${com.ks.streamflix.api.ApiV1.json.encodeToString(kotlinx.serialization.serializer<String>(), script)};

            async function runCase(opts) {
              const events = {};
              const winEvents = {};
              const puts = [];
              const srcs = [];
              const v = {
                _src: '',
                get src() { return this._src; },
                set src(val) { this._src = val; srcs.push(val); },
                dataset: { src: '/api/v1/items/42/stream' },
                currentTime: 0,
                duration: opts.videoDuration,
                paused: false,
                readyState: 0,
                buffered: { length: 0, start: () => 0, end: () => 0 },
                canPlayType: (t) => opts.canPlay ? 'probably' : '',
                addEventListener: (k, fn, o) => { (events[k] ||= []).push({ fn, once: !!(o && o.once) }); },
                appendChild: () => {},
                play: async () => {},
              };
              const so = { hidden: true, addEventListener: (k, fn) => { (events['so_' + k] ||= []).push({ fn, once: false }); } };
              const emit = (map, k) => {
                const list = (map[k] || []).slice();
                map[k] = list.filter(e => !e.once);
                for (const e of list) e.fn();
              };
              globalThis.document = {
                querySelector: () => v,
                getElementById: (id) => id === 'start-over' ? so : { textContent: '', hidden: true },
                createElement: () => ({}),
              };
              globalThis.screen = { height: 1080 };
              globalThis.devicePixelRatio = 1;
              globalThis.addEventListener = (k, fn) => { (winEvents[k] ||= []).push({ fn, once: false }); };
              let now = 100000;
              Date.now = () => now;
              globalThis.fetch = async (url, init) => {
                if (url.endsWith('/watch-state/items/42') && (!init || !init.method)) {
                  if (opts.watchStatus === 404) return { ok: false, status: 404 };
                  return { ok: true, status: 200, json: async () => opts.saved };
                }
                if (url.endsWith('/watch-state/items/42') && init && init.method === 'PUT') {
                  puts.push(JSON.parse(init.body));
                  return { ok: true, status: 200, json: async () => ({}) };
                }
                if (url.includes('/transcode/items/42/playback')) {
                  return { ok: true, status: 200, json: async () => opts.playback };
                }
                return { ok: false, status: 404, json: async () => ({}) };
              };
              eval(playerCode);
              await new Promise(r => setTimeout(r, 30));
              if (opts.isMp4) {
                // Real Chromium -output_ts_offset: currentTime is 0 at loadedmetadata, becomes offset (or 0) at loadeddata.
                // Also fire an early timeupdate at readyState=0, currentTime=0 before loadeddata to guard against premature applyStart().
                v.readyState = 0;
                v.currentTime = 0;
                emit(events, 'loadedmetadata');
                emit(events, 'timeupdate');
                v.readyState = 2;
                v.currentTime = opts.initialCurrentTime;
                emit(events, 'loadeddata');
              } else {
                if (typeof opts.initialCurrentTime === 'number') v.currentTime = opts.initialCurrentTime;
                emit(events, 'loadedmetadata');
              }
              const startSrc = v.src;
              const startTime = v.currentTime;
              if (opts.startOver) {
                emit(events, 'so_click');
                v.readyState = 0;
                v.currentTime = 0;
                emit(events, 'loadedmetadata');
                if (opts.isMp4) {
                  emit(events, 'timeupdate');
                  v.readyState = 2;
                  v.currentTime = 0;
                  emit(events, 'loadeddata');
                }
              }
              if (typeof opts.seekTo === 'number') {
                v.currentTime = opts.seekTo;
                emit(events, 'seeking');
                if (opts.isMp4) {
                  v.readyState = 0;
                  v.currentTime = 0;
                  emit(events, 'loadedmetadata');
                  emit(events, 'timeupdate');
                  v.readyState = 2;
                  v.currentTime = opts.afterSeekCurrentTime;
                  emit(events, 'loadeddata');
                } else {
                  v.currentTime = opts.afterSeekCurrentTime;
                  emit(events, 'loadedmetadata');
                }
              }
              // Simulate playback in 2 s steps
              for (let s = 0; s < opts.playSec; s += 2) {
                now += 2000;
                v.currentTime += 2;
                emit(events, 'timeupdate');
              }
              emit(events, 'pause');
              emit(winEvents, 'pagehide');
              await new Promise(r => setTimeout(r, 10));
              return { puts, startSrc, srcs, startTime, soHidden: so.hidden };
            }

            (async () => {
              // 1. Half-seen film left after 2 s -> zero PUTs!
              const c1 = await runCase({
                canPlay: true, videoDuration: 600,
                saved: { positionMs: 120000, durationMs: 600000, watched: false },
                playback: { method: 'direct', path: '/api/v1/items/42/stream', startMs: 120000, durationMs: 600000 },
                playSec: 2,
              });
              assert.equal(c1.startTime, 120, 'direct film must resume at 120 s');
              assert.equal(c1.soHidden, false, 'Start over must show when resuming');
              assert.equal(c1.puts.length, 0, 'leaving after 2 s must not overwrite saved position');

              // 2. Watched film left after 2 s -> zero PUTs!
              const c2 = await runCase({
                canPlay: true, videoDuration: 600,
                saved: { positionMs: 0, durationMs: 600000, watched: true },
                playback: { method: 'direct', path: '/api/v1/items/42/stream', startMs: 0, durationMs: 600000 },
                playSec: 2,
              });
              assert.equal(c2.startTime, 0, 'watched film starts at 0');
              assert.equal(c2.puts.length, 0, 'leaving watched film after 2 s must keep watched tick');

              // 3. Half-seen film played 20 s -> saves 140000 ms!
              const c3 = await runCase({
                canPlay: true, videoDuration: 600,
                saved: { positionMs: 120000, durationMs: 600000, watched: false },
                playback: { method: 'direct', path: '/api/v1/items/42/stream', startMs: 120000, durationMs: 600000 },
                playSec: 20,
              });
              assert.ok(c3.puts.length >= 1, 'playing 20 s must save progress');
              assert.equal(c3.puts.at(-1).positionMs, 140000);
              assert.equal(c3.puts.at(-1).durationMs, 600000);

              const mp4Pb = { method: 'transcode', path: '/api/v1/plugins/transcode/sessions/s1/index.m3u8', startMs: 120000, durationMs: 600000 };
              const saved120 = { positionMs: 120000, durationMs: 600000, watched: false };

              // 4a. Converted stream.mp4, true-timestamp browser (Chromium -output_ts_offset -> currentTime is 0 at loadedmetadata, 120 at loadeddata)
              const c4a = await runCase({
                canPlay: false, isMp4: true, videoDuration: Infinity, initialCurrentTime: 120,
                saved: saved120, playback: mp4Pb, playSec: 20,
              });
              assert.ok(c4a.startSrc.includes('stream.mp4?at=120'), 'got ' + c4a.startSrc);
              assert.equal(c4a.puts.at(-1).positionMs, 140000, 'true-timestamp browser must not double-count baseSec (even after early timeupdate at readyState=0)');
              assert.equal(c4a.puts.at(-1).durationMs, 600000);

              // 4b. Converted stream.mp4, zero-based browser (e.g. Firefox -> currentTime stays 0 at loadeddata)
              const c4b = await runCase({
                canPlay: false, isMp4: true, videoDuration: Infinity, initialCurrentTime: 0,
                saved: saved120, playback: mp4Pb, playSec: 20,
              });
              assert.ok(c4b.startSrc.includes('stream.mp4?at=120'), 'got ' + c4b.startSrc);
              assert.equal(c4b.puts.at(-1).positionMs, 140000, 'zero-based browser must add mp4Offset');
              assert.equal(c4b.puts.at(-1).durationMs, 600000);

              // 4c-true. Seeking after resume in true-timestamp browser (300 -> ?at=300, 0 at loadedmetadata, 300 at loadeddata, +20 s = 320 s)
              const c4ct = await runCase({
                canPlay: false, isMp4: true, videoDuration: Infinity, initialCurrentTime: 120,
                seekTo: 300, afterSeekCurrentTime: 300,
                saved: saved120, playback: mp4Pb, playSec: 20,
              });
              assert.ok(c4ct.srcs.at(-1).includes('stream.mp4?at=300'), 'expected ?at=300, got ' + c4ct.srcs.at(-1));
              assert.equal(c4ct.puts.at(-1).positionMs, 320000, 'true-timestamp seek must not double-count offset (even after early timeupdate at readyState=0)');

              // 4c-zero. Seeking after resume in zero-based browser (180 relative to 120 -> ?at=300, currentTime=0 at loadeddata, +20 s = 320 s)
              const c4cz = await runCase({
                canPlay: false, isMp4: true, videoDuration: Infinity, initialCurrentTime: 0,
                seekTo: 180, afterSeekCurrentTime: 0,
                saved: saved120, playback: mp4Pb, playSec: 20,
              });
              assert.ok(c4cz.srcs.at(-1).includes('stream.mp4?at=300'), 'expected ?at=300, got ' + c4cz.srcs.at(-1));
              assert.equal(c4cz.puts.at(-1).positionMs, 320000);

              // 4d-true & 4d-zero. Start over in both modes -> ?at=0, +20 s = 20000 ms
              for (const initT of [120, 0]) {
                const cso = await runCase({
                  canPlay: false, isMp4: true, videoDuration: Infinity, initialCurrentTime: initT,
                  startOver: true, saved: saved120, playback: mp4Pb, playSec: 20,
                });
                assert.ok(cso.srcs.at(-1).includes('stream.mp4?at=0'), 'expected ?at=0, got ' + cso.srcs.at(-1));
                assert.equal(cso.puts.at(-1).positionMs, 20000);
              }

              // 5. Unreadable saved state (404) -> zero PUTs even after 20 s!
              const c5 = await runCase({
                canPlay: true, videoDuration: 600, watchStatus: 404,
                saved: null,
                playback: { method: 'direct', path: '/api/v1/items/42/stream', startMs: 0, durationMs: 600000 },
                playSec: 20,
              });
              assert.equal(c5.puts.length, 0, 'unreadable saved state must send zero PUTs');
              console.log('ALL_G1_G2_I2_PASS');
            })().catch(e => { console.error(e); process.exit(1); });
        """.trimIndent()
        val tmp = Files.createTempFile("sf-player-test-", ".js")
        try {
            Files.writeString(tmp, harness)
            val proc = ProcessBuilder(node, tmp.toString()).redirectErrorStream(true).start()
            val out = proc.inputStream.readBytes().toString(Charsets.UTF_8)
            assertEquals(0, proc.waitFor(), "Node behavioural test failed:\n$out")
            assertContains(out, "ALL_G1_G2_I2_PASS")
        } finally {
            Files.deleteIfExists(tmp)
        }
    }

    @Test fun dashboardNoticeBannerRendersForOwnerWithEscapedActionLink() {
        val noticePlugin = object : com.ks.streamflix.server.plugin.ServerPlugin {
            override val id = "notice-test"
            override fun install(context: com.ks.streamflix.server.plugin.PluginContext) {
                context.addDashboardNotice { lang ->
                    com.ks.streamflix.server.plugin.DashboardNotice(
                        text = if (lang == com.ks.streamflix.server.lang.Language.HINDI) "पोस्टर बंद हैं: कोई TMDB कुंजी नहीं" else "Posters are off: no TMDB key",
                        actionLabel = if (lang == com.ks.streamflix.server.lang.Language.HINDI) "TMDB सेटिंग्स" else "TMDB settings",
                        actionPath = "/plugins/tmdb",
                    )
                }
            }
        }
        StreamflixServer(
            ServerConfig(Files.createTempDirectory("sf-web-notice"), port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
            listOf(WebPlugin(), noticePlugin),
        ).use { s ->
            val port = s.start().local
            val url = "http://127.0.0.1:$port"
            val client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
            var jar = ""
            var token = ""
            fun remember(r: HttpResponse<String>): HttpResponse<String> {
                r.headers().allValues("Set-Cookie").forEach { c ->
                    val pair = c.substringBefore(';')
                    val name = pair.substringBefore('=')
                    jar = (jar.split("; ").filter { it.isNotEmpty() && !it.startsWith("$name=") } + pair).joinToString("; ")
                }
                Regex("name=csrf value=\"([^\"]+)\"").find(r.body())?.let { token = it.groupValues[1] }
                return r
            }
            fun reqGet(path: String, lang: String = "en") = remember(
                client.send(
                    HttpRequest.newBuilder(URI("$url$path")).header("Accept-Language", lang)
                        .apply { if (jar.isNotEmpty()) header("Cookie", jar) }.build(),
                    HttpResponse.BodyHandlers.ofString(),
                ),
            )
            reqGet("/setup")
            remember(
                client.send(
                    HttpRequest.newBuilder(URI("$url/setup"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("Cookie", jar)
                        .POST(HttpRequest.BodyPublishers.ofString("csrf=${URLEncoder.encode(token, Charsets.UTF_8)}&name=owner&password=longpassword"))
                        .build(),
                    HttpResponse.BodyHandlers.ofString(),
                ),
            )
            val enHtml = reqGet("/", "en").body()
            assertContains(enHtml, "notice-bar")
            assertContains(enHtml, "Posters are off: no TMDB key")
            assertContains(enHtml, "href=\"/plugins/tmdb\"")
            assertContains(enHtml, "TMDB settings")
            val hiHtml = reqGet("/", "hi").body()
            assertContains(hiHtml, "पोस्टर बंद हैं: कोई TMDB कुंजी नहीं")
            assertContains(hiHtml, "TMDB सेटिंग्स")
        }
    }
}
