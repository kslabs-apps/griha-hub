package com.ks.streamflix.plugins.users

import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.plugins.backup.BackupPlugin
import com.ks.streamflix.plugins.offline.OfflinePlugin
import com.ks.streamflix.plugins.remoteaccess.RemoteAccessPlugin
import com.ks.streamflix.plugins.web.WebPlugin
import com.ks.streamflix.server.TestServer
import com.ks.streamflix.server.mediaFolder
import kotlinx.coroutines.runBlocking
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFalse

/**
 * The dashboard, Profiles and Edit profile pages of a seeded test server, saved with their pictures
 * inlined to `build/dashboard-pages/`, so they can be opened or screenshot as files.
 */
class DashboardPagesTest {
    private fun picture(): ByteArray {
        val img = BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color(0x7DD3FC)
        g.fillRect(0, 0, 256, 256)
        g.color = Color(0xF59E0B)
        g.fillOval(68, 48, 120, 120)
        g.color = Color(0x166534)
        g.fillOval(-20, 180, 300, 160)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    @Test fun thePagesOfASeededServerAreSaved() {
        val out = Files.createDirectories(Path.of("build/dashboard-pages"))
        TestServer(plugins = listOf(WebPlugin(), UsersPlugin(true, pinIterations = 1_000), BackupPlugin(true), RemoteAccessPlugin(true, true), OfflinePlugin())).use { s ->
            s.setupOwner()
            val auth = s.server.auth
            val kid = runBlocking {
                val libraries = s.server.libraries
                for ((name, kind, file) in listOf(Triple("Family Films", LibraryKind.MOVIES, "The Long Road (2019).mp4"), Triple("Songs", LibraryKind.SONGS, "Morning.mp3"))) {
                    libraries.scan(libraries.addLibrary(name, kind, listOf(mediaFolder(file to 100).toString())).id)
                }
                val kid = auth.addUser("Asha", "password-123").id
                auth.addUser("Ravi Kumar", "password-123")
                auth.addUser("Grandmother", "password-123")
                auth.addDevice(1, "Living room TV")
                auth.addDevice(kid, "Asha’s tablet")
                kid
            }
            val csrf = "abcdefghijklmnopqrstuvwx"
            val cookie = "sf_session=${s.token}; sf_csrf=$csrf"
            fun put(id: Long, type: String, body: ByteArray) {
                val request = java.net.http.HttpRequest.newBuilder(java.net.URI("${s.base}${ProfilesApi.avatar(id)}"))
                    .header("Authorization", "Bearer ${s.token}").header("Content-Type", type)
                    .PUT(java.net.http.HttpRequest.BodyPublishers.ofByteArray(body)).build()
                check(s.http.send(request, java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode() == 200)
            }
            put(kid, "image/png", picture())
            check(s.send(ProfilesApi.pin(kid), "PUT", """{"pin":"4321"}""").statusCode() == 204)
            check(s.send("${com.ks.streamflix.api.UsersApi.BASE}/$kid", "PUT", """{"maxAge":10,"displayNames":{"hi":"आशा","sa":"आशा देवी"}}""").statusCode() == 200)

            fun inlined(html: String) = Regex("src=\"(/api/[^\"]+)\"").replace(html) {
                val image = s.bytes(it.groupValues[1], mapOf("Cookie" to cookie))
                check(image.statusCode() == 200) { "${image.statusCode()} ${it.groupValues[1]}" }
                "src=\"data:${image.headers().firstValue("Content-Type").get()};base64,${Base64.getEncoder().encodeToString(image.body())}\""
            }
            for (lang in listOf("en", "hi")) {
                for ((name, path) in listOf("dashboard" to "/", "profiles" to "/plugins/users", "edit-profiles" to "/plugins/users?edit=1", "edit-profile" to "/plugins/users?profile=$kid")) {
                    val page = s.send(path, headers = mapOf("Cookie" to cookie, "Accept-Language" to lang))
                    check(page.statusCode() == 200) { "$path: ${page.statusCode()}" }
                    // This computer's temporary folders are not part of the picture.
                    val html = inlined(page.body()).replace(Regex("(/private)?/(var|tmp)/[^<\"]*sf-media\\d+"), "/Volumes/Media")
                    assertFalse("src=\"/api/" in html || "sf-media" in html)
                    assertContains(html, "<html lang=$lang>")
                    // Each linked device leads to its offline downloads, and clearing is one drop-down away.
                    if (name == "dashboard") listOf("/plugins/offline/devices/", "/plugins/backup/clear").forEach { assertContains(html, it) }
                    Files.writeString(out.resolve("$name-$lang.html"), html)
                }
            }
        }
    }
}
