package com.ks.streamflix.api

import kotlinx.serialization.Serializable

/**
 * Plugin `offline` (D73, specs/offline-downloads.md): the rules of a paired device's offline downloads.
 * The administrator sets them per device on the server; the device asks for them on every check-in.
 */
object OfflineApi {
    const val BASE = "${ApiV1.BASE}/plugins/offline"

    /** `GET`, device credential: an [OfflinePolicy]. This is the check-in that renews the downloads. */
    const val POLICY = "$BASE/policy"

    /** `GET ?ids=1,2,3`, device and profile: an [OfflineFileList] with the exact sizes on disk. */
    const val FILES = "$BASE/files"

    /** The most ids one [FILES] request takes. */
    const val MAX_IDS = 500
}

/** The most downloads a profile keeps on a device, by category. 0: none. */
@Serializable
data class OfflineCaps(val movies: Int = 5, val seasons: Int = 5, val albums: Int = 5, val documents: Int = 10) {
    companion object {
        const val MAX = 100
    }
}

@Serializable
enum class OfflineUnit { DAYS, WEEKS, MONTHS, YEARS }

/** How long downloads stay usable after the last check-in. */
@Serializable
data class OfflineExpiry(val never: Boolean = false, val amount: Int = 30, val unit: OfflineUnit = OfflineUnit.DAYS) {
    companion object {
        const val MIN_AMOUNT = 1
        const val MAX_AMOUNT = 999
    }
}

/** [profiles]: the profiles (or users) there are, each ID to when it was added: a download of another one is removed. */
@Serializable
data class OfflinePolicy(
    val caps: OfflineCaps = OfflineCaps(),
    val expiry: OfflineExpiry = OfflineExpiry(),
    val profiles: Map<Long, Long> = emptyMap(),
)

/** [size] is the file's size on disk now; [version] changes when the file does. */
@Serializable
data class OfflineFile(val id: Long, val size: Long, val version: Long, val title: String, val container: String)

@Serializable
data class OfflineFileList(val files: List<OfflineFile>)
