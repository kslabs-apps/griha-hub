package com.ks.streamflix.client

import com.ks.streamflix.client.problems.CrashHandlerInstaller
import com.ks.streamflix.client.problems.ProblemJournalClient

/**
 * Isolated subprocess entry point used by [ReviewRepairsUserEntryTest] to verify that the real
 * [PrefsSettings] + [ProblemJournalClient] + [CrashHandlerInstaller] path persists `AUTO_CRASH`
 * across real JVM process death.
 */
object CrashSubprocessMain {
    @JvmStatic
    fun main(args: Array<String>) {
        val node = args.single()
        val store = PrefsSettings(node)
        val journal = ProblemJournalClient(store = store)
        CrashHandlerInstaller.install(journal)
        throw IllegalStateException("synthetic-crash")
    }
}
