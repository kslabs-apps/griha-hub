package com.ks.streamflix.plugins.backup

import com.ks.streamflix.server.plugin.Clearing
import com.ks.streamflix.server.plugin.Core
import com.ks.streamflix.server.plugin.DataFolder
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

/** What happened to a server reset at this start. */
internal enum class ResetOutcome {
    DONE,
    /** The backup that goes first could not be made, so nothing was removed. */
    NOT_BACKED_UP,
}

/**
 * Clearing data (specs/backup-restore.md, "Clearing data"). `clear.json` records a confirmed clear until
 * it is done, so an interruption is finished at the next start. Devices and profiles are cleared while
 * the server runs ([clearNow]); a reset removes the server's records at the next start, before anything
 * opens them ([resetAtStart]). Media files and library folders are never touched.
 */
internal class Clearer(private val folder: DataFolder, private val backups: Backups) {
    private companion object {
        /** What the server core and the plugins write outside [DataFolder.stored]: their whole folder. */
        const val PLUGINS = "plugins"
    }

    /** [backup]: a kept backup goes first. [deleting]: it was made and removing has begun. */
    @Serializable
    private data class Journal(val what: String, val backup: Boolean = true, val deleting: Boolean = false)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val file = folder.dir.resolve("clear.json")

    @Volatile var outcome: ResetOutcome? = null
        private set

    /** For tests: called after each file or folder a reset removes. */
    internal var afterDelete: (String) -> Unit = {}

    private fun journal(): Journal? =
        if (!present(file)) null
        // Unreadable: nothing is guessed and nothing is removed.
        else runCatching { json.decodeFromString<Journal>(Files.readString(file)) }.getOrNull()

    /** A confirmed clear that is not done yet. */
    fun waiting(): Clearing? = journal()?.let { found -> Clearing.entries.firstOrNull { it.name == found.what } }

    fun record(what: Clearing, backup: Boolean) = write(Journal(what.name, backup))

    /** The clear is done, or a waiting reset is cancelled. */
    fun done() {
        Files.deleteIfExists(file)
    }

    private fun write(journal: Journal) = writeAtOnce(file, json.encodeToString(journal).toByteArray())

    /**
     * Forgets the linked devices or removes the other profiles, through the core, so what each plugin
     * keeps goes with them and open streams end. Every step may be repeated.
     */
    suspend fun clearNow(core: Core, what: Clearing) {
        when (what) {
            Clearing.DEVICES -> {
                core.pairing.close()
                core.auth.devices().forEach { core.auth.revokeDevice(it.id) }
            }
            Clearing.PROFILES -> {
                val users = core.auth.users()
                // Devices stay paired: they watch as the owner, whose PIN stays, before the others go
                // (removing a user removes the devices that are theirs).
                core.auth.moveDevices(users.first { it.owner }.id)
                users.filterNot { it.owner }.forEach { core.auth.removeUser(it.id) }
            }
            Clearing.SERVER -> error("A server is reset at its next start")
        }
        core.clearableData.forEach { it.clear(what) }
    }

    /**
     * Removes the server's records, its identity and its keys, so the next start is a new server.
     * [instance] is the running copy's number, for the backup.
     */
    fun resetAtStart(instance: Long) {
        var journal = journal()?.takeIf { it.what == Clearing.SERVER.name } ?: return
        if (journal.backup && !journal.deleting) {
            val made = runCatching { backups.create(Kind.CLEAR, instance) }
            if (made.isFailure) {
                System.err.println("The reset was not done: the backup failed (${made.exceptionOrNull()?.javaClass?.simpleName})")
                done()
                outcome = ResetOutcome.NOT_BACKED_UP
                return
            }
        }
        journal = journal.copy(deleting = true)
        write(journal)
        forgetSecrets()
        val stored = folder.stored()
        val paths = stored.databases.flatMap { db -> listOf("", "-wal", "-shm", "-journal").map { db.file + it } } +
            stored.settings.map { it.file } + stored.replaced + PLUGINS
        paths.distinct().forEach {
            deleteTree(folder.dir.resolve(it))
            afterDelete(it)
        }
        done()
        outcome = ResetOutcome.DONE
    }

    /** What the system's secure store holds for the server's key, the stream links and the plugins (the TMDB key). */
    private fun forgetSecrets() {
        val secrets = folder.secrets ?: return
        val sealed = listOf("identity", PLUGINS).flatMap { sealedIn(folder.dir.resolve(it)) } + folder.dir.resolve("stream-key.sealed")
        sealed.forEach(secrets::forgetReference)
    }

    private fun sealedIn(dir: Path): List<Path> =
        if (!Files.isDirectory(dir)) emptyList()
        else Files.walk(dir).use { found -> found.filter { it.fileName.toString().endsWith(".sealed") && Files.isRegularFile(it) }.toList() }
}
