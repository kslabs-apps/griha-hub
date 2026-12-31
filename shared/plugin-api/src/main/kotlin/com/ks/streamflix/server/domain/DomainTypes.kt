package com.ks.streamflix.server.domain

import com.ks.streamflix.api.Device
import com.ks.streamflix.api.Item
import com.ks.streamflix.api.Library
import com.ks.streamflix.api.LibraryKind
import com.ks.streamflix.api.PairDone
import com.ks.streamflix.api.PairFinish
import com.ks.streamflix.api.PairStart
import com.ks.streamflix.api.PairStarted
import com.ks.streamflix.api.ScanResult
import com.ks.streamflix.api.User
import java.nio.file.Path

/** A domain error. [code] is a key of the language files, shown to the user by the clients. */
class DomainException(val code: String, val kind: Kind) : Exception(code) {
    enum class Kind { BAD_REQUEST, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, CONFLICT, TOO_MANY }
}

/** Who made a request: [user], through a paired device ([deviceId]) or a session on this computer (null). */
data class Principal(val user: User, val deviceId: Long?) {
    /** Administration: the owner, on this computer only (never through a paired device). */
    val admin: Boolean get() = user.owner && deviceId == null
}

/**
 * How a new place for a library folder matched ([LibraryService.locateFolder]): [files] items were
 * found, [renamed] of them under another name. With any in [notFound] (paths inside the folder)
 * the folder was refused and nothing changed.
 */
data class FolderMatch(val files: Int, val renamed: Int, val notFound: List<String>, val scan: ScanResult? = null) {
    val accepted: Boolean get() = notFound.isEmpty()
}

/** Sign-in, sessions, paired devices, and user accounts. Implemented in `:shared:server`. */
interface AuthService {
    suspend fun setupNeeded(): Boolean
    suspend fun createOwner(name: String, password: String): User
    suspend fun signIn(name: String, password: String, client: String): Pair<String, User>
    suspend fun isAPassword(text: String): Boolean
    suspend fun userFor(token: String): User?
    suspend fun principal(token: String): Principal?
    suspend fun ownerSession(): String?
    fun onDevicesRevoked(listener: (Set<Long>) -> Unit)
    suspend fun addDevice(userId: Long, name: String): Pair<Long, String>
    suspend fun devices(): List<Device>
    suspend fun deviceHolder(id: Long): Principal?
    suspend fun renameDevice(id: Long, name: String)
    suspend fun revokeDevice(id: Long)
    suspend fun moveDevices(userId: Long)
    suspend fun signOut(token: String)
    fun onUserRemoved(listener: suspend (Long) -> Unit)
    suspend fun users(): List<User>
    suspend fun user(id: Long): User
    suspend fun addUser(name: String, password: String): User
    suspend fun userCreatedAt(id: Long): Long?
    suspend fun renameUser(id: Long, name: String)
    suspend fun removeUser(id: Long)
    suspend fun setPassword(id: Long, password: String)
    suspend fun checkPassword(id: Long, password: String): Boolean

    companion object {
        const val ATTEMPTS = 5
        const val LOCKOUT_MILLIS = 60_000L
        const val LONGEST_LOCKOUT_MILLIS = 60L * 60 * 1000
        const val ALL_ATTEMPTS_PER_HOUR = 20
        const val SESSION_IDLE_MILLIS = 30L * 24 * 60 * 60 * 1000
    }
}

/** Libraries, their items, and scanning. Implemented in `:shared:server`. */
interface LibraryService {
    fun onScanned(listener: suspend (Library, ScanResult) -> Unit)
    suspend fun libraries(): List<Library>
    suspend fun library(id: Long): Library
    suspend fun libraryCreatedAt(id: Long): Long?
    suspend fun addLibrary(name: String, kind: LibraryKind, folders: List<String>): Library
    suspend fun renameLibrary(id: Long, displayName: String?): Library
    suspend fun addFolder(kind: LibraryKind, folder: String): Library
    suspend fun removeFolder(libraryId: Long, folder: String): ScanResult
    suspend fun missingFolders(library: Library): List<String>
    suspend fun suggestedFolders(libraryId: Long, folder: String): List<String>
    suspend fun locateFolder(libraryId: Long, from: String, to: String): FolderMatch
    suspend fun removeLibrary(id: Long)
    suspend fun unreadableFolders(library: Library): List<String>
    suspend fun items(libraryId: Long): List<Item>
    suspend fun itemsWithPaths(libraryId: Long): List<Pair<Item, Path>>
    suspend fun itemIds(libraryId: Long): Set<Long>
    suspend fun itemsByIds(ids: Collection<Long>): List<Pair<Item, Path>>
    suspend fun itemsInSeries(libraryId: Long, series: String): List<Item>
    suspend fun itemPaths(libraryId: Long): Map<Long, Path>
    suspend fun storedPathOf(id: Long): Path?
    suspend fun item(id: Long): Item
    suspend fun fileOf(id: Long): Path
    suspend fun scan(libraryId: Long): ScanResult
}

/** PIN pairing on the server (specs/plan-phase1-security.md). Implemented in `:shared:server`. */
interface PairingService {
    /** The open pairing window: its PIN, for which user, until when, and wrong PINs so far. */
    data class Window(val pin: String, val userId: Long, val expires: Long, val failures: Int = 0)

    suspend fun open(userId: Long): Window
    fun current(): Window?
    fun openFixed(userId: Long, pin: String)
    fun close()
    fun start(request: PairStart, caller: String = ""): PairStarted
    suspend fun finish(request: PairFinish, certificateFingerprint: String, caller: String = ""): PairDone

    companion object {
        const val WINDOW_MILLIS = 5 * 60_000L
        const val ATTEMPTS = 3
        const val FAILURES_PER_HOUR = 10
        const val CALLER_ATTEMPTS = 5
        const val LOCKOUT_MILLIS = 5 * 60_000L
        const val LONGEST_LOCKOUT_MILLIS = 16L * 60 * 60 * 1000
    }
}
