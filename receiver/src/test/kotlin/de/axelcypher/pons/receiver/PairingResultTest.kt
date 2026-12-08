package de.axelcypher.pons.receiver

import de.axelcypher.pons.receiver.store.SenderSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class PairingResultTest {
    private val window = PairingWindow(pin = "123456", expiresAtMs = 1_300_000, openedAtMs = 1_000_000)

    @Test
    fun `seit dem Öffnen gekoppelter Sender ist ein Erfolg, der neueste zählt`() {
        val senders = listOf(
            SenderSummary("a", "Alt", 500_000),
            SenderSummary("b", "Tablet", 1_100_000),
            SenderSummary("c", "Handy", 1_050_000),
        )
        assertEquals(PairingResult.Paired("Tablet"), PairingResult.of(window, senders, 1_200_000))
    }

    @Test
    fun `vor Ablauf ohne neuen Sender heißt zu viele falsche PINs`() {
        val senders = listOf(SenderSummary("a", "Alt", 500_000))
        assertEquals(PairingResult.TooManyAttempts, PairingResult.of(window, senders, 1_200_000))
    }

    @Test
    fun `nach Ablauf ohne neuen Sender ist die PIN abgelaufen`() {
        assertEquals(PairingResult.Expired, PairingResult.of(window, emptyList(), 1_300_000))
    }
}
