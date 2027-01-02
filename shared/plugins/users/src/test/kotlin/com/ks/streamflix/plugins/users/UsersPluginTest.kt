package com.ks.streamflix.plugins.users

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Credentials
import com.ks.streamflix.api.ImageKind
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.LibraryList
import com.ks.streamflix.api.NewUser
import com.ks.streamflix.api.PasswordChange
import com.ks.streamflix.api.Session
import com.ks.streamflix.api.UserList
import com.ks.streamflix.api.UserSettings
import com.ks.streamflix.api.UserUpdate
import com.ks.streamflix.api.UsersApi
import com.ks.streamflix.plugins.localmetadata.LocalMetadataPlugin
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.details.MetadataProvider
import com.ks.streamflix.server.details.PartialDetails
import com.ks.streamflix.server.plugin.PluginContext
import com.ks.streamflix.server.plugin.ServerPlugin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UsersPluginTest {
    private inline fun <reified T> String.decode(): T = ApiV1.json.decodeFromString(this)
    private inline fun <reified T> T.json(): String = ApiV1.json.encodeToString(this)

    private fun film(root: Path, name: String, mpaa: String?) {
        val dir = Files.createDirectories(root.resolve(name))
        Files.write(dir.resolve("film.mp4"), ByteArray(100))
        mpaa?.let { Files.writeString(dir.resolve("movie.nfo"), "<movie><mpaa>$it</mpaa></movie>") }
    }

    @Test fun certifications() {
        assertEquals(0, Certifications.age("G"))
        assertEquals(12, Certifications.age("UA"))
        assertEquals(14, Certifications.age("Rated PG-13"))
        assertEquals(18, Certifications.age("A"))
        assertEquals(16, Certifications.age("16+"))
        assertNull(Certifications.age("Unknown"))
    }

    @Test fun librariesAgeLimitsPasswordsAndRemoval() {
        val films = Files.createTempDirectory("films").also {
            film(it, "Cartoon (2010)", "G")
            film(it, "Thriller (2011)", "Rated R")
            film(it, "Unrated (2012)", null)
        }
        val series = com.ks.streamflix.server.mediaFolder("Show/Show S01E01.mkv" to 10)
        TestServer(plugins = listOf(LocalMetadataPlugin(), UsersPlugin(profiles = false))).use { s ->
            s.setupOwner()
            val (filmLib, seriesLib) = runBlocking {
                listOf(s.server.ensureLibrary("Films", LibraryKind.MOVIES, films.toString()), s.server.ensureLibrary("Series", LibraryKind.SHOWS, series.toString()))
                    .onEach { s.server.libraries.scan(it.id) }
            }
            val ownerToken = s.token
            val all = s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.associateBy { it.title }

            val kid = s.send(UsersApi.BASE, "POST", NewUser("Kid", "kid-pass-123", listOf(filmLib.id), maxAge = 10).json())
            assertEquals(201, kid.statusCode(), kid.body())
            val kidId = kid.body().decode<UserSettings>().id
            assertEquals(listOf("owner", "Kid"), s.send(UsersApi.BASE).body().decode<UserList>().users.map { it.name })

            // The kid's view: one library, no R film, unrated allowed for now.
            s.token = s.send(ApiV1.LOGIN, "POST", Credentials("Kid", "kid-pass-123").json()).body().decode<Session>().token
            assertEquals(listOf("Films"), s.send(ApiV1.LIBRARIES).body().decode<LibraryList>().libraries.map { it.name })
            assertEquals(listOf("Cartoon", "Unrated"), s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.map { it.title })
            assertEquals(404, s.send("${ApiV1.ITEMS}?library=${seriesLib.id}").statusCode())
            val thriller = all.getValue("Thriller").id
            assertEquals(404, s.send(ApiV1.item(thriller)).statusCode())
            assertEquals(404, s.bytes(ApiV1.stream(thriller)).statusCode())
            assertEquals(404, s.send(ApiV1.link(thriller), "POST").statusCode())
            assertEquals(403, s.send(UsersApi.BASE).statusCode(), "only the owner manages users")
            val kidToken = s.token

            // Hiding unrated videos too.
            s.token = ownerToken
            s.send(UsersApi.user(kidId), "PUT", UserUpdate(listOf(filmLib.id), 10, blockUnrated = true).json())
            s.token = kidToken
            assertEquals(listOf("Cartoon"), s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.map { it.title })

            // Changing one's own password ends one's sessions.
            assertEquals(403, s.send(UsersApi.ME_PASSWORD, "PUT", PasswordChange("wrong-one", "new-pass-456").json()).statusCode())
            assertEquals(204, s.send(UsersApi.ME_PASSWORD, "PUT", PasswordChange("kid-pass-123", "new-pass-456").json()).statusCode())
            assertEquals(401, s.send(ApiV1.LIBRARIES).statusCode())

            // Removing the user.
            s.token = ownerToken
            assertEquals(204, s.send(UsersApi.user(kidId), "DELETE").statusCode())
            assertEquals(401, s.send(ApiV1.LOGIN, "POST", Credentials("Kid", "new-pass-456").json()).statusCode())
            assertEquals(400, s.send(UsersApi.user(s.send(UsersApi.BASE).body().decode<UserList>().users.single().id), "DELETE").statusCode(), "the owner stays")
        }
    }

    @Test fun ageLimitsDoNotApplyToPhotosOnlyLibraryAccessDoes() {
        val pictures = com.ks.streamflix.server.mediaFolder("beach.jpg" to 10)
        TestServer(plugins = listOf(UsersPlugin(profiles = false))).use { s ->
            s.setupOwner()
            val photos = runBlocking { s.server.ensureLibrary("Photos", LibraryKind.PHOTOS, pictures.toString()).also { s.server.libraries.scan(it.id) } }
            val owner = s.token
            fun userWith(name: String, libraries: List<Long>): String {
                s.token = owner
                val id = s.send(UsersApi.BASE, "POST", NewUser(name, "$name-pass-123", libraries, maxAge = 5).json()).body().decode<UserSettings>().id
                s.send(UsersApi.user(id), "PUT", UserUpdate(libraries, 5, blockUnrated = true).json())
                return s.send(ApiV1.LOGIN, "POST", Credentials(name, "$name-pass-123").json()).body().decode<Session>().token
            }
            val with = userWith("with", listOf(photos.id))
            val without = userWith("without", emptyList())
            s.token = with
            assertEquals(listOf("beach"), s.send("${ApiV1.ITEMS}?library=${photos.id}").body().decode<ItemList>().items.map { it.title })
            s.token = without
            assertEquals(404, s.send("${ApiV1.ITEMS}?library=${photos.id}").statusCode())
        }
    }

    // issue: SF-118
    @Test fun corruptRulesJsonFailsClosedForNonOwnersUntilOwnerSavesValidRules() {
        val data = Files.createTempDirectory("sf-users-corrupt")
        val films = Files.createTempDirectory("films-corrupt").also {
            film(it, "Cartoon (2010)", "G")
        }
        val photos = com.ks.streamflix.server.mediaFolder("beach.jpg" to 10)
        try {
            // Seed owner + child user + libraries on first boot
            val libIds = TestServer(data, listOf(LocalMetadataPlugin(), UsersPlugin(profiles = false))).use { s ->
                s.setupOwner()
                val (filmLib, photoLib) = runBlocking {
                    listOf(
                        s.server.ensureLibrary("Films", LibraryKind.MOVIES, films.toString()),
                        s.server.ensureLibrary("Photos", LibraryKind.PHOTOS, photos.toString()),
                    ).onEach { s.server.libraries.scan(it.id) }
                }
                val created = s.send(UsersApi.BASE, "POST", NewUser("Kid", "kid-pass-123", listOf(filmLib.id), maxAge = 10).json())
                assertEquals(201, created.statusCode(), created.body())
                filmLib.id to photoLib.id
            }

            // Corrupt rules.json before restart
            val rulesFile = data.resolve("plugins/users/rules.json")
            Files.writeString(rulesFile, """{"2":{"libraries":[1""".trim())

            val plugin = UsersPlugin(profiles = false)
            TestServer(data, listOf(LocalMetadataPlugin(), plugin)).use { s ->
                assertTrue(plugin.rulesUnreadable, "corrupt rules.json must set rulesUnreadable = true")
                val faultFile = data.resolve("plugins/users/ledger/fault-journal.jsonl")
                assertTrue(Files.isRegularFile(faultFile), "corrupt rules.json must record a fault journal entry")

                // Owner retains full access
                val ownerToken = s.send(ApiV1.LOGIN, "POST", Credentials("owner", "secret-pass").json()).body().decode<Session>().token
                s.token = ownerToken
                assertEquals(2, s.send("${ApiV1.LIBRARIES}?include=photos").body().decode<LibraryList>().libraries.size)
                val kidId = s.send(UsersApi.BASE).body().decode<UserList>().users.first { !it.owner }.id
                val filmItemId = s.send("${ApiV1.ITEMS}?library=${libIds.first}").body().decode<ItemList>().items.single().id

                // Child is denied all libraries and items (fail-closed)
                val kidToken = s.send(ApiV1.LOGIN, "POST", Credentials("Kid", "kid-pass-123").json()).body().decode<Session>().token
                s.token = kidToken
                assertTrue(s.send("${ApiV1.LIBRARIES}?include=photos").body().decode<LibraryList>().libraries.isEmpty())
                assertEquals(404, s.send("${ApiV1.ITEMS}?library=${libIds.first}").statusCode())
                assertEquals(404, s.send(ApiV1.item(filmItemId)).statusCode())
                assertEquals(404, s.send("${ApiV1.ITEMS}?library=${libIds.second}").statusCode())

                // Owner explicitly saves valid rules -> atomically replaces rules.json and clears rulesUnreadable
                s.token = ownerToken
                assertEquals(200, s.send(UsersApi.user(kidId), "PUT", UserUpdate(listOf(libIds.first), 10, blockUnrated = false).json()).statusCode())
                assertFalse(plugin.rulesUnreadable, "saving valid rules as owner must clear rulesUnreadable")
                val tmpLeftovers = Files.list(rulesFile.parent).use { s2 -> s2.filter { it.fileName.toString().startsWith("rules-") && it.fileName.toString().endsWith(".tmp") }.count() }
                assertEquals(0L, tmpLeftovers, "atomic save must not leave temp files behind")

                // Child regains only allowed library and items
                s.token = kidToken
                assertEquals(listOf("Films"), s.send(ApiV1.LIBRARIES).body().decode<LibraryList>().libraries.map { it.name })
                assertEquals(listOf("Cartoon"), s.send("${ApiV1.ITEMS}?library=${libIds.first}").body().decode<ItemList>().items.map { it.title })
                assertEquals(404, s.send("${ApiV1.ITEMS}?library=${libIds.second}").statusCode())
            }
        } finally {
            data.toFile().deleteRecursively()
            films.toFile().deleteRecursively()
            photos.toFile().deleteRecursively()
        }
    }

    // issue: SF-119
    @Test fun failedCertificationLookupBlocksChildWithoutCachingAndRecoversOnNextSuccess() {
        val films = Files.createTempDirectory("films-flaky").also {
            film(it, "Mystery (2024)", null)
        }
        val attempts = AtomicInteger(0)
        val failNext = java.util.concurrent.atomic.AtomicBoolean(true)
        val certToReturn = java.util.concurrent.atomic.AtomicReference<String?>("G")
        val flakyProvider = object : ServerPlugin {
            override val id = "flaky-meta"
            override fun install(context: PluginContext) {
                context.addMetadataProvider(object : MetadataProvider {
                    override val id = "flaky"
                    override val priority = 1
                    override suspend fun details(item: Item, file: Path): PartialDetails? {
                        attempts.incrementAndGet()
                        if (failNext.get()) throw IOException("simulated provider outage")
                        return certToReturn.get()?.let { PartialDetails(certification = it) }
                    }
                    override suspend fun image(item: Item, file: Path, kind: ImageKind): Path? = null
                })
            }
        }
        try {
            TestServer(plugins = listOf(flakyProvider, UsersPlugin(profiles = false))).use { s ->
                s.setupOwner()
                val filmLib = runBlocking {
                    s.server.ensureLibrary("Films", LibraryKind.MOVIES, films.toString()).also { s.server.libraries.scan(it.id) }
                }
                val ownerToken = s.token
                val kidRes = s.send(UsersApi.BASE, "POST", NewUser("Kid", "kid-pass-123", listOf(filmLib.id), maxAge = 10, blockUnrated = false).json())
                assertEquals(201, kidRes.statusCode(), kidRes.body())
                val kidToken = s.send(ApiV1.LOGIN, "POST", Credentials("Kid", "kid-pass-123").json()).body().decode<Session>().token
                s.token = kidToken

                // First call fails -> item is blocked (fail-closed) even though blockUnrated = false, and NOT cached
                assertTrue(s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.isEmpty())
                val callsAfterFail = attempts.get()
                assertTrue(callsAfterFail >= 1)

                // Second call succeeds with "G" -> item becomes visible and IS cached
                failNext.set(false)
                certToReturn.set("G")
                assertEquals(listOf("Mystery"), s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.map { it.title })
                assertTrue(attempts.get() > callsAfterFail, "failed lookup must not have been cached")

                // Third call uses cached age even if provider starts returning "18+"
                val callsAfterSuccess = attempts.get()
                certToReturn.set("18+")
                assertEquals(listOf("Mystery"), s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.map { it.title })
                assertEquals(callsAfterSuccess, attempts.get(), "successful lookup must be cached")

                // Owner still sees everything regardless
                s.token = ownerToken
                assertEquals(listOf("Mystery"), s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.map { it.title })
            }
        } finally {
            films.toFile().deleteRecursively()
        }
    }

    // issue: SF-118
    @Test fun corruptRulesJsonKeepsSecondChildLockedWhenFirstChildIsSaved() {
        val data = Files.createTempDirectory("sf-users-corrupt-multi")
        val films = Files.createTempDirectory("films-corrupt-multi").also {
            film(it, "Cartoon (2010)", "G")
        }
        try {
            val (filmLibId, filmItemId) = TestServer(data, listOf(LocalMetadataPlugin(), UsersPlugin(profiles = false))).use { s ->
                s.setupOwner()
                val filmLib = runBlocking {
                    s.server.ensureLibrary("Films", LibraryKind.MOVIES, films.toString()).also { s.server.libraries.scan(it.id) }
                }
                assertEquals(201, s.send(UsersApi.BASE, "POST", NewUser("Kid1", "kid1-pass-123", listOf(filmLib.id), maxAge = 10).json()).statusCode())
                assertEquals(201, s.send(UsersApi.BASE, "POST", NewUser("Kid2", "kid2-pass-123", listOf(filmLib.id), maxAge = 7).json()).statusCode())
                val itemId = s.send("${ApiV1.ITEMS}?library=${filmLib.id}").body().decode<ItemList>().items.single().id
                filmLib.id to itemId
            }

            // Corrupt rules.json before first restart
            Files.writeString(data.resolve("plugins/users/rules.json"), """{"2":{"libraries":[1""")

            val plugin1 = UsersPlugin(profiles = false)
            TestServer(data, listOf(LocalMetadataPlugin(), plugin1)).use { s ->
                assertTrue(plugin1.rulesUnreadable)
                val ownerToken = s.send(ApiV1.LOGIN, "POST", Credentials("owner", "secret-pass").json()).body().decode<Session>().token
                s.token = ownerToken
                val users = s.send(UsersApi.BASE).body().decode<UserList>().users
                val kid1Id = users.single { it.name == "Kid1" }.id

                // Update only Kid1; Kid2 must remain locked closed
                assertEquals(200, s.send(UsersApi.user(kid1Id), "PUT", UserUpdate(listOf(filmLibId), 10, blockUnrated = false).json()).statusCode())
                assertFalse(plugin1.rulesUnreadable)

                val kid1Token = s.send(ApiV1.LOGIN, "POST", Credentials("Kid1", "kid1-pass-123").json()).body().decode<Session>().token
                s.token = kid1Token
                assertEquals(listOf("Films"), s.send(ApiV1.LIBRARIES).body().decode<LibraryList>().libraries.map { it.name })
                assertEquals(listOf("Cartoon"), s.send("${ApiV1.ITEMS}?library=$filmLibId").body().decode<ItemList>().items.map { it.title })

                val kid2Token = s.send(ApiV1.LOGIN, "POST", Credentials("Kid2", "kid2-pass-123").json()).body().decode<Session>().token
                s.token = kid2Token
                assertTrue(s.send("${ApiV1.LIBRARIES}?include=photos").body().decode<LibraryList>().libraries.isEmpty())
                assertEquals(404, s.send("${ApiV1.ITEMS}?library=$filmLibId").statusCode())
                assertEquals(404, s.send(ApiV1.item(filmItemId)).statusCode())
            }

            // Second restart: Kid2 must STILL stay locked closed until owner explicitly saves Kid2
            val plugin2 = UsersPlugin(profiles = false)
            TestServer(data, listOf(LocalMetadataPlugin(), plugin2)).use { s ->
                assertFalse(plugin2.rulesUnreadable)
                val kid2Token = s.send(ApiV1.LOGIN, "POST", Credentials("Kid2", "kid2-pass-123").json()).body().decode<Session>().token
                s.token = kid2Token
                assertTrue(s.send("${ApiV1.LIBRARIES}?include=photos").body().decode<LibraryList>().libraries.isEmpty())
                assertEquals(404, s.send("${ApiV1.ITEMS}?library=$filmLibId").statusCode())
                assertEquals(404, s.send(ApiV1.item(filmItemId)).statusCode())

                val ownerToken = s.send(ApiV1.LOGIN, "POST", Credentials("owner", "secret-pass").json()).body().decode<Session>().token
                s.token = ownerToken
                val kid2Id = s.send(UsersApi.BASE).body().decode<UserList>().users.single { it.name == "Kid2" }.id
                assertEquals(200, s.send(UsersApi.user(kid2Id), "PUT", UserUpdate(listOf(filmLibId), 7, blockUnrated = false).json()).statusCode())

                s.token = kid2Token
                assertEquals(listOf("Films"), s.send(ApiV1.LIBRARIES).body().decode<LibraryList>().libraries.map { it.name })
                assertEquals(listOf("Cartoon"), s.send("${ApiV1.ITEMS}?library=$filmLibId").body().decode<ItemList>().items.map { it.title })
            }
        } finally {
            data.toFile().deleteRecursively()
            films.toFile().deleteRecursively()
        }
    }
}
