package com.ks.streamflix.plugins.users

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.ProfilesApi
import com.ks.streamflix.api.UserList
import com.ks.streamflix.api.UserSettings
import com.ks.streamflix.api.UsersApi
import com.ks.streamflix.server.TestServer
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The dashboard's one boxed profile form (D73): picture, names, choices and Save, sent together. */
class ProfileFormTest {
    private val csrf = "abcdefghijklmnopqrstuvwx"
    private val edge = "----sfProfileForm"
    private fun TestServer.cookies() = mapOf("Cookie" to "sf_session=$token; sf_csrf=$csrf", "Accept-Language" to "en")
    private fun TestServer.users() = ApiV1.json.decodeFromString<UserList>(send(UsersApi.BASE).body()).users
    private fun TestServer.user(name: String): UserSettings = users().single { it.name == name }
    private fun TestServer.page(query: String = "") = send("/plugins/users$query", headers = cookies()).body()

    /** A wide picture: red, then blue in the middle square, then red. The middle is what is kept. */
    private fun wide(): ByteArray {
        val img = BufferedImage(300, 100, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = Color.RED
        g.fillRect(0, 0, 300, 100)
        g.color = Color.BLUE
        g.fillRect(100, 0, 100, 100)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(img, "png", it) }.toByteArray()
    }

    private fun TestServer.submit(action: String, fields: List<Pair<String, String>>, picture: ByteArray = ByteArray(0), token: String = csrf): HttpResponse<String> {
        val body = ByteArrayOutputStream()
        (listOf("csrf" to token) + fields).forEach { (name, value) ->
            body.write("--$edge\r\nContent-Disposition: form-data; name=\"$name\"\r\n\r\n$value\r\n".toByteArray())
        }
        // A browser sends the file part also when no file was chosen.
        val file = if (picture.isEmpty()) "" else "me.png"
        body.write("--$edge\r\nContent-Disposition: form-data; name=\"avatar\"; filename=\"$file\"\r\nContent-Type: image/png\r\n\r\n".toByteArray())
        body.write(picture)
        body.write("\r\n--$edge--\r\n".toByteArray())
        val request = HttpRequest.newBuilder(URI("$base/plugins/users/$action")).header("Cookie", cookies().getValue("Cookie"))
            .header("Content-Type", "multipart/form-data; boundary=$edge").POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build()
        return http.send(request, HttpResponse.BodyHandlers.ofString())
    }

    private fun HttpResponse<String>.to() = headers().firstValue("Location").orElse("status ${statusCode()}")

    @Test fun aProfileIsAddedAndChangedWithItsPictureAndNamesAndReadBackAfterARestart() {
        val data = Files.createTempDirectory("sf-form")
        fun plugins() = listOf(UsersPlugin(true, pinIterations = 1_000))
        var id = 0L
        var version = ""
        TestServer(data, plugins()).use { s ->
            s.setupOwner()
            val added = s.submit("add", listOf("name" to "Asha", "maxAge" to "10", "allLibraries" to "on", "preset" to "", "displayName.hi" to "आशा", "displayName.sa" to " आशा देवी ", "pin" to "4321"), wide())
            assertEquals("/plugins/users?saved=added", added.to())
            val asha = s.user("Asha")
            id = asha.id
            version = assertNotNull(asha.avatar)
            assertTrue(version.startsWith("img-"), version)
            assertEquals(mapOf("hi" to "आशा", "sa" to "आशा देवी"), asha.displayNames)
            assertEquals(10, asha.maxAge)

            // A save with no new picture keeps it.
            assertEquals("/plugins/users?saved=updated", s.submit("update", listOf("id" to "$id", "name" to "Asha", "maxAge" to "10", "allLibraries" to "on", "preset" to "")).to())
            assertEquals(version, s.user("Asha").avatar)
            assertEquals(mapOf("hi" to "आशा", "sa" to "आशा देवी"), s.user("Asha").displayNames, "fields not sent stay")
        }
        TestServer(data, plugins()).use { s ->
            s.token = s.server.ownerSession()
            val asha = s.user("Asha")
            assertEquals(version, asha.avatar)
            assertEquals("आशा देवी", asha.displayNames["sa"])
            val kept = ImageIO.read(ByteArrayInputStream(s.bytes(ProfilesApi.avatar(id)).body()))
            assertEquals(256 to 256, kept.width to kept.height)
            for (x in listOf(8, 128, 247)) Color(kept.getRGB(x, 128)).let { assertTrue(it.blue > 200 && it.red < 60, "the middle square only: $it at $x") }

            val row = s.page()
            assertContains(row, "${ProfilesApi.avatar(id)}?v=$version")
            assertContains(row, "<span class=alt lang=sa>आशा देवी</span>")
            assertContains(row, "<span class=pill>Kids</span><span class=pill>PIN</span>")
            assertTrue(row.indexOf(">Asha<") < row.indexOf("?add=1"), "Add comes last")
            assertFalse("?profile=" in row, "a profile opens in Edit profiles mode")
            assertContains(s.page("?edit=1"), "href=\"/plugins/users?profile=$id\"")
            val form = s.page("?profile=$id")
            assertContains(form, "<form method=post action=\"/plugins/users/update\" enctype=\"multipart/form-data\" class=box><input type=hidden name=csrf")
            assertContains(form, "value=\"आशा देवी\"")
            assertContains(form, "<option value=\"10\" selected>Kids: up to 10 years</option>")
            assertContains(form, "<option value=\"none\">Initials only</option>")
            assertContains(form, "Delete profile")
            assertContains(form, "});})();(()=>{var f=", message = "the two scripts are two statements")
            assertContains(s.page("?add=1"), "action=\"/plugins/users/add\"")

            // The drop-down: a colour, then initials only.
            val same = listOf("id" to "$id", "name" to "Asha", "allLibraries" to "on")
            s.submit("update", same + ("preset" to "preset:teal"))
            assertEquals("preset:teal", s.user("Asha").avatar)
            s.submit("update", same + ("preset" to "none"))
            assertNull(s.user("Asha").avatar)
        }
    }

    @Test fun aRefusedFormChangesNothingAndComesBack() = TestServer(plugins = listOf(UsersPlugin(true, pinIterations = 1_000))).use { s ->
        s.setupOwner()
        assertEquals("/plugins/users?saved=added", s.submit("add", listOf("name" to "Asha", "allLibraries" to "on")).to())
        val id = s.user("Asha").id
        val change = listOf("id" to "$id", "name" to "Meera", "maxAge" to "7", "allLibraries" to "on")

        assertEquals("/plugins/users?error=profiles.error.avatarFormat&profile=$id", s.submit("update", change, "not a picture".toByteArray()).to())
        assertEquals("/plugins/users?error=users.error.displayName&profile=$id", s.submit("update", change + ("displayName.sa" to "क".repeat(61)), wide()).to())
        assertEquals("/plugins/users?error=profiles.error.pinFormat&profile=$id", s.submit("update", change + ("pin" to "12"), wide()).to())
        assertEquals("/plugins/users?error=profiles.error.avatarTooLarge&profile=$id", s.submit("update", change, ByteArray(Avatars.MAX_BYTES + 10)).to())
        assertEquals("/plugins/users?error=profiles.error.avatarFormat&add=1", s.submit("add", listOf("name" to "Ravi"), "no".toByteArray()).to())
        assertEquals(403, s.submit("update", change, wide(), token = "another-token-entirely-x").statusCode())

        assertEquals(listOf("owner", "Asha"), s.users().map { it.name })
        assertNull(s.user("Asha").avatar)
        assertNull(s.user("Asha").maxAge)
    }
}
