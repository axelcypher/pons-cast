package de.axelcypher.pons.sender

import de.axelcypher.pons.sender.browser.AddressInput
import de.axelcypher.pons.sender.browser.NavigationPolicy
import de.axelcypher.pons.sender.browser.NavigationPolicy.Decision.ALLOW
import de.axelcypher.pons.sender.browser.NavigationPolicy.Decision.BLOCK
import de.axelcypher.pons.sender.browser.SharedText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRulesTest {
    @Test
    fun `Adressleiste erkennt Adressen und sucht sonst`() {
        assertEquals("https://example.org", AddressInput.toUrl("example.org"))
        assertEquals("https://www.example.org/a?b=1", AddressInput.toUrl("  www.example.org/a?b=1 "))
        assertEquals("http://example.org/x", AddressInput.toUrl("http://example.org/x"))
        assertEquals("https://192.0.2.10:8080/", AddressInput.toUrl("192.0.2.10:8080/"))
        assertEquals(AddressInput.SEARCH_PREFIX + "katzen+videos", AddressInput.toUrl("katzen videos"))
        assertEquals(AddressInput.SEARCH_PREFIX + "wetter", AddressInput.toUrl("wetter"))
        assertEquals(AddressInput.SEARCH_PREFIX + "a%26b%3Dc", AddressInput.toUrl("a&b=c"))
        assertNull(AddressInput.toUrl("   "))
    }

    @Test
    fun `nur http und https gelten als Webadresse`() {
        assertTrue(AddressInput.isWebUrl("https://example.org/x"))
        assertFalse(AddressInput.isWebUrl("javascript:alert(1)"))
        assertFalse(AddressInput.isWebUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(AddressInput.isWebUrl("file:///sdcard/a"))
        assertFalse(AddressInput.isWebUrl("https:///nohost"))
    }

    @Test
    fun `fremde Schemata sind immer gesperrt`() {
        val targets = listOf("intent://x#Intent;end", "market://details?id=x", "tel:123", "mailto:a@example.org", "javascript:void(0)", "kaputt url")
        for (target in targets) {
            assertEquals(target, BLOCK, NavigationPolicy.decide(target, "https://example.org", isMainFrame = true, hasGesture = true, isRedirect = false))
        }
    }

    @Test
    fun `ohne Tippen kein Wechsel auf fremde Website`() {
        val page = "https://news.example.org/artikel"
        assertEquals(BLOCK, NavigationPolicy.decide("https://ads.example.net/x", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://ads.example.net/x", page, isMainFrame = true, hasGesture = true, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://cdn.example.net/x", page, isMainFrame = true, hasGesture = false, isRedirect = true))
        assertEquals(ALLOW, NavigationPolicy.decide("https://video.example.org/x", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://player.example.net/x", page, isMainFrame = false, hasGesture = false, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://example.net/", null, isMainFrame = true, hasGesture = false, isRedirect = false))
    }

    @Test
    fun `Website-Grenze beachtet zweistufige Endungen`() {
        assertEquals("example.org", NavigationPolicy.siteOf("a.b.example.org"))
        assertEquals("example.co.uk", NavigationPolicy.siteOf("www.example.co.uk"))
        assertEquals("example.co.at", NavigationPolicy.siteOf("Video.Example.CO.AT."))
        assertEquals("localhost", NavigationPolicy.siteOf("localhost"))
        // IP-Adressen sind je für sich eine Website.
        assertEquals("192.0.2.10", NavigationPolicy.siteOf("192.0.2.10"))
        assertEquals("[2001:db8::1]", NavigationPolicy.siteOf("[2001:DB8::1]"))
        assertEquals(BLOCK, NavigationPolicy.decide("https://other.co.uk/", "https://example.co.uk/", isMainFrame = true, hasGesture = false, isRedirect = false))
    }

    @Test
    fun `Adressen, die URI ablehnt, werden über URL gelesen`() {
        // Übernommen aus dem Review (R1-N6), Erwartung umgedreht.
        val pipe = "https://fonts.example.org/css?family=Roboto|Lato"
        val page = "https://www.example.org/"
        assertEquals(ALLOW, NavigationPolicy.decide(pipe, page, isMainFrame = true, hasGesture = true, isRedirect = false))
        assertEquals(BLOCK, NavigationPolicy.decide("https://ads.example.net/x?a=1|2", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://www.example.org/a|b", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        assertEquals(ALLOW, NavigationPolicy.decide("https://my_cdn.example.org/x", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        // Backslash oder Nutzerangabe: Host wäre mehrdeutig, also gesperrt.
        assertEquals(BLOCK, NavigationPolicy.decide("https://ads.example.net\\@www.example.org/", page, isMainFrame = true, hasGesture = false, isRedirect = false))
        assertEquals(BLOCK, NavigationPolicy.decide("https://ads.example.net|x@www.example.org/", page, isMainFrame = true, hasGesture = false, isRedirect = false))
    }

    @Test
    fun `geteilter Text liefert die erste Webadresse`() {
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=42", SharedText.firstUrl("Schau mal: https://youtu.be/dQw4w9WgXcQ?t=42"))
        assertEquals("https://www.example.org/video", SharedText.firstUrl("Tolles Video (https://www.example.org/video)."))
        assertEquals("HTTP://example.org/a", SharedText.firstUrl("HTTP://example.org/a b https://example.net/"))
        assertEquals("https://de.example.org/wiki/Alien_(Film)", SharedText.firstUrl("Siehe https://de.example.org/wiki/Alien_(Film)!"))
        assertEquals("https://example.org/a'b'", SharedText.firstUrl("'https://example.org/a'b''"))
        assertNull(SharedText.firstUrl("kein Link hier"))
        assertNull(SharedText.firstUrl("ftp://example.org/datei"))
        assertNull(SharedText.firstUrl(null))
        assertNull(SharedText.firstUrl("https://"))
        assertNull(SharedText.firstUrl("https://example.org/" + "a".repeat(9_000)))
    }
}
