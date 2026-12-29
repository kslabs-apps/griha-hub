package com.ks.streamflix.mac

import com.ks.streamflix.server.ServerConfig
import com.ks.streamflix.server.StreamflixServer
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking

/** Page 60 Part 1 #5: every `/plugins/...` link on the real dashboard must answer HTTP 200 with an `<h1>` heading. */
class DashboardLinksTest {
    @Test fun everyPluginLinkOnTheDashboardAnswers200WithHeading() {
        val dir = Files.createTempDirectory("sf-mac-dash-links")
        val plugins = macServerPlugins(discoveryPort = null)
        try {
            StreamflixServer(
                ServerConfig(dir, port = 0, host = "127.0.0.1", name = "test", passwordIterations = 1_000),
                plugins,
            ).use { server ->
                val base = "http://127.0.0.1:${server.start().local}"
                val session = runBlocking {
                    server.auth.createOwner("owner", "secret-pass")
                    server.auth.ownerSession()
                }
                val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()
                fun get(path: String) = http.send(
                    HttpRequest.newBuilder(URI("$base$path"))
                        .header("Cookie", "sf_session=$session")
                        .header("Accept-Language", "en")
                        .GET().build(),
                    HttpResponse.BodyHandlers.ofString(),
                )
                val dash = get("/")
                assertEquals(200, dash.statusCode())
                val links = Regex("""href="(/plugins/[^"#]+)"""").findAll(dash.body())
                    .map { it.groupValues[1] }
                    .distinct()
                    .toList()
                assertTrue(links.isNotEmpty(), "Expected plugin links on the dashboard")
                assertTrue("/plugins/problems" in links, "Expected /plugins/problems link on the dashboard, got: $links")
                for (path in links) {
                    val res = get(path)
                    assertEquals(200, res.statusCode(), "Dashboard link $path returned ${res.statusCode()}")
                    assertTrue("<h1" in res.body(), "Dashboard link $path has no <h1> heading")
                }
            }
        } finally {
            dir.toFile().deleteRecursively()
        }
    }
}
