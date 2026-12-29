package com.ks.streamflix.api

import kotlinx.serialization.Serializable

/**
 * Plugin `problems` (specs/21-griha-problem-journal.md, D113): local-only problem journal and
 * "Report a problem" notes. Nothing leaves the home server.
 */
object ProblemsApi {
    const val BASE = "${ApiV1.BASE}/plugins/problems"
    const val ENTRIES = "$BASE/entries"
    const val SETTINGS = "$BASE/settings"
    fun entry(id: String) = "$ENTRIES/$id"

    const val MAX_ENTRIES_PER_HOUR = 60
    const val MAX_OFFLINE_QUEUE = 200
    const val MAX_BYTES = 5L * 1024 * 1024
    const val RETENTION_DAYS = 30
    const val MAX_NOTE_CHARS = 500
    const val MAX_WORD_CHARS = 32
    const val MAX_DEVICE_NAME_CHARS = 64
}

/** Severity / origin of a journal entry. */
@Serializable
enum class ProblemKind {
    CANNOT_USE,
    ANNOYING,
    IDEA,
    AUTO_CRASH,
    AUTO_FREEZE,
    AUTO_DISCONNECT,
    AUTO_PLAYBACK_FAILED,
    AUTO_PLAYBACK_START;

    val isAutomatic: Boolean
        get() = this == AUTO_CRASH || this == AUTO_FREEZE || this == AUTO_DISCONNECT || this == AUTO_PLAYBACK_FAILED || this == AUTO_PLAYBACK_START
}

/** One-press TV choices (no keyboard needed on Google TV). */
@Serializable
enum class TvProblemChoice {
    DOES_NOT_START,
    STOPS_OR_STUTTERS,
    JUMPING_IS_SLOW,
    SOUND_AND_PICTURE,
    SUBTITLES,
    LOOKS_WRONG,
    SOMETHING_ELSE,
}

/**
 * Numbers and fixed words only, never a film title, file name, folder, person, address, or key.
 * [note] is the owner's own optional sentence and is sealed with the server's key at rest.
 */
@Serializable
data class ProblemEntryInput(
    /** Client-generated id so offline retries never create duplicates. */
    val entryId: String,
    val kind: ProblemKind,
    val tvChoice: TvProblemChoice? = null,
    val note: String? = null,
    val createdAt: Long? = null,
    val deviceKind: String? = null,
    val deviceName: String? = null,
    val appVersion: String? = null,
    val serverVersion: String? = null,
    val codec: String? = null,
    val resolution: String? = null,
    val transcodeMode: String? = null,
    val firstFrameMs: Long? = null,
    val seekMs: Long? = null,
    val rebufferCount: Int? = null,
    val droppedFrames: Int? = null,
    val disconnectMs: Long? = null,
    val failureStep: String? = null,
    val failureCode: String? = null,
)

/** One stored entry returned to the owning device or the server owner. */
@Serializable
data class ProblemEntry(
    val id: String,
    val createdAt: Long,
    val kind: ProblemKind,
    val tvChoice: TvProblemChoice? = null,
    /** Plain-language summary shown directly in the list (no raw codes). */
    val summary: String,
    /** Technical line shown only after the user opens "Details". */
    val details: String,
    /** Decrypted owner sentence (only free text allowed). */
    val note: String? = null,
    val deviceKind: String? = null,
    val deviceName: String? = null,
    val appVersion: String? = null,
    val serverVersion: String? = null,
    val codec: String? = null,
    val resolution: String? = null,
    val transcodeMode: String? = null,
    val firstFrameMs: Long? = null,
    val seekMs: Long? = null,
    val rebufferCount: Int? = null,
    val droppedFrames: Int? = null,
    val disconnectMs: Long? = null,
    val failureStep: String? = null,
    val failureCode: String? = null,
    val ownerDeviceId: Long? = null,
    val ownerUserId: Long,
)

@Serializable
data class ProblemEntryList(val entries: List<ProblemEntry>, val usedBytes: Long, val enabled: Boolean)

@Serializable
data class ProblemJournalSettings(
    val enabled: Boolean,
    val usedBytes: Long = 0,
    val maxBytes: Long = ProblemsApi.MAX_BYTES,
    val retentionDays: Int = ProblemsApi.RETENTION_DAYS,
)

@Serializable
data class ProblemJournalToggle(val enabled: Boolean)

/** Keeps automatic fixed-word fields safe: only `[a-z0-9_.-]` up to [ProblemsApi.MAX_WORD_CHARS]. */
fun sanitizeProblemWord(raw: String?): String? {
    val v = raw?.trim()?.lowercase() ?: return null
    if (v.isEmpty() || v.length > ProblemsApi.MAX_WORD_CHARS) return null
    if (v.any { it !in 'a'..'z' && it !in '0'..'9' && it != '_' && it != '.' && it != '-' }) return null
    return v
}

