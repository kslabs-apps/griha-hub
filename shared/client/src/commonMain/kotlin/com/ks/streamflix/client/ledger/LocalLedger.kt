package com.ks.streamflix.client.ledger

/**
 * Category for an offline user note in `user-notes.jsonl` (Spec 96 §2).
 */
enum class LedgerNoteKind(val wireName: String) {
    Bug("bug"),
    UxPolish("ux_polish"),
    Idea("idea"),
}

/**
 * Snapshot of a saved offline user note.
 */
data class LedgerNote(
    val id: String,
    val timestampSecs: Long,
    val kind: LedgerNoteKind,
    val status: String,
    val app: String,
    val version: String,
    val platform: String,
    val screenId: String,
    val text: String,
)

/**
 * Result of attempting to append a user note to the offline ledger.
 */
sealed class NoteSubmitResult {
    data class Saved(val note: LedgerNote) : NoteSubmitResult()
    data object Empty : NoteSubmitResult()
    data object SecretRejected : NoteSubmitResult()
}

/**
 * Guard rejecting accidental pastes of passwords, tokens, API keys, or private keys
 * into offline user notes (`user-notes.jsonl`).
 */
object LedgerSecretGuard {
    private val secretPatterns = listOf(
        Regex("-----BEGIN [A-Z0-9 ]*PRIVATE KEY-----"),
        Regex("\\beyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{5,}\\b"),
        Regex("(?i)\\b(?:bearer|basic)\\s+[A-Za-z0-9._~+/=-]{16,}"),
        Regex("\\b(?:ghp|gho|ghu|ghs|ghr|github_pat)_[A-Za-z0-9_]{16,}\\b"),
        Regex("\\b(?:sk|pk|rk)-(?:live|test|proj)?-?[A-Za-z0-9_-]{16,}\\b"),
        Regex("\\bAKIA[0-9A-Z]{16}\\b"),
        Regex("\\bAIza[0-9A-Za-z_-]{20,}\\b"),
        Regex("(?i)\\b(?:password|passwd|pwd|passphrase|secret|client_secret|api[_-]?key|access[_-]?token|auth[_-]?token|refresh[_-]?token)\\s*[:=]\\s*\\S{4,}"),
        Regex("(?i)https?://[^/\\s:@]+:[^/\\s@]+@"),
    )

    fun looksLikeSecret(text: String): Boolean {
        if (text.isBlank()) return false
        return secretPatterns.any { it.containsMatchIn(text) }
    }
}

/**
 * Category for an automatic fault event in `fault-journal.jsonl` (Spec 96 §2).
 * Maps to `com.ks.utility.journal.EventCode` on JVM/Android/Desktop.
 */
enum class LedgerFaultCode {
    DecodeFallback,
    ShellHelperTimeout,
    OpPermissionDenied,
    OpSourceChanged,
}

/**
 * Common KMP interface for the Spec 96 §2 offline local issue ledger.
 * Backed on JVM/Android/Desktop by `com.ks:utility-journal`.
 */
interface LocalLedger {
    /** Persisted toggle controlling automatic `fault-journal.jsonl` recording. */
    var faultJournalEnabled: Boolean

    /** Absolute path to `<app_data_dir>/ledger/`. */
    val ledgerDirPath: String

    /** Records an automatic typed fault event when [faultJournalEnabled] is true. */
    fun recordFault(code: LedgerFaultCode, count: Int = 1) {}

    /** Submits an offline user note (`status: "open"`, never auto-pruned at 15 days). */
    fun submitNote(
        kind: LedgerNoteKind,
        text: String,
        screenId: String = "settings",
    ): NoteSubmitResult

    /** Returns all open user notes currently waiting for harvest. */
    fun openNotes(): List<LedgerNote>

    /** Marks matching open notes as harvested after `ks-ledger-harvest.mjs` collects them. */
    fun ackHarvested(ids: Collection<String>): Int

    /** Removes only notes already marked harvested; open notes are never removed. */
    fun pruneHarvested(): Int

    /** Runs the 15-day / 5 MB rolling prune on `fault-journal.jsonl`. */
    fun pruneFaults()
}
