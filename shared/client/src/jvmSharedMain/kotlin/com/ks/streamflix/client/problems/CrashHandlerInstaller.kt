package com.ks.streamflix.client.problems

import java.util.concurrent.atomic.AtomicBoolean

/**
 * Installs a process-wide uncaught exception handler that synchronously records an `AUTO_CRASH`
 * marker via [journal] before chaining to whatever handler was previously registered.
 */
object CrashHandlerInstaller {
    private val installed = AtomicBoolean(false)

    fun install(journal: ProblemJournalClient): Thread.UncaughtExceptionHandler {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        val wrapper = Thread.UncaughtExceptionHandler { thread, throwable ->
            val reason = throwable::class.simpleName?.takeIf { it.isNotBlank() } ?: "uncaught"
            runCatching { journal.markCrash(reason) }
            previous?.uncaughtException(thread, throwable)
        }
        Thread.setDefaultUncaughtExceptionHandler(wrapper)
        installed.set(true)
        return wrapper
    }

    fun installOnce(journal: ProblemJournalClient) {
        if (installed.compareAndSet(false, true)) {
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                val reason = throwable::class.simpleName?.takeIf { it.isNotBlank() } ?: "uncaught"
                runCatching { journal.markCrash(reason) }
                previous?.uncaughtException(thread, throwable)
            }
        }
    }
}
