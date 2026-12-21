package com.ks.streamflix.plugins.backup

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DevicePermissions
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.ProfileList
import com.ks.streamflix.api.ProfilePin
import com.ks.streamflix.api.ProfileSelect
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.ProgressUpdate
import com.ks.streamflix.api.UserUpdate
import com.ks.streamflix.api.UsersApi
import com.ks.streamflix.api.WatchStateApi
import com.ks.streamflix.plugins.networkadmin.NetworkAdminPlugin
import com.ks.streamflix.plugins.photos.PhotosPlugin
import com.ks.streamflix.plugins.playbackmarks.PlaybackMarksPlugin
import com.ks.streamflix.plugins.remoteaccess.RemoteAccessPlugin
import com.ks.streamflix.plugins.songs.SongsPlugin
import com.ks.streamflix.plugins.tmdb.TmdbPlugin
import com.ks.streamflix.plugins.users.UsersPlugin
import com.ks.streamflix.plugins.watchstate.WatchStatePlugin
import com.ks.streamflix.plugins.web.WebPlugin
import com.ks.streamflix.secrets.FakeStore
import com.ks.streamflix.secrets.SecureStore
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.ServerPlugin
import com.ks.streamflix.server.plugin.StoredData
import com.ks.streamflix.server.plugin.StoredSetting
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import javax.imageio.ImageIO
import kotlin.io.path.exists
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

private const val PASSPHRASE = "seven green lanterns over the harbour"
private const val TMDB_KEY = "tmdb-key-of-the-clear-test-0123456789"

/** The server settings file, and clearing devices, profiles and the whole server (specs/backup-restore.md). */
class ClearTest {
    private inner class Site(
        val dir: Path = Files.createTempDirectory("sf-clear"),
        store: SecureStore? = null,
        extra: List<ServerPlugin> = emptyList(),
        owner: String? = "owner",
        beforeStart: (BackupPlugin) -> Unit = {},
    ) : AutoCloseable {
        val backup = BackupPlugin(true, iterations = 1_000, firstCheckSeconds = 3_600).also(beforeStart)
        val test = TestServer(
            dir,
            listOf(
                WebPlugin(), WatchStatePlugin(), PhotosPlugin(), SongsPlugin(), PlaybackMarksPlugin(), TmdbPlugin(),
                UsersPlugin(true, pinIterations = 1_000), NetworkAdminPlugin(true, iterations = 1_000),
                RemoteAccessPlugin(true, true),
            ) + extra + backup,
            secureStore = store, trainD = true,
        )
        val service get() = backup.service!!
        val server get() = test.server

        init {
            if (!runBlocking { server.auth.setupNeeded() }) test.token = server.ownerSession()
            else owner?.let { test.setupOwner(it) }
        }

        val id get() = server.identity.id
        fun libraries() = runBlocking { server.libraries.libraries() }
        fun devices() = runBlocking { server.auth.devices() }
        fun users() = runBlocking { server.auth.users() }

        private var csrf: String? = null
        private fun token(): String = csrf ?: test.send("/plugins/backup").headers().allValues("set-cookie")
            .first { it.startsWith("sf_csrf") }.substringAfter('=').substringBefore(';').also { csrf = it }

        fun post(path: String, vararg fields: Pair<String, String>): HttpResponse<ByteArray> {
            val sent = (listOf("csrf" to token()) + fields).joinToString("&") { "${it.first}=${URLEncoder.encode(it.second, "UTF-8")}" }
            val request = HttpRequest.newBuilder(URI("${test.base}$path")).header("Authorization", "Bearer ${test.token}")
                .header("Cookie", "sf_csrf=${token()}").header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(sent)).build()
            return test.http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        }

        fun clear(what: String, mode: String = "backup", vararg more: Pair<String, String>) =
            post("/plugins/backup/clear", "what" to what, "mode" to mode, *more)

