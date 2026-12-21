package com.ks.streamflix.client.downloads

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** One answer to a download request: [status], the `Content-Range` header and the body. */
class DownloadStream(val status: Int, val contentRange: String?, val body: InputStream, private val done: () -> Unit) : AutoCloseable {
    override fun close() {
        runCatching { body.close() }
        done()
    }
}

/** Fetches a file from the server, from byte [from] on. Throws IOException when it cannot be reached. */
fun interface DownloadSource {
    fun open(url: String, headers: Map<String, String>, from: Long): DownloadStream
}

/**
 * Over [HttpURLConnection]. [connect] gives the connection that trusts the paired server's key and no
 * other: on Android the pinning is installed for every connection, the desktop client passes its own.
 */
class HttpDownloadSource(private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }) : DownloadSource {
    override fun open(url: String, headers: Map<String, String>, from: Long): DownloadStream {
        val connection = connect(URL(url))
        connection.connectTimeout = 15_000
        connection.readTimeout = 60_000
        // The credential goes to the server asked and nowhere it might point to.
        connection.instanceFollowRedirects = false
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        // The sizes are of the file itself.
        connection.setRequestProperty("Accept-Encoding", "identity")
        if (from > 0) connection.setRequestProperty("Range", "bytes=$from-")
        val status = connection.responseCode
        val body = (if (status < 400) connection.inputStream else connection.errorStream) ?: ByteArray(0).inputStream()
        return DownloadStream(status, connection.getHeaderField("Content-Range"), body) { connection.disconnect() }
    }
}
