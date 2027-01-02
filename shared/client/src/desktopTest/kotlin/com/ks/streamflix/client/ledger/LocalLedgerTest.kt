package com.ks.streamflix.client.ledger

import com.ks.streamflix.client.settings.MemorySettings
import com.ks.streamflix.client.settings.SettingKeys
import com.ks.utility.journal.EventCode
import com.ks.utility.journal.LedgerConstants
import java.nio.file.Files
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class LocalLedgerTest {

    @Test
    fun appendAndPruneRetainsOpenUserNotesPast15Days() {
        val tempDir = Files.createTempDirectory("griha-ledger-test")
        try {
            var now = 1_700_000_000L
            val settings = MemorySettings()
            val ledger = JvmLocalLedger.forAppDataDir(
                appDataDir = tempDir,
                settings = settings,
                appVersion = "1.2.3",
                platform = "android",
                clockSecs = { now },
            )

            ledger.recordFaultDuration(EventCode.SlowOpenMs, durationMs = 1_250L)
            val saved = ledger.submitNote(
                kind = LedgerNoteKind.Bug,
                text = "Poster flicker on TV home row",
                screenId = "home",
            )
            assertIs<NoteSubmitResult.Saved>(saved)
            assertEquals("open", saved.note.status)
            assertEquals("griha-hub", saved.note.app)
            assertEquals("1.2.3", saved.note.version)
            assertEquals("android", saved.note.platform)
            assertEquals("home", saved.note.screenId)

            val faultFile = tempDir.resolve(LedgerConstants.LEDGER_DIR_NAME).resolve(LedgerConstants.FAULT_JOURNAL_FILE)
            val notesFile = tempDir.resolve(LedgerConstants.LEDGER_DIR_NAME).resolve(LedgerConstants.USER_NOTES_FILE)
            assertTrue(Files.isRegularFile(faultFile))
            assertTrue(Files.isRegularFile(notesFile))

            // Advance 20 days: fault journal prunes, open user notes stay untouched.
            now += 20L * 24L * 60L * 60L
            ledger.pruneFaults()
            assertEquals(0, ledger.faultEntries().size)
            assertEquals(1, ledger.openNotes().size)
            assertEquals("Poster flicker on TV home row", ledger.openNotes().single().text)

            // Even pruneHarvested never removes open notes.
            assertEquals(0, ledger.pruneHarvested())
            assertEquals(1, ledger.openNotes().size)

            // Once acknowledged as harvested, pruneHarvested removes it.
            assertEquals(1, ledger.ackHarvested(listOf(saved.note.id)))
            assertEquals(0, ledger.openNotes().size)
            assertEquals(1, ledger.pruneHarvested())
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun rejectsSecretsAndPasswordsInUserNotes() {
        val tempDir = Files.createTempDirectory("griha-ledger-secret-test")
        try {
            val ledger = JvmLocalLedger.forAppDataDir(
                appDataDir = tempDir,
                settings = MemorySettings(),
                appVersion = "1.2.3",
                platform = "google-tv",
            )

            val secretSamples = listOf(
                "password=MySuperSecretValue123",
                "api_key: abcd1234567890",
                "Bearer eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U",
                "ghp_1234567890abcdefghijklmnop",
                "sk-proj-1234567890abcdefghijklmnop",
                "-----BEGIN RSA PRIVATE KEY-----\nMIIEpA...",
                "https://user:secretpass@example.com/media",
            )
            for (sample in secretSamples) {
                assertIs<NoteSubmitResult.SecretRejected>(
                    ledger.submitNote(LedgerNoteKind.Idea, sample),
                    "Expected secret rejection for: $sample",
                )
            }
            assertEquals(0, ledger.openNotes().size)

            // Empty / blank rejected too.
            assertIs<NoteSubmitResult.Empty>(ledger.submitNote(LedgerNoteKind.UxPolish, "   \n  "))

            // Normal feedback passes.
            assertIs<NoteSubmitResult.Saved>(
                ledger.submitNote(LedgerNoteKind.UxPolish, "Add larger focus outline on Settings buttons"),
            )
            assertEquals(1, ledger.openNotes().size)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun faultJournalTogglePersistsAndStopsRecordingWhenOff() {
        val tempDir = Files.createTempDirectory("griha-ledger-toggle-test")
        try {
            val settings = MemorySettings()
            val ledger = JvmLocalLedger.forAppDataDir(
                appDataDir = tempDir,
                settings = settings,
                appVersion = "1.2.3",
                platform = "macos",
            )

            assertTrue(ledger.faultJournalEnabled)
            ledger.recordFault(EventCode.DecodeFallback)
            assertEquals(1, ledger.faultEntries().size)

            ledger.faultJournalEnabled = false
            assertFalse(ledger.faultJournalEnabled)
            assertEquals("false", settings.getString(SettingKeys.LEDGER_FAULT_ENABLED))

            // Recording while off is ignored.
            ledger.recordFault(EventCode.DbLockRetry)
            assertEquals(1, ledger.faultEntries().size)

            // User note submission still works offline even when fault journal is off.
            assertIs<NoteSubmitResult.Saved>(ledger.submitNote(LedgerNoteKind.Idea, "Remember last audio track"))
            assertEquals(1, ledger.openNotes().size)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun concurrentNoteAppendsAreThreadSafe() {
        val tempDir = Files.createTempDirectory("griha-ledger-thread-test")
        val pool = Executors.newFixedThreadPool(4)
        try {
            val ledger = JvmLocalLedger.forAppDataDir(
                appDataDir = tempDir,
                settings = MemorySettings(),
                appVersion = "1.2.3",
                platform = "windows",
            )
            repeat(20) { idx ->
                pool.submit {
                    ledger.submitNote(LedgerNoteKind.Bug, "Concurrent issue #$idx", screenId = "library")
                }
            }
            pool.shutdown()
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS))
            assertEquals(20, ledger.openNotes().size)
        } finally {
            pool.shutdownNow()
            tempDir.toFile().deleteRecursively()
        }
    }
}
