package com.ks.streamflix.plugins.offline

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.DeviceProfiles
import com.ks.streamflix.api.ItemList
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.NewUser
import com.ks.streamflix.api.OfflineApi
import com.ks.streamflix.api.OfflineExpiry
import com.ks.streamflix.api.OfflineFileList
import com.ks.streamflix.api.OfflinePolicy
import com.ks.streamflix.api.OfflineUnit
import com.ks.streamflix.api.ProfileSelect
import com.ks.streamflix.api.ProfileSession
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.UserSettings
import com.ks.streamflix.api.UsersApi
import com.ks.streamflix.plugins.users.UsersPlugin
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import com.ks.streamflix.server.plugin.DevicePage
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OfflinePluginTest {
    private var now = 1_000_000L

    private fun server(data: java.nio.file.Path = Files.createTempDirectory("sf-offline")) =
        TestServer(data, plugins = listOf(UsersPlugin(true, pinIterations = 1_000), OfflinePlugin { now }))

    private class Device(val server: TestServer, val id: Long, val credential: String) {
        private val client = server.pinnedClient()
        var session: String? = null

        fun send(path: String, method: String = "GET", json: String? = null): HttpResponse<String> {
            val b = HttpRequest.newBuilder(URI("${server.networkBase}$path")).header("Authorization", "Bearer $credential")
            session?.let { b.header(ProfilesApi.SESSION_HEADER, it) }
            if (json != null) b.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(json))
            else b.method(method, HttpRequest.BodyPublishers.noBody())
            return client.send(b.build(), HttpResponse.BodyHandlers.ofString())
        }

        fun choose(profile: Long) {
            val r = send(ProfilesApi.session(profile), "POST", ApiV1.json.encodeToString(ProfileSelect(null)))
            assertEquals(200, r.statusCode(), r.body())
            session = ApiV1.json.decodeFromString<ProfileSession>(r.body()).token
        }

        fun policy() = ApiV1.json.decodeFromString<OfflinePolicy>(send(OfflineApi.POLICY).body())
    }

    private fun TestServer.device(userId: Long): Device {
        val (id, credential) = runBlocking { server.auth.addDevice(userId, "Phone") }
        return Device(this, id, credential)
    }

    private fun TestServer.ownerId() = runBlocking { server.auth.users().first { it.owner }.id }

    private fun TestServer.page(device: Long) = send("/plugins/offline/devices/$device")

    private fun TestServer.save(device: Long, fields: String, csrf: Boolean = true): HttpResponse<String> {
        val got = page(device)
        val token = Regex("name=csrf value=\"([^\"]+)\"").find(got.body())!!.groupValues[1]
        val cookie = got.headers().firstValue("set-cookie").map { it.substringBefore(';') }.orElse("")
        val b = HttpRequest.newBuilder(URI("$base/plugins/offline/devices/$device"))
            .header("Authorization", "Bearer ${this.token}").header("Content-Type", "application/x-www-form-urlencoded")
            .header("Cookie", cookie)
            .POST(HttpRequest.BodyPublishers.ofString(if (csrf) "csrf=$token&$fields" else fields))
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString())
    }

    private val defaults = "movies=5&seasons=5&albums=5&documents=10&expiry=30d&amount=30&unit=DAYS"

    @Test fun aDeviceChecksInAndGetsTheDefaults() = server().use { s ->
        s.setupOwner()
        val phone = s.device(s.ownerId())
        val policy = phone.policy()
        assertEquals(listOf(5, 5, 5, 10), listOf(policy.caps.movies, policy.caps.seasons, policy.caps.albums, policy.caps.documents))
        assertEquals(OfflineExpiry(amount = 30, unit = OfflineUnit.DAYS), policy.expiry)
        assertTrue(s.ownerId() in policy.profiles)
        assertTrue("Last check-in" in s.page(phone.id).body())
    }

    @Test fun onlyAPairedDeviceChecksInAndARevokedOneIsRefused() = server().use { s ->
        s.setupOwner()
        val phone = s.device(s.ownerId())
        // The owner's session on this computer is not a device, and nobody at all is nobody.
        assertEquals(401, s.send(OfflineApi.POLICY).statusCode())
        assertEquals(200, phone.send(OfflineApi.POLICY).statusCode())
        runBlocking { s.server.auth.revokeDevice(phone.id) }
        assertEquals(401, phone.send(OfflineApi.POLICY).statusCode())
        assertEquals(404, s.page(phone.id).statusCode())
    }

    @Test fun sizesFollowTheProfilesAccessRules() = server().use { s ->
        s.setupOwner()
        val (films, other) = runBlocking {
            listOf(
                s.server.ensureLibrary("Films", LibraryKind.MOVIES, mediaFolder("a.mp4" to 1000).toString()),
                s.server.ensureLibrary("Other", LibraryKind.MOVIES, mediaFolder("b.mp4" to 2000).toString()),
            ).onEach { s.server.libraries.scan(it.id) }
        }
        fun itemOf(library: Long) = ApiV1.json.decodeFromString<ItemList>(s.send("${ApiV1.ITEMS}?library=$library").body()).items.single().id
        val allowed = itemOf(films.id)
        val hidden = itemOf(other.id)
        val kid = ApiV1.json.decodeFromString<UserSettings>(
            s.send(UsersApi.BASE, "POST", ApiV1.json.encodeToString(NewUser("Kid", "kid-pass-123", listOf(films.id)))).body(),
        ).id
        val phone = s.device(s.ownerId())
        // No profile chosen yet: nothing about any file.
        assertEquals(403, phone.send("${OfflineApi.FILES}?ids=$allowed").statusCode())
        assertEquals(204, s.send(ProfilesApi.device(phone.id), "PUT", ApiV1.json.encodeToString(DeviceProfiles(listOf(kid)))).statusCode())
        phone.choose(kid)
        val files = ApiV1.json.decodeFromString<OfflineFileList>(phone.send("${OfflineApi.FILES}?ids=$allowed").body()).files
        assertEquals(1000, files.single().size)
        assertEquals(404, phone.send("${OfflineApi.FILES}?ids=$hidden").statusCode())
        assertEquals(404, phone.send("${OfflineApi.FILES}?ids=$allowed,$hidden").statusCode())
        assertEquals(400, phone.send("${OfflineApi.FILES}?ids=").statusCode())
        // The owner's session on this computer is not a device.
        assertEquals(403, s.send("${OfflineApi.FILES}?ids=$allowed").statusCode())
    }

    @Test fun theAdministratorSetsCapsAndExpiryPerDeviceAndTheyAreKept() {
        val data = Files.createTempDirectory("sf-offline")
        var credential = ""
        var id = 0L
        server(data).use { s ->
            s.setupOwner()
            val phone = s.device(s.ownerId())
            val tablet = s.device(s.ownerId())
            credential = phone.credential
            id = phone.id
            assertEquals(302, s.save(phone.id, "movies=2&seasons=1&albums=0&documents=25&expiry=custom&amount=6&unit=WEEKS").statusCode())
            val policy = phone.policy()
            assertEquals(2, policy.caps.movies)
            assertEquals(0, policy.caps.albums)
            assertEquals(OfflineExpiry(amount = 6, unit = OfflineUnit.WEEKS), policy.expiry)
            // Each device has its own.
            assertEquals(5, tablet.policy().caps.movies)
            for ((choice, expected) in listOf(
                "3m" to OfflineExpiry(amount = 3, unit = OfflineUnit.MONTHS),
                "1y" to OfflineExpiry(amount = 1, unit = OfflineUnit.YEARS),
                "never" to OfflineExpiry(never = true),
            )) {
                s.save(phone.id, defaults.replace("expiry=30d", "expiry=$choice"))
                assertEquals(expected, phone.policy().expiry)
            }
            s.save(phone.id, "movies=3&seasons=5&albums=5&documents=10&expiry=custom&amount=999&unit=YEARS")
            for (bad in listOf("amount=0", "amount=1000", "amount=x")) {
                val r = s.save(phone.id, "movies=9&seasons=5&albums=5&documents=10&expiry=custom&$bad&unit=DAYS")
                assertTrue("error" in r.headers().firstValue("location").orElse(""), bad)
            }
            assertEquals(3, phone.policy().caps.movies)
            assertEquals(403, s.save(phone.id, defaults, csrf = false).statusCode())
        }
        server(data).use { s ->
            val again = Device(s, id, credential)
            assertEquals(3, again.policy().caps.movies)
        }
    }

    @Test fun theAdministrationIsOnlyOnTheServerComputer() = server().use { s ->
        s.setupOwner()
        val phone = s.device(s.ownerId())
        assertTrue(phone.send("/plugins/offline/devices/${phone.id}").statusCode() in listOf(403, 404))
        s.token = null
        assertEquals(302, s.page(phone.id).statusCode())
    }

    @Test fun theDashboardCanFindTheDevicesPageAndABackupKeepsTheRules() {
        assertEquals("/plugins/offline/devices/7", DevicePage("offline.device.link", OfflinePage.PATH).pathFor(7))
        val dir = Files.createTempDirectory("sf-offline-stored")
        val stored = OfflinePlugin().storedData(dir, null)
        assertEquals(listOf("offline.json"), stored.settings.map { it.file })
    }
}
