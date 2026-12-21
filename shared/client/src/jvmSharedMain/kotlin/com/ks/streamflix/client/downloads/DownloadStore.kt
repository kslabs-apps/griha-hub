package com.ks.streamflix.client.downloads

import com.ks.streamflix.api.ApiV1
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.OfflineCaps
import com.ks.streamflix.api.OfflineExpiry
import com.ks.utility.file.FileResult
import com.ks.utility.file.crypto.ChunkedAesGcm
import com.ks.utility.file.crypto.KeyWrapper
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Base64
import javax.crypto.SecretKey

@Serializable
internal data class StoredFile(
    val item: Item,
    val title: String,
    val size: Long,
    val version: Long,
    val container: String,
    /** A random name in `files`, and this file's own key, wrapped by the device's key. */
    val name: String,
    val key: String,
    val done: Long = 0,
    val complete: Boolean = false,
    val positionMs: Long = 0,
    val artist: String? = null,
    val album: String? = null,
)

@Serializable
internal data class StoredPoster(val name: String, val key: String)

@Serializable
internal data class StoredRecord(
    val id: String,
    val server: String,
    val profile: Long,
    /** When that profile was added, from the check-in: another one later under the same ID gets nothing. 0: not known. */
    val profileCreated: Long = 0,
    val kind: DownloadKind,
    val key: String,
    val title: String,
    val subtitle: String = "",
    val files: List<StoredFile>,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val problem: DownloadProblem? = null,
    val addedAt: Long = 0,
    val poster: StoredPoster? = null,
)

/** What a server's last check-in said. [seen] is the latest time this device has shown, against a clock set back. */
@Serializable
internal data class StoredServer(
    val caps: OfflineCaps = OfflineCaps(),
    val expiry: OfflineExpiry = OfflineExpiry(),
    val lastCheckIn: Long = 0,
    val seen: Long = 0,
    val name: String = "",
)

/** A profile with downloads: its name, and what checks its PIN without the server. */
@Serializable
internal data class StoredProfile(
    val name: String = "",
    val salt: String? = null,
    val verifier: String? = null,
    val failures: Int = 0,
    val notBefore: Long = 0,
)

@Serializable
internal data class StoredDownloads(
    val records: List<StoredRecord> = emptyList(),
    val servers: Map<String, StoredServer> = emptyMap(),
    /** By `server|profile`. */
    val profiles: Map<String, StoredProfile> = emptyMap(),
)

/**
 * The downloads folder, in the app's private storage: `files/` with one encrypted file per download,
 * and the records, encrypted too (no title is ever on the disk in the clear). The records' key and
 * each file's key are wrapped by [wrapper], whose own key is in the OS's secure store.
 */
internal class DownloadStore(val folder: Path, private val wrapper: () -> KeyWrapper) {
    private val index = folder.resolve("index.ksenc")
    private val indexKey = folder.resolve("index.key")
    val files: Path = folder.resolve("files")

    private val wrapping by lazy { wrapper() }
    private var key: SecretKey? = null

    /** The records; null when they are there but cannot be read (the device's key is gone or damaged). */
    fun load(): StoredDownloads? {
        if (!Files.exists(index)) return StoredDownloads()
        return runCatching {
            val key = unwrap(Files.readAllBytes(indexKey)) ?: return null
            this.key = key
            val bytes = (ChunkedAesGcm.decryptToBytes(index, key) as? FileResult.Success)?.value ?: return null
            ApiV1.json.decodeFromString<StoredDownloads>(bytes.decodeToString())
        }.getOrNull()
    }

    fun save(data: StoredDownloads) {
        Files.createDirectories(files)
        val key = key ?: newKey().also { (made, wrapped) ->
            Files.write(indexKey, wrapped)
            this.key = made
        }.first
        val bytes = ApiV1.json.encodeToString(data).encodeToByteArray()
        val part = folder.resolve("index.new")
        val result = ChunkedAesGcm.encrypt(bytes.inputStream(), part, key)
        if (result !is FileResult.Success) throw IOException("The download records could not be written")
        runCatching { Files.move(part, index, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            .getOrElse { Files.move(part, index, StandardCopyOption.REPLACE_EXISTING) }
    }

    /** A new random key and its wrapped form. */
    fun newKey(): Pair<SecretKey, ByteArray> {
        val key = ChunkedAesGcm.generateKey()
        val wrapped = (ChunkedAesGcm.wrapKey(key, wrapping) as? FileResult.Success)?.value ?: throw IOException("The device's secure store is not available")
        return key to wrapped
    }

    private fun unwrap(wrapped: ByteArray): SecretKey? = (ChunkedAesGcm.unwrapKey(wrapped, wrapping) as? FileResult.Success)?.value

    fun unwrap(wrapped: String): SecretKey? = runCatching { unwrap(Base64.getDecoder().decode(wrapped)) }.getOrNull()

    fun path(name: String): Path = files.resolve(name)

    /** Removes a file and its part. */
    fun delete(name: String) {
        Files.deleteIfExists(path(name))
        Files.deleteIfExists(path("$name.part"))
    }

    /** Removes what no record names (a crash between a delete and its record). */
    fun sweep(keep: Set<String>) {
        if (!Files.isDirectory(files)) return
        Files.newDirectoryStream(files).use { all ->
            all.forEach { if (it.fileName.toString().removeSuffix(".part") !in keep) Files.deleteIfExists(it) }
        }
    }

    /** Everything: the records, their key and every file. */
    fun clear() {
        sweep(emptySet())
        listOf(index, indexKey, folder.resolve("index.new")).forEach { Files.deleteIfExists(it) }
        key = null
    }
}
