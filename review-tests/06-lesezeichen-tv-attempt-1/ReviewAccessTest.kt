package de.axelcypher.pons.receiver.web

import java.security.SecureRandom
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Review-Tests zu Schritt 06, Versuch 1 (nicht im Build). Zum Ausführen vorübergehend nach
 * receiver/src/test/kotlin/de/axelcypher/pons/receiver/web/ kopieren:
 * ./gradlew :receiver:testDebugUnitTest --tests 'de.axelcypher.pons.receiver.web.ReviewAccessTest'
 */
class ReviewAccessTest {
    private var now = 1_000_000L
    private val minute = 60_000L

    /**
     * R1-N1: Die Sperre soll nach dem 5. Fehlversuch 15 Minuten dauern (Schritt-Datei, docs/receiver.md).
     * Liegen die ersten vier Fehlversuche aber schon fast 15 Minuten zurück, fallen sie aus dem
     * Fenster, und die Adresse ist nach einer Minute wieder frei, obwohl `lockedUntil` beim Sperren
     * noch „in 15 Minuten“ gemeldet hat. Der Test belegt das heutige Verhalten (läuft grün).
     */
    @Test
    fun `Sperre endet vorzeitig, wenn alte Fehlversuche aus dem Fenster fallen`() {
        val throttle = LoginThrottle({ now })
        repeat(4) { throttle.failure("a") }
        now += 14 * minute
        throttle.failure("a")
        val until = throttle.lockedUntil("a")
        assertNotNull(until)
        assertEquals(now + 15 * minute, until) // gemeldet: 15 Minuten
        now += minute + 1
        // Erwartet nach Schritt-Datei: noch gesperrt. Tatsächlich: frei.
        assertNull(throttle.lockedUntil("a"))
    }

    /** Höchstalter der Sitzung (8 Stunden), in den regulären Tests nicht geprüft; hier grün. */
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

    /** Höchstzahl der Sitzungen: die älteste fällt weg (grün). */
    @Test
    fun `höchstens 16 Sitzungen`() {
        val sessions = Sessions({ now }, SecureRandom())
        val first = sessions.create()
        repeat(16) { sessions.create() }
        assertNull(sessions.find(first.id))
    }

    /** Gesamtbremse sperrt auch Adressen ohne eigenen Fehlversuch und gibt nach 15 Minuten frei (grün). */
    @Test
    fun `Gesamtbremse sperrt alle und gibt wieder frei`() {
        val throttle = LoginThrottle({ now })
        for (i in 0 until 20) throttle.failure("c${i / 4}")
        assertNotNull(throttle.lockedUntil("unbeteiligt"))
        now += 15 * minute + 1
        assertNull(throttle.lockedUntil("unbeteiligt"))
    }

    /** Host- und Origin-Varianten (grün). */
    @Test
    fun `HostPolicy Randfälle`() {
        assertTrue(HostPolicy.isAllowed("[fe80::1]:47611"))
        assertTrue(!HostPolicy.isAllowed("192.168.1.5:47611, evil.example"))
        assertTrue(!HostPolicy.isAllowed("[::1]x"))
        assertTrue(!HostPolicy.isAllowed(":47611"))
    }
}
