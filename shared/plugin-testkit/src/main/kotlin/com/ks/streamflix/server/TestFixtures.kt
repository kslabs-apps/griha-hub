package com.ks.streamflix.server

import java.nio.file.Files
import java.nio.file.Path
import kotlin.random.Random

/**
 * A measured value, reported by the build's `measurements` task and never failing it
 * (specs/quality-budgets.md). Without Gradle it is only printed.
 */
object Measurement {
    fun record(name: String, value: String) {
        println("measured $name: $value")
        val dir = System.getProperty("measurements.dir") ?: return
        Files.createDirectories(Path.of(dir))
        Files.writeString(Path.of(dir, "$name.txt"), value)
    }
}

/** A folder of fake videos: files of random bytes with media names. */
fun mediaFolder(vararg files: Pair<String, Int>): Path {
    val root = Files.createTempDirectory("sf-media")
    files.forEach { (name, size) ->
        val file = root.resolve(name)
        Files.createDirectories(file.parent)
        Files.write(file, Random(name.hashCode()).nextBytes(size))
    }
    return root
}

/**
 * A TLS context that accepts exactly the server whose certificate's public key hashes to [pinnedId].
 * An X509ExtendedTrustManager, so the JDK adds no host-name check of its own: the pin replaces it.
 */
fun pinnedContext(pinnedId: String): javax.net.ssl.SSLContext {
    val trust = object : javax.net.ssl.X509ExtendedTrustManager() {
        private fun check(chain: Array<java.security.cert.X509Certificate>) {
            val id = java.security.MessageDigest.getInstance("SHA-256").digest(chain[0].publicKey.encoded).joinToString("") { "%02x".format(it) }
            if (id != pinnedId) throw java.security.cert.CertificateException("not the paired server")
        }
        override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = check(chain)
        override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String, socket: java.net.Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String, engine: javax.net.ssl.SSLEngine?) = check(chain)
        override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) = throw java.security.cert.CertificateException("no client certificates")
        override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String, socket: java.net.Socket?) = throw java.security.cert.CertificateException("no client certificates")
        override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String, engine: javax.net.ssl.SSLEngine?) = throw java.security.cert.CertificateException("no client certificates")
        override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
    }
    return javax.net.ssl.SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), java.security.SecureRandom()) }
}