/** Keeps an entry id safe for JSONL keys and URL paths. */
fun sanitizeProblemId(raw: String): String? {
    val v = raw.trim()
    if (v.isEmpty() || v.length > 64) return null
    if (v.any { it !in 'a'..'z' && it !in 'A'..'Z' && it !in '0'..'9' && it != '-' && it != '_' }) return null
    return v
}

/** Plain-language list summary (no technical codes); matches Claude's G3 review rule #1. */
fun formatProblemSummary(
    kind: ProblemKind,
    tvChoice: TvProblemChoice?,
    resolution: String?,
    droppedFrames: Int?,
    rebufferCount: Int?,
    failureStep: String?,
    disconnectMs: Long?,
    firstFrameMs: Long?,
    appVersion: String?,
    deviceKind: String?,
): String {
    val head = when {
        tvChoice == TvProblemChoice.DOES_NOT_START -> "Does not start"
        tvChoice == TvProblemChoice.STOPS_OR_STUTTERS -> "Stopped or stuttered"
        tvChoice == TvProblemChoice.JUMPING_IS_SLOW -> "Jumping was slow"
        tvChoice == TvProblemChoice.SOUND_AND_PICTURE -> "Sound and picture did not fit"
        tvChoice == TvProblemChoice.SUBTITLES -> "Subtitle problem"
        tvChoice == TvProblemChoice.LOOKS_WRONG -> "Picture looked wrong"
        tvChoice == TvProblemChoice.SOMETHING_ELSE -> "Problem reported"
        kind == ProblemKind.AUTO_PLAYBACK_FAILED ->
            if (failureStep != null) "Playback failed while opening $failureStep" else "Playback failed"
        kind == ProblemKind.AUTO_CRASH -> "App closed unexpectedly"
        kind == ProblemKind.AUTO_FREEZE -> "Window froze briefly"
        kind == ProblemKind.AUTO_DISCONNECT ->
            if (disconnectMs != null && disconnectMs > 0) "Lost connection for ${(disconnectMs / 1000).coerceAtLeast(1)} s"
            else "Lost connection to server"
        kind == ProblemKind.AUTO_PLAYBACK_START -> "Playback started"
        kind == ProblemKind.IDEA ->
            if (appVersion != null) "Suggestion from ${prettyDevice(deviceKind)} app $appVersion"
            else "Suggestion"
        kind == ProblemKind.ANNOYING -> "Annoying"
        else -> "Could not use"
    }
    val parts = mutableListOf(head)
    when (resolution?.lowercase()) {
        "4k", "2160p" -> parts += "4K film"
        "1080p" -> parts += "1080p film"
        "720p" -> parts += "720p film"
        "sd", "480p" -> parts += "SD film"
    }
    if (droppedFrames != null && droppedFrames > 0) {
        parts += if (droppedFrames == 1) "1 picture lost" else "$droppedFrames pictures lost"
    }
    if (rebufferCount != null && rebufferCount > 0) {
        parts += if (rebufferCount == 1) "paused once" else "paused $rebufferCount times"
    }
    if (kind == ProblemKind.AUTO_PLAYBACK_START && firstFrameMs != null && firstFrameMs >= 0) {
        parts += "first picture in ${firstFrameMs} ms"
    }
    return parts.joinToString(", ")
}

private fun prettyDevice(deviceKind: String?): String = when (deviceKind?.lowercase()) {
    "mac", "mac_desktop", "macos" -> "Mac"
    "windows", "windows_desktop" -> "Windows"
    "phone", "android_phone" -> "phone"
    "tv", "google_tv", "android_tv" -> "TV"
    else -> "Griha"
}

/** Technical line shown strictly behind "Details". */
fun formatProblemDetails(
    kind: ProblemKind,
    tvChoice: TvProblemChoice?,
    codec: String?,
    resolution: String?,
    transcodeMode: String?,
    firstFrameMs: Long?,
    seekMs: Long?,
    rebufferCount: Int?,
    droppedFrames: Int?,
    disconnectMs: Long?,
    failureStep: String?,
    failureCode: String?,
    appVersion: String?,
    serverVersion: String?,
    deviceKind: String?,
): String {
    val tokens = mutableListOf<String>()
    tokens += (tvChoice?.name ?: kind.name).lowercase()
    codec?.let(tokens::add)
    resolution?.let(tokens::add)
    transcodeMode?.let(tokens::add)
    if (firstFrameMs != null) tokens += "first_frame=${firstFrameMs}ms"
    if (seekMs != null) tokens += "seek=${seekMs}ms"
    if (rebufferCount != null) tokens += "rebuffer=$rebufferCount"
    if (droppedFrames != null) tokens += "dropped=$droppedFrames"
    if (disconnectMs != null) tokens += "lost=${disconnectMs}ms"
    failureStep?.let { tokens += "step=$it" }
    failureCode?.let { tokens += "reason=$it" }
    appVersion?.let { tokens += "app=$it" }
    serverVersion?.let { tokens += "server=$it" }
    deviceKind?.let { tokens += "device=$it" }
    return tokens.joinToString(" · ")
}
