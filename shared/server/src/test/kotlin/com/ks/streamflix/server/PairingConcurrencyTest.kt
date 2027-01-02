package com.ks.streamflix.server

import com.ks.streamflix.api.PairFinish
import com.ks.streamflix.api.PairStart
import com.ks.streamflix.pairing.Pairing
import com.ks.streamflix.server.domain.DefaultPairingService
import com.ks.streamflix.server.domain.DomainException
import com.ks.streamflix.server.domain.PairingService
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class PairingConcurrencyTest {
    // issue: SF-126
    @Test fun staleFailedWindowNeverReopensClosedOrReplacedWindow() = TestServer().use { t ->
        t.setupOwner()
        val cert = t.server.identity.id
        val service = DefaultPairingService(t.server.auth, cert, { "Test" })
        val failedMethod = DefaultPairingService::class.java.getDeclaredMethod(
            "failed",
            PairingService.Window::class.java,
        ).apply { isAccessible = true }

        runBlocking {
            // 1. Wrong PIN finishing after successful pairing closes the window must NOT reopen it.
            val first = service.open(1)
            val client = Pairing.Participant(Pairing.CLIENT, first.pin)
            val started = service.start(PairStart("Phone", client.round1), "127.0.0.1")
            client.receive(started.round1)
            val round2 = client.round2()
            client.receive(started.round2)
            val key = client.key(cert)
            service.finish(PairFinish(started.pairingId, round2, Pairing.confirm(key, Pairing.CLIENT, started.pairingId)), cert, "127.0.0.1")
            assertNull(service.current(), "window closes after successful pairing")

            failedMethod.invoke(service, first)
            assertNull(service.current(), "stale failed(w) must NOT reopen a window closed by successful pairing")

            // 2. Wrong PIN finishing after manual close must NOT reopen it.
            val second = service.open(1)
            service.close()
            assertNull(service.current())
            failedMethod.invoke(service, second)
            assertNull(service.current(), "stale failed(w) must NOT reopen a manually closed window")

            // 3. Wrong PIN finishing after a new window was opened must NOT overwrite the new window.
            service.open(1)
            val stale = service.current()!!
            val replacement = service.open(1)
            failedMethod.invoke(service, stale)
            assertSame(replacement, service.current(), "stale failed(w) must NOT overwrite a newer window")

            // 4. Real wrong PINs on the active window still increment failures and close after ATTEMPTS.
            val fourth = service.open(1)
            repeat(DefaultPairingService.ATTEMPTS) {
                val wrong = Pairing.Participant(Pairing.CLIENT, if (fourth.pin == "0000") "9999" else "0000")
                val s = service.start(PairStart("Bad$it", wrong.round1), "127.0.0.1")
                wrong.receive(s.round1)
                val r2 = wrong.round2()
                wrong.receive(s.round2)
                val k = wrong.key(cert)
                assertFailsWith<DomainException> {
                    service.finish(PairFinish(s.pairingId, r2, Pairing.confirm(k, Pairing.CLIENT, s.pairingId)), cert, "127.0.0.1")
                }
            }
            assertNull(service.current(), "active window closes after ATTEMPTS wrong PINs")
        }
    }
}
