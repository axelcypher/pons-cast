package de.axelcypher.pons.sender.review

import de.axelcypher.pons.sender.browser.NavigationPolicy
import de.axelcypher.pons.sender.detect.VideoDetector
import de.axelcypher.pons.sender.store.ReceiverStore
import de.axelcypher.pons.sender.store.Sealer
import java.io.File
import java.nio.file.Files
import java.security.ProviderException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Tests des unabhängigen Reviews zu Schritt 03 (docs/reviews/03-sender-attempt-1.md).
 * Sie zeigen die Befunde; wer sie behebt, übernimmt sie (umgedreht) in sender/src/test.
 */
class Review03Test {
    /** R1-M3: Chromium lässt `|` im Query stehen, java.net.URI lehnt es ab, also wird auch ein getippter Link gesperrt. */
    @Test
    fun `getippter Link mit Pipe im Query wird gesperrt`() {
        val decision = NavigationPolicy.decide(
            target = "https://fonts.example.org/css?family=Roboto|Lato",
            currentPage = "https://www.example.org/",
            isMainFrame = true,
            hasGesture = true,
            isRedirect = false,
        )
        // Erwartet wäre ALLOW (http(s), mit Geste). Der Test hält den Ist-Zustand fest.
        assertEquals(NavigationPolicy.Decision.BLOCK, decision)
    }

    /** R1-M2: Ein Laufzeitfehler des Keystores beim Laden wirft aus dem Konstruktor (App-Start). */
    @Test
    fun `Laufzeitfehler des Sealers beim Laden wirft aus dem Konstruktor`() {
        val dir = Files.createTempDirectory("review03").toFile()
        val file = File(dir, "receivers.bin").apply { writeBytes(ByteArray(64) { 1 }) }
        val sealer = object : Sealer {
            override fun seal(plain: ByteArray): ByteArray = plain

            override fun open(sealed: ByteArray): ByteArray = throw ProviderException("Keystore operation failed")
        }
        val thrown = runCatching { ReceiverStore(file, sealer) }.exceptionOrNull()
        // Erwartet wäre eine leere Liste wie bei GeneralSecurityException. Ist-Zustand: Ausnahme.
        assertTrue("ProviderException erwartet, war $thrown", thrown is ProviderException)
        dir.deleteRecursively()
    }

    /** R1-M1: Ohne neue Seite (SPA, pushState) bleibt das alte Video vorn und gilt als „empfohlen“. */
    @Test
    fun `Video der vorigen SPA-Ansicht bleibt an erster Stelle`() {
        var now = 0L
        val detector = VideoDetector(clock = { now++ })
        detector.onRequest("https://cdn.example.org/folge-1/master.m3u8", emptyMap())
        // Navigation per pushState: doUpdateVisitedHistory, aber kein onPageStarted, also kein reset().
        detector.onRequest("https://cdn.example.org/folge-2/master.m3u8", emptyMap())
        val first = detector.candidates.value.first().url
        assertEquals("https://cdn.example.org/folge-1/master.m3u8", first)
    }
}
