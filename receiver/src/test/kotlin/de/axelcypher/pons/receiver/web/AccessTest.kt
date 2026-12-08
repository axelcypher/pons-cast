package de.axelcypher.pons.receiver.web

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Bremse, Sitzungen und Host-Prüfung (übernommen aus review-tests/06-lesezeichen-tv-attempt-1). */
class AccessTest {
    private var now = 1_000_000L
    private val minute = 60_000L

    @Test
    fun `Sperre dauert volle 15 Minuten, auch wenn alte Fehlversuche aus dem Fenster fallen`() {
        val throttle = LoginThrottle({ now })
        repeat(4) { throttle.failure("a") }
        now += 14 * minute
        throttle.failure("a")
        assertEquals(now + 15 * minute, throttle.lockedUntil("a"))
        now += minute + 1
        assertNotNull(throttle.lockedUntil("a"))
        now += 14 * minute
        assertNull(throttle.lockedUntil("a"))
        // Danach wieder fünf Versuche, nicht sofort die nächste Sperre.
        repeat(4) { throttle.failure("a") }
        assertNull(throttle.lockedUntil("a"))
        throttle.failure("a")
        assertNotNull(throttle.lockedUntil("a"))
    }

    @Test
    fun `Gesamtbremse sperrt alle und gibt nach 15 Minuten frei`() {
        val throttle = LoginThrottle({ now })
        for (i in 0 until 20) throttle.failure("c${i / 4}")
        assertNotNull(throttle.lockedUntil("unbeteiligt"))
        now += 15 * minute + 1
        assertNull(throttle.lockedUntil("unbeteiligt"))
    }

    @Test
    fun `Sitzung endet nach 8 Stunden auch bei laufender Nutzung`() {
        val sessions = Sessions({ now }, SecureRandom())
        val s = sessions.create()
        repeat(16) {
            now += 29 * minute
            assertNotNull(sessions.find(s.id))
        }
        now += 29 * minute // 8 h 13 min nach Anlage
        assertNull(sessions.find(s.id))
    }

    @Test
    fun `höchstens 16 Sitzungen, die älteste fällt weg`() {
        val sessions = Sessions({ now }, SecureRandom())
        val first = sessions.create()
        repeat(16) { sessions.create() }
        assertNull(sessions.find(first.id))
    }

    @Test
    fun `Hinweis erscheint genau einmal`() {
        val session = Sessions({ now }, SecureRandom()).create()
        session.notice = Notice("Hinzugefügt.", false)
        assertEquals("Hinzugefügt.", session.takeNotice()?.text)
        assertNull(session.takeNotice())
    }

    @Test
    fun `HostPolicy Randfälle`() {
        assertTrue(HostPolicy.isAllowed("[fe80::1]:47611"))
        assertTrue(HostPolicy.isAllowed("LOCALHOST"))
        assertFalse(HostPolicy.isAllowed("192.168.1.5:47611, evil.example"))
        assertFalse(HostPolicy.isAllowed("[::1]x"))
        assertFalse(HostPolicy.isAllowed(":47611"))
        assertFalse(HostPolicy.isAllowed(null))
    }
}
