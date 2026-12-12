package de.axelcypher.pons.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayGuardTest {
    @Test
    fun `volle Sperre verdrängt keine gültigen Einträge`() {
        val guard = ReplayGuard(windowMs = 1_000, capacity = 2)
        assertEquals(ReplayGuard.Result.ACCEPTED, guard.check("s", 10_000, "a", 10_000))
        assertEquals(ReplayGuard.Result.ACCEPTED, guard.check("s", 10_000, "b", 10_000))
        assertEquals(ReplayGuard.Result.BUSY, guard.check("s", 10_000, "c", 10_000))
        // "a" ist noch gesperrt, obwohl die Liste voll war.
        assertEquals(ReplayGuard.Result.REPLAYED, guard.check("s", 10_000, "a", 10_500))
        // Nach Ablauf der Einträge ist wieder Platz.
        assertEquals(ReplayGuard.Result.ACCEPTED, guard.check("s", 11_500, "c", 11_500))
    }

    @Test
    fun `zu alte und zu neue Zeiten`() {
        val guard = ReplayGuard(windowMs = 1_000)
        assertEquals(ReplayGuard.Result.STALE, guard.check("s", 8_999, "a", 10_000))
        assertEquals(ReplayGuard.Result.STALE, guard.check("s", 11_001, "a", 10_000))
        assertEquals(ReplayGuard.Result.ACCEPTED, guard.check("s", 9_000, "a", 10_000))
    }
}
