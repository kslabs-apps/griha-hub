package com.ks.streamflix.mac

import com.ks.streamflix.browserremote.browserRemotePlugins
import com.ks.streamflix.plugins.backup.BackupPlugin
import com.ks.streamflix.plugins.documents.DocumentsPlugin
import com.ks.streamflix.plugins.folderwatch.FolderWatchPlugin
import com.ks.streamflix.plugins.frameposters.FramePostersPlugin
import com.ks.streamflix.plugins.localmetadata.LocalMetadataPlugin
import com.ks.streamflix.plugins.mediainfo.MediaInfoPlugin
import com.ks.streamflix.plugins.networkadmin.NetworkAdminPlugin
import com.ks.streamflix.plugins.offline.OfflinePlugin
import com.ks.streamflix.plugins.photos.PhotosPlugin
import com.ks.streamflix.plugins.playbackmarks.PlaybackMarksPlugin
import com.ks.streamflix.plugins.problems.ProblemsPlugin
import com.ks.streamflix.plugins.qrpairing.QrPairingPlugin
import com.ks.streamflix.plugins.remoteaccess.RemoteAccessPlugin
import com.ks.streamflix.plugins.songs.SongsPlugin
import com.ks.streamflix.plugins.subtitles.SubtitlesPlugin
import com.ks.streamflix.plugins.tmdb.TmdbPlugin
import com.ks.streamflix.plugins.transcode.TranscodePlugin
import com.ks.streamflix.plugins.users.UsersPlugin
import com.ks.streamflix.plugins.watchstate.WatchStatePlugin
import com.ks.streamflix.plugins.web.WebPlugin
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
        val plugins = listOf(
            WebPlugin(), WatchStatePlugin(),
            LocalMetadataPlugin(), TmdbPlugin(), FramePostersPlugin(), PhotosPlugin(), SongsPlugin(),
            DocumentsPlugin(), MediaInfoPlugin(), SubtitlesPlugin(), TranscodePlugin(),
            UsersPlugin(), QrPairingPlugin(), NetworkAdminPlugin(), FolderWatchPlugin(),
            BackupPlugin(), OfflinePlugin(), ProblemsPlugin(), RemoteAccessPlugin(), PlaybackMarksPlugin(),
        ) + browserRemotePlugins()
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