        fun progress() = query("plugins/watch-state/watch-state.db", "SELECT COUNT(*) FROM progress")

        fun query(db: String, sql: String): String = DriverManager.getConnection("jdbc:sqlite:${dir.resolve(db)}").use { c ->
            c.createStatement().use { s -> s.executeQuery(sql).use { if (it.next()) it.getString(1).orEmpty() else "" } }
        }

        fun execute(db: String, sql: String) = DriverManager.getConnection("jdbc:sqlite:${dir.resolve(db)}").use { c ->
            c.createStatement().use { it.execute(sql) }
        }

        fun write(path: String, text: String) {
            val file = dir.resolve(path)
            Files.createDirectories(file.parent)
            Files.writeString(file, text)
        }

        fun kept(kind: Kind) = service.backups.list().filter { it.kind == kind }

        /** What a paired device sees when it asks who may watch. */
        fun profilesFor(credential: String): HttpResponse<String> =
            test.networkSend(test.pinnedClient(), ProfilesApi.BASE, credential)

        override fun close() = test.close()
    }

    private class Seed(val media: Path, val film: Long, val kid: Long, val kidDevice: Long, val kidCredential: String, val ownerCredential: String, val avatar: ByteArray)

    private fun picture(): ByteArray = ByteArrayOutputStream().also {
        val image = BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB)
        image.createGraphics().apply { color = java.awt.Color.ORANGE; fillRect(0, 0, 64, 64); dispose() }
        ImageIO.write(image, "png", it)
    }.toByteArray()

    /** One of everything the server settings file keeps. */
    private fun Site.seed(): Seed {
        val media = mediaFolder("Alpha (2001).mkv" to 100)
        val library = runBlocking { server.ensureLibrary("Films", LibraryKind.MOVIES, media.toString()).also { server.libraries.scan(it.id) } }
        val film = runBlocking { server.libraries.items(library.id) }.single().id
        val kid = runBlocking { server.auth.addUser("kid", "kid-password-1") }.id
        val owner = users().first { it.owner }.id
        assertEquals(204, test.send(ProfilesApi.pin(kid), "PUT", ApiV1.json.encodeToString(ProfilePin("4821"))).statusCode())
        assertEquals(204, test.send(ProfilesApi.pin(owner), "PUT", ApiV1.json.encodeToString(ProfilePin("9137"))).statusCode())
        val rules = UserUpdate(libraries = listOf(library.id), maxAge = 12, displayNames = mapOf("hi" to "बच्चा"))
        assertEquals(200, test.send("${UsersApi.BASE}/$kid", "PUT", ApiV1.json.encodeToString(rules)).statusCode())
        val upload = HttpRequest.newBuilder(URI("${test.base}${ProfilesApi.BASE}/$kid/avatar")).header("Authorization", "Bearer ${test.token}")
            .header("Content-Type", "image/png").PUT(HttpRequest.BodyPublishers.ofByteArray(picture())).build()
        assertEquals(200, test.http.send(upload, HttpResponse.BodyHandlers.ofString()).statusCode())
        val avatar = test.bytes(ProfilesApi.BASE + "/$kid/avatar", mapOf("Authorization" to "Bearer ${test.token}")).body()
        assertEquals(200, test.send(WatchStateApi.item(film), "PUT", ApiV1.json.encodeToString(ProgressUpdate(30_000, 100_000))).statusCode())
        val (kidDevice, kidCredential) = runBlocking { server.auth.addDevice(kid, "Kid’s phone") }
        val (_, ownerCredential) = runBlocking { server.auth.addDevice(owner, "TV") }
        val permissions = DevicePermissions(listOf(library.id), remote = true)
        assertEquals(204, test.send("${ProfilesApi.BASE}/devices/$kidDevice/permissions", "PUT", ApiV1.json.encodeToString(permissions)).statusCode())
        execute("plugins/songs/songs.db", "INSERT INTO playlist(id, user_id, name, created_at) VALUES (1, $owner, 'Road trip', 1)")
        execute("plugins/songs/songs.db", "INSERT INTO playlist_song VALUES (1, $film, 0)")
        execute("plugins/photos/photos.db", "INSERT INTO album(id, name, created_at) VALUES (1, 'Holidays', 1)")
        execute("plugins/photos/photos.db", "INSERT INTO album_photo VALUES (1, $film)")
        execute("plugins/playback-marks/playback-marks.db", "INSERT INTO owner_item VALUES ($film, 'intro', 100, 1000, 90000)")
        Files.writeString(dir.resolve("server-name"), "Living room")
        write("plugins/tmdb/settings.json", """{"enabled":false,"apiKey":"$TMDB_KEY"}""")
        write("plugins/tmdb/matches.json", """{"ids":{"movie|alpha|2001":42}}""")
        write("plugins/network-admin/settings.json", """{"enabled":true,"passphrase":"not-a-real-hash"}""")
        write("plugins/remote-access/settings.json", """{"enabled":true,"port":0}""")
        return Seed(media, film, kid, kidDevice, kidCredential, ownerCredential, avatar)
    }

    private fun Site.pinOpens(seed: Seed, credential: String = seed.kidCredential): Int = test.networkSend(
        test.pinnedClient(), ProfilesApi.session(seed.kid), credential, "POST", ApiV1.json.encodeToString(ProfileSelect("4821")),
    ).statusCode()

    @Test fun theServerSettingsFileHoldsOnlyWhatTheSpecListsAndBringsEachBackWithRemoteAccessOff() {
        val old = Site()
        val seed = old.seed()
        // Restarted, so remote access is really on as the settings say.
        old.close()
        val source = Site(old.dir, owner = null)
        assertTrue(source.server.remoteAccess!!.isOn)
        val export = source.service.exportKept(PASSPHRASE, source.server.identity)

        val unpacked = Files.createTempDirectory("sf-unpacked")
        val databases = setOf(
            "streamflix.db", "plugins/watch-state/watch-state.db", "plugins/songs/songs.db", "plugins/photos/photos.db", "plugins/playback-marks/playback-marks.db",
        )
        val (_, contents) = Archive.read(
            export, unpacked,
            databases,
            setOf("server-name", "plugins/users/rules.json", "plugins/users/profiles.json", "plugins/users/avatars.json", "plugins/users/names.json", "plugins/tmdb/settings.json", "plugins/tmdb/matches.json"),
            PASSPHRASE.toCharArray(),
        )
        // Nothing else is accepted by that read, so the file holds nothing else: no remote sign-ins or
        // home-network administrator.
        assertEquals(databases, contents.databases.keys)
        assertFalse("plugins/network-admin/settings.json" in contents.settings)
        val file = export.readBytes()
        source.close()

        val dir = Files.createTempDirectory("sf-moved")
        Site(dir, owner = "temporary").use { site ->
            val from = Files.createTempFile("sf", ".ksbackup").also { Files.write(it, file) }
            site.service.restores.check(from, PASSPHRASE.toCharArray())
            site.service.restores.confirm(site.service.restores.preview!!.id, retired = true)
        }
        Site(dir, owner = null).use { site ->
            assertEquals(Outcome.RESTORED, site.service.restores.outcome)
            // (1) identity, paired devices and their permissions.
            assertEquals(source.id, site.id)
            assertEquals(listOf("Kid’s phone", "TV"), site.devices().map { it.name }.sorted())
            assertEquals("Living room", site.server.name)
            assertContains(site.profilesFor(seed.kidCredential).body(), "Kid’s phone")
            assertContains(site.dir.resolve("plugins/users/profiles.json").readText(), "\"remote\":true")
            // (2) profiles, their pictures, names, PINs and watch progress.
            val list = ApiV1.json.decodeFromString<ProfileList>(site.profilesFor(seed.kidCredential).body())
            val kid = list.profiles.single { it.id == seed.kid }
            assertEquals("बच्चा", kid.displayNames["hi"])
            assertTrue(kid.pin)
            assertEquals(200, site.pinOpens(seed))
            assertContentEquals(seed.avatar, site.test.bytes(ProfilesApi.BASE + "/${seed.kid}/avatar", mapOf("Authorization" to "Bearer ${site.test.token}")).body())
            assertContains(site.dir.resolve("plugins/users/rules.json").readText(), "\"maxAge\":12")
            assertEquals("30000", site.query("plugins/watch-state/watch-state.db", "SELECT position_ms FROM progress"))
            // (3) TMDB key, library folders and chosen matches.
            assertContains(site.dir.resolve("plugins/tmdb/settings.json").readText(), TMDB_KEY)
            assertContains(site.dir.resolve("plugins/tmdb/matches.json").readText(), "42")
            assertEquals(listOf(seed.media.toRealPath()), site.libraries().single().folders.map { Path.of(it).toRealPath() })
            // Playlists, photo albums and the owner's intro and credits marks.
            assertEquals("Road trip", site.query("plugins/songs/songs.db", "SELECT name FROM playlist"))
            assertEquals("${seed.film}", site.query("plugins/songs/songs.db", "SELECT item_id FROM playlist_song"))
            assertEquals("Holidays", site.query("plugins/photos/photos.db", "SELECT name FROM album"))
            assertEquals("${seed.film}", site.query("plugins/photos/photos.db", "SELECT item_id FROM album_photo"))
            assertEquals("90000", site.query("plugins/playback-marks/playback-marks.db", "SELECT end_ms FROM owner_item"))
            // Remote access and home-network administration come back off.
            assertFalse(site.server.remoteAccess!!.isOn)
            assertFalse(dir.resolve("plugins/remote-access/settings.json").exists())
            assertFalse(dir.resolve("plugins/network-admin/settings.json").exists())
        }
    }

    @Test fun forgettingAllDevicesKeepsProfilesAndTheIdentity() {
        Site().use { site ->
            val seed = site.seed()
            val id = site.id
            val preview = site.test.send("/plugins/backup/clear?what=devices").body()
            assertContains(preview, "<span>Linked devices</span><span>2</span>")
            assertEquals(2, site.devices().size, "a preview removes nothing")

            val done = site.clear("devices")
            assertEquals(302, done.statusCode(), String(done.body()))
            assertTrue(site.devices().isEmpty())
            assertEquals(401, site.profilesFor(seed.kidCredential).statusCode())
            assertEquals(401, site.profilesFor(seed.ownerCredential).statusCode())
            assertEquals(id, site.id)
            assertEquals(2, site.users().size)
            assertEquals("1", site.progress())
            assertFalse("\"remote\":true" in site.dir.resolve("plugins/users/profiles.json").readText())
            assertEquals(1, site.kept(Kind.CLEAR).size)
            assertFalse(site.dir.resolve("clear.json").exists())
            assertContains(site.test.send("/plugins/backup?cleared=devices").body(), "All linked devices were forgotten")
            // Pairing again works, to the same server.
            val (_, again) = runBlocking { site.server.auth.addDevice(seed.kid, "Again") }
            assertEquals(200, site.pinOpens(seed, again))
        }
    }

    @Test fun removingAllProfilesKeepsTheOwnerAndTheDevicesPaired() {
        Site().use { site ->
            val seed = site.seed()
            val owner = site.users().first { it.owner }.id
            val preview = site.test.send("/plugins/backup/clear?what=profiles").body()
            assertContains(preview, "<span>Profiles</span><span>1</span>")
            assertContains(preview, "<span>Watch history entries</span><span>1</span>")
            assertContains(preview, "<span>Profile PINs</span><span>1</span>")

            assertEquals(302, site.clear("profiles", "backup", "ownerPin" to "9137").statusCode())
            assertEquals(listOf("owner"), site.users().map { it.name })
            assertEquals("0", site.progress())
            assertEquals(listOf(owner, owner), site.devices().map { it.userId })
            // The kid's phone is still paired and now offers the owner, behind the owner's PIN, with the phone's own limit.
            val list = ApiV1.json.decodeFromString<ProfileList>(site.profilesFor(seed.kidCredential).body())
            assertEquals(listOf(owner), list.profiles.map { it.id })
            assertTrue(list.profiles.single().pin)
            val refused = site.test.networkSend(site.test.pinnedClient(), ProfilesApi.session(owner), seed.kidCredential, "POST", ApiV1.json.encodeToString(ProfileSelect(null)))
            assertEquals(403, refused.statusCode())
            assertContains(site.dir.resolve("plugins/users/profiles.json").readText(), "\"libraries\":{")
            assertEquals("{}", site.dir.resolve("plugins/users/rules.json").readText())
            assertFalse("बच्चा" in site.dir.resolve("plugins/users/names.json").readText())
            assertEquals(1, site.libraries().size)
        }
    }

    @Test fun removingKidsProfilesNeedsTheOwnersPinInEveryWay() {
        Site().use { site ->
            site.seed()
            assertContains(site.test.send("/plugins/backup/clear?what=profiles").body(), "name=ownerPin")
            assertFalse("name=ownerPin" in site.test.send("/plugins/backup/clear?what=server").body())
            assertFalse("name=ownerPin" in site.test.send("/plugins/backup/clear?what=devices").body())
            val ways = listOf(
                arrayOf("backup"),
                arrayOf("export", "passphrase", PASSPHRASE, "again", PASSPHRASE),
                arrayOf("none", "word", "DELETE"),
            )
            fun attempt(way: Array<String>, pin: String?): String {
                val fields = way.drop(1).chunked(2).map { it[0] to it[1] } + listOfNotNull(pin?.let { "ownerPin" to it })
                return String(site.clear("profiles", way[0], *fields.toTypedArray()).body())
            }
            for (way in ways) {
                assertContains(attempt(way, null), "needs its PIN")
                assertContains(attempt(way, "0000"), "PIN is wrong")
            }
            // Refused before anything: no profile, backup, export or record.
            assertEquals(2, site.users().size)
            assertTrue(site.kept(Kind.CLEAR).isEmpty() && site.kept(Kind.EXPORT).isEmpty())
            assertFalse(site.dir.resolve("clear.json").exists())
            // The PIN's own lockout: wrong tries add up, then even the right one waits.
            repeat(5) { attempt(ways[0], "0000") }
            assertContains(attempt(ways[0], "9137"), "Too many wrong PINs")
            assertEquals(2, site.users().size)
        }
        for (way in listOf("backup", "export", "none")) Site().use { site ->
            site.seed()
            val more = listOf("passphrase" to PASSPHRASE, "again" to PASSPHRASE, "word" to "DELETE", "ownerPin" to "9137")
            assertEquals(302, site.clear("profiles", way, *more.toTypedArray()).statusCode(), way)
            assertEquals(1, site.users().size)
        }
    }

    @Test fun anOwnerWithoutAPinSetsOneBeforeKidsProfilesGo() {
        Site().use { site ->
            val seed = site.seed()
            val owner = site.users().first { it.owner }.id
            assertEquals(204, site.test.send(ProfilesApi.pin(owner), "PUT", ApiV1.json.encodeToString(ProfilePin(null))).statusCode())
            assertContains(site.test.send("/plugins/backup/clear?what=profiles").body(), "Set a PIN for the owner")
            assertContains(String(site.clear("profiles").body()), "Nothing was removed")
            assertContains(String(site.clear("profiles", "backup", "ownerPin" to "12").body()), "4 to 8 digits")
            // A mistake elsewhere in the form sets no PIN.
            assertContains(String(site.clear("profiles", "none", "word" to "no", "ownerPin" to "5555").body()), "Type the word exactly")
            assertContains(site.test.send("/plugins/backup/clear?what=profiles").body(), "Set a PIN for the owner")
            assertEquals(2, site.users().size)
            assertEquals(302, site.clear("profiles", "backup", "ownerPin" to "5555").statusCode())
            assertEquals(1, site.users().size)
            // The kid's phone now meets the owner's new PIN.
            fun select(pin: String?) = site.test.networkSend(site.test.pinnedClient(), ProfilesApi.session(owner), seed.kidCredential, "POST", ApiV1.json.encodeToString(ProfileSelect(pin))).statusCode()
            assertEquals(403, select(null))
            assertEquals(200, select("5555"))
        }
    }

    @Test fun deletingOneKidsProfileNeedsTheOwnersPinOnThePageAndInTheApi() {
        Site().use { site ->
            val seed = site.seed()
            val kid = "id" to "${seed.kid}"
            assertContains(site.test.send("/plugins/users?profile=${seed.kid}").body(), "name=ownerPin")
            site.post("/plugins/users/remove", kid)
            site.post("/plugins/users/remove", kid, "ownerPin" to "0000")
            assertEquals(403, site.test.send(UsersApi.user(seed.kid), "DELETE").statusCode())
            assertEquals(403, site.test.send(UsersApi.user(seed.kid), "DELETE", ApiV1.json.encodeToString(ProfilePin("0000"))).statusCode())
            assertEquals(2, site.users().size)
            assertEquals(204, site.test.send(UsersApi.user(seed.kid), "DELETE", ApiV1.json.encodeToString(ProfilePin("9137"))).statusCode())
            assertEquals(1, site.users().size)
            // Another Kids profile, through the page; one that is not for kids asks for nothing.
            val second = runBlocking { site.server.auth.addUser("second", "second-pass-1") }.id
            val adult = runBlocking { site.server.auth.addUser("adult", "adult-pass-1") }.id
            assertEquals(200, site.test.send("${UsersApi.BASE}/$second", "PUT", ApiV1.json.encodeToString(UserUpdate(maxAge = 7))).statusCode())
            site.post("/plugins/users/remove", "id" to "$second", "ownerPin" to "9137")
            assertEquals(204, site.test.send(UsersApi.user(adult), "DELETE").statusCode())
            assertEquals(1, site.users().size)
        }
    }

    @Test fun resettingTheServerMakesANewOneAndLeavesTheFilms() {
        val store = FakeStore()
        val first = Site(store = store)
        val seed = first.seed()
        val oldId = first.id
        val oldClient = first.test.pinnedClient(oldId)
        val preview = first.test.send("/plugins/backup/clear?what=server").body()
        listOf("Linked devices" to 2, "Profiles" to 2, "Libraries" to 1, "TMDB keys" to 1, "Profile PINs" to 2).forEach { (label, count) ->
            assertContains(preview, "<span>$label</span><span>$count</span>")
        }
        assertEquals(302, first.clear("server").statusCode())
        // Nothing changes until the next start, and no restore is taken meanwhile.
        assertEquals(2, first.devices().size)
        assertContains(first.test.send("/plugins/backup").body(), "open it again to finish the reset")
        val kept = first.kept(Kind.CLEAR).single().file.fileName.toString()
        assertContains(String(first.post("/plugins/backup/restore", "name" to kept).body()), "already waiting")
        assertContains(String(first.clear("devices").body()), "already waiting")
        first.close()
        assertTrue(store.entries.values.any { it.decodeToString() == TMDB_KEY })

        Site(first.dir, store = store, owner = null).use { site ->
            assertEquals(ResetOutcome.DONE, site.service.clearer.outcome)
            assertNotEquals(oldId, site.id)
            assertTrue(runBlocking { site.server.auth.setupNeeded() })
            assertTrue(site.devices().isEmpty())
            assertTrue(site.libraries().isEmpty())
            assertNotEquals("Living room", site.server.name)
            assertFalse(site.server.remoteAccess!!.isOn)
            assertFalse(store.entries.values.any { it.decodeToString() == TMDB_KEY }, "the key left the secure store")
            listOf("plugins/tmdb/settings.json", "plugins/tmdb/matches.json", "plugins/users/profiles.json", "plugins/network-admin/settings.json", "clear.json")
                .forEach { assertFalse(site.dir.resolve(it).exists(), it) }
            assertEquals("0", site.progress())
            assertTrue(seed.media.resolve("Alpha (2001).mkv").exists())
            assertTrue(site.kept(Kind.CLEAR).isNotEmpty(), "the backups stay")
            // The old pin no longer fits; a new owner pairs again.
            assertFails { site.test.networkSend(oldClient, ApiV1.INFO) }
            site.test.setupOwner("new-owner")
            val owner = site.users().single().id
            val (_, credential) = runBlocking { site.server.auth.addDevice(owner, "TV again") }
            assertEquals(200, site.profilesFor(credential).statusCode())
        }
    }

    @Test fun aWaitingResetCanBeCancelled() {
        val first = Site()
        first.seed()
        val id = first.id
        assertEquals(302, first.clear("server").statusCode())
        assertEquals(302, first.post("/plugins/backup/clear/cancel").statusCode())
        first.close()
        Site(first.dir, owner = null).use { site ->
            assertNull(site.service.clearer.outcome)
            assertEquals(id, site.id)
            assertEquals(2, site.devices().size)
        }
    }

    @Test fun withoutTheBackupNothingIsDeleted() {
        var broken = false
        val failing = object : ServerPlugin {
            override val id = "failing"
            override fun install(context: PluginContext) = Unit
            override fun storedData(dir: Path, secrets: com.ks.streamflix.secrets.ProtectedSecrets?) =
                StoredData(settings = listOf(StoredSetting("s") { if (broken) error("unreadable") else null }))
        }
        val first = Site(extra = listOf(failing))
        first.seed()
        broken = true
        for (what in listOf("devices", "profiles", "server")) {
            val pin = "ownerPin" to "9137"
            assertContains(String(first.clear(what, "backup", pin).body()), "nothing was deleted")
            assertContains(String(first.clear(what, "export", "passphrase" to PASSPHRASE, "again" to PASSPHRASE, pin).body()), "This did not work")
        }
        assertEquals(2, first.devices().size)
        assertEquals(2, first.users().size)
        assertFalse(first.dir.resolve("clear.json").exists())
        // And when it fails at the start that would reset: nothing is removed either.
        broken = false
        assertEquals(302, first.clear("server").statusCode())
        first.close()
        broken = true
        Site(first.dir, extra = listOf(failing), owner = null).use { site ->
            assertEquals(ResetOutcome.NOT_BACKED_UP, site.service.clearer.outcome)
            assertEquals(first.id, site.id)
            assertEquals(2, site.devices().size)
            assertFalse(site.dir.resolve("clear.json").exists())
        }
    }

    @Test fun exportThenResetKeepsACheckedExportThatBringsTheServerBack() {
        val first = Site()
        val seed = first.seed()
        val id = first.id
        assertContains(String(first.clear("server", "export", "passphrase" to PASSPHRASE, "again" to "another one entirely").body()), "not the same")
        assertContains(String(first.clear("server", "export", "passphrase" to "short", "again" to "short").body()), "needs 15")
        // An export that does not read back deletes nothing and is not kept.
        first.service.afterExport = { file -> Files.write(file, Files.readAllBytes(file).also { it[it.size / 2] = (it[it.size / 2].toInt() xor 1).toByte() }) }
        assertContains(String(first.clear("devices", "export", "passphrase" to PASSPHRASE, "again" to PASSPHRASE).body()), "class=e")
        assertEquals(2, first.devices().size)
        assertTrue(first.kept(Kind.EXPORT).isEmpty())
        assertFalse(first.dir.resolve("clear.json").exists())
        first.service.afterExport = {}

        assertEquals(302, first.clear("server", "export", "passphrase" to PASSPHRASE, "again" to PASSPHRASE).statusCode())
        val export = first.kept(Kind.EXPORT).single().file
        first.close()
        Site(first.dir, owner = "again").use { site ->
            assertNotEquals(id, site.id)
            assertTrue(export.exists())
            site.service.restores.check(export, PASSPHRASE.toCharArray())
            site.service.restores.confirm(site.service.restores.preview!!.id, retired = true)
        }
        Site(first.dir, owner = null).use { site ->
            assertEquals(id, site.id)
            assertEquals(200, site.pinOpens(seed))
        }
    }

    @Test fun deletingWithoutABackupNeedsTheTypedWord() {
        Site().use { site ->
            site.seed()
            for (word in listOf("", "delete", "yes")) {
                assertContains(String(site.clear("devices", "none", "word" to word).body()), "Type the word exactly")
            }
            assertContains(site.test.send("/plugins/backup/clear?what=devices").body(), "cannot be undone")
            assertEquals(2, site.devices().size)
            assertEquals(302, site.clear("devices", "none", "word" to "DELETE").statusCode())
            assertTrue(site.devices().isEmpty())
            assertTrue(site.kept(Kind.CLEAR).isEmpty())
        }
    }

    @Test fun onlyTheAdministratorOnThisComputerClears() {
        Site().use { site ->
            val seed = site.seed()
            val client = site.test.pinnedClient()
            val path = "/plugins/backup/clear?what=server"
            assertEquals(404, site.test.networkSend(client, path, seed.ownerCredential).statusCode())
            assertEquals(404, site.test.networkSend(client, "/plugins/backup/clear", site.test.token, "POST", "{}").statusCode())
            val owner = site.test.token
            site.test.token = runBlocking { site.server.auth.signIn("kid", "kid-password-1", "x").first }
            assertEquals(403, site.test.send(path).statusCode())
            site.test.token = owner
            assertEquals(403, site.test.send("/plugins/backup/clear", "POST", headers = mapOf("Content-Type" to "application/x-www-form-urlencoded")).statusCode())
            assertEquals(302, site.test.send("/plugins/backup/clear?what=films").statusCode())
            assertEquals(2, site.devices().size)
        }
    }

    @Test fun anInterruptedResetAndAnInterruptedRemovalAreFinishedAtTheNextStart() {
        val first = Site()
        first.seed()
        val id = first.id
        assertEquals(302, first.clear("server").statusCode())
        first.close()
        assertFailsWith<Error> { Site(first.dir, owner = null, beforeStart = { it.onDelete = { path -> if (path == "streamflix.db") throw Error("power cut") } }) }
        assertTrue(first.dir.resolve("clear.json").exists())
        Site(first.dir, owner = null).use { site ->
            assertEquals(ResetOutcome.DONE, site.service.clearer.outcome)
            assertNotEquals(id, site.id)
            assertTrue(site.libraries().isEmpty())
            // The one asked for and the one at the start; none of half-removed data.
            assertEquals(2, site.kept(Kind.CLEAR).size)
        }

        val other = Site()
        other.seed()
        other.close()
        Files.writeString(other.dir.resolve("clear.json"), """{"what":"PROFILES","backup":true}""")
        Site(other.dir, owner = null).use { site ->
            assertEquals(listOf("owner"), site.users().map { it.name })
            assertEquals(2, site.devices().size)
            assertEquals("0", site.progress())
            assertFalse(site.dir.resolve("clear.json").exists())
        }
    }
}
