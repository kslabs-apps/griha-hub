package com.ks.streamflix.client.ledger

import com.ks.streamflix.client.settings.SettingKeys
import com.ks.streamflix.client.settings.SettingsStore
import com.ks.utility.journal.DurationBucket
import com.ks.utility.journal.EventCode
import com.ks.utility.journal.FaultEntry
import com.ks.utility.journal.LedgerConstants
import com.ks.utility.journal.LedgerStore
import com.ks.utility.journal.NoteKind
import java.nio.file.Path

/**
 * Thread-safe wrapper over `com.ks:utility-journal` writing strictly to:
 * - `<app_data_dir>/ledger/fault-journal.jsonl` (15-day / 5 MB rolling prune, toggleable Off)
 * - `<app_data_dir>/ledger/user-notes.jsonl` (`status: "open"`, never auto-pruned at 15 days)
 */
class JvmLocalLedger(
    private val ledgerDir: Path,
    private val settings: SettingsStore,
    private val appId: String = "griha-hub",
    private val appVersion: String,
    private val platform: String,
    private val clockSecs: () -> Long = { System.currentTimeMillis() / 1000L },
) : LocalLedger {
    private val lock = Any()

    override val ledgerDirPath: String
        get() = ledgerDir.toAbsolutePath().toString()

    override var faultJournalEnabled: Boolean
        get() = synchronized(lock) {
            settings.getString(SettingKeys.LEDGER_FAULT_ENABLED)?.toBooleanStrictOrNull() ?: true
        }
        set(value) = synchronized(lock) {
            settings.putString(SettingKeys.LEDGER_FAULT_ENABLED, value.toString())
        }

    override fun recordFault(code: LedgerFaultCode, count: Int) {
        recordFault(code.toJournalEvent(), count)
    }

    fun recordFault(
        code: EventCode,
        count: Int = 1,
        bucket: DurationBucket? = null,
    ) = synchronized(lock) {
        if (!readEnabledLocked()) return@synchronized
        val now = clockSecs()
        val journal = LedgerStore.loadFaultJournal(ledgerDir, now, journalEnabled = true)
        journal.record(nowSecs = now, code = code, count = count, bucket = bucket)
        LedgerStore.saveFaultJournal(ledgerDir, journal)
    }

    fun recordFaultDuration(
        code: EventCode,
        durationMs: Long,
        count: Int = 1,
    ) = synchronized(lock) {
        if (!readEnabledLocked()) return@synchronized
        val now = clockSecs()
        val journal = LedgerStore.loadFaultJournal(ledgerDir, now, journalEnabled = true)
        journal.recordDuration(nowSecs = now, code = code, durationMs = durationMs, count = count)
        LedgerStore.saveFaultJournal(ledgerDir, journal)
    }

    fun faultEntries(): List<FaultEntry> = synchronized(lock) {
        val now = clockSecs()
        LedgerStore.loadFaultJournal(ledgerDir, now, journalEnabled = readEnabledLocked()).entries
    }

    override fun pruneFaults() = synchronized(lock) {
        val now = clockSecs()
        val journal = LedgerStore.loadFaultJournal(ledgerDir, now, journalEnabled = readEnabledLocked())
        journal.prune(now)
        LedgerStore.saveFaultJournal(ledgerDir, journal)
    }

    override fun submitNote(
        kind: LedgerNoteKind,
        text: String,
        screenId: String,
    ): NoteSubmitResult = synchronized(lock) {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@synchronized NoteSubmitResult.Empty
        if (LedgerSecretGuard.looksLikeSecret(trimmed)) {
            return@synchronized NoteSubmitResult.SecretRejected
        }
        val now = clockSecs()
        val userNotes = LedgerStore.loadUserNotes(ledgerDir)
        val saved = userNotes.add(
            nowSecs = now,
            kind = kind.toJournalKind(),
            text = trimmed,
            app = appId,
            version = appVersion,
            platform = platform,
            screenId = screenId,
        ) ?: return@synchronized NoteSubmitResult.Empty
        LedgerStore.saveUserNotes(ledgerDir, userNotes)
        NoteSubmitResult.Saved(saved.toLedgerNote())
    }

    override fun openNotes(): List<LedgerNote> = synchronized(lock) {
        LedgerStore.loadUserNotes(ledgerDir).openNotes().map { it.toLedgerNote() }
    }

    override fun ackHarvested(ids: Collection<String>): Int = synchronized(lock) {
        val userNotes = LedgerStore.loadUserNotes(ledgerDir)
        val changed = userNotes.ackHarvested(ids, clockSecs())
        if (changed > 0) {
            LedgerStore.saveUserNotes(ledgerDir, userNotes)
        }
        changed
    }

    override fun pruneHarvested(): Int = synchronized(lock) {
        val userNotes = LedgerStore.loadUserNotes(ledgerDir)
        val removed = userNotes.pruneHarvested()
        if (removed > 0) {
            LedgerStore.saveUserNotes(ledgerDir, userNotes)
        }
        removed
    }

    private fun readEnabledLocked(): Boolean =
        settings.getString(SettingKeys.LEDGER_FAULT_ENABLED)?.toBooleanStrictOrNull() ?: true

    companion object {
        fun forAppDataDir(
            appDataDir: Path,
            settings: SettingsStore,
            appVersion: String,
            platform: String,
            appId: String = "griha-hub",
            clockSecs: () -> Long = { System.currentTimeMillis() / 1000L },
        ): JvmLocalLedger = JvmLocalLedger(
            ledgerDir = appDataDir.resolve(LedgerConstants.LEDGER_DIR_NAME),
            settings = settings,
            appId = appId,
            appVersion = appVersion,
            platform = platform,
            clockSecs = clockSecs,
        )
    }
}

private fun LedgerFaultCode.toJournalEvent(): EventCode = when (this) {
    LedgerFaultCode.DecodeFallback -> EventCode.DecodeFallback
    LedgerFaultCode.ShellHelperTimeout -> EventCode.ShellHelperTimeout
    LedgerFaultCode.OpPermissionDenied -> EventCode.OpPermissionDenied
    LedgerFaultCode.OpSourceChanged -> EventCode.OpSourceChanged
}

private fun LedgerNoteKind.toJournalKind(): NoteKind = when (this) {
    LedgerNoteKind.Bug -> NoteKind.Bug
    LedgerNoteKind.UxPolish -> NoteKind.UxPolish
    LedgerNoteKind.Idea -> NoteKind.Idea
}

private fun com.ks.utility.journal.UserNote.toLedgerNote(): LedgerNote = LedgerNote(
    id = id,
    timestampSecs = timestampSecs,
    kind = when (kind) {
        NoteKind.Bug -> LedgerNoteKind.Bug
        NoteKind.UxPolish -> LedgerNoteKind.UxPolish
        NoteKind.Idea -> LedgerNoteKind.Idea
    },
    status = status.wireName,
    app = app,
    version = version,
    platform = platform,
    screenId = screenId,
    text = text,
)
