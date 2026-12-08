package de.axelcypher.pons.sender

import de.axelcypher.pons.sender.filter.HostBlocklist
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostBlocklistTest {
    private val list = HostBlocklist.parse(
        sequenceOf(
            "# Kommentar",
            "0.0.0.0 ads.example.org",
            "127.0.0.1\ttracker.example.net # Rest",
            "plain.example.com",
            "0.0.0.0 localhost",
            "0.0.0.0 0.0.0.0",
            "0.0.0.0 1.2.3.4",
            "0.0.0.0 UPPER.Example.ORG.",
            "10.0.0.1 nicht-gesperrt.example.org",
            "0.0.0.0 kaputt..example.org",
            "",
        ),
    )

    @Test
    fun `liest Hosts-Format und reine Namen, ignoriert Kommentare und Sonderfälle`() {
        assertEquals(4, list.size)
        assertTrue(list.isBlocked("ads.example.org"))
        assertTrue(list.isBlocked("tracker.example.net"))
        assertTrue(list.isBlocked("plain.example.com"))
        assertTrue(list.isBlocked("upper.example.org"))
        assertFalse(list.isBlocked("localhost"))
        assertFalse(list.isBlocked("nicht-gesperrt.example.org"))
    }

    @Test
    fun `sperrt Unterdomains, aber keine ähnlichen Namen`() {
        assertTrue(list.isBlocked("x.y.ads.example.org"))
        assertTrue(list.isBlocked("ADS.EXAMPLE.ORG."))
        assertFalse(list.isBlocked("bads.example.org"))
        assertFalse(list.isBlocked("example.org"))
        assertFalse(list.isBlocked("org"))
    }

    @Test
    fun `leere Eingaben und IP-Literale sind nie gesperrt`() {
        assertFalse(list.isBlocked(null))
        assertFalse(list.isBlocked(""))
        assertFalse(list.isBlocked("[::1]"))
        assertFalse(list.isBlocked("1.2.3.4"))
        assertFalse(HostBlocklist.EMPTY.isBlocked("ads.example.org"))
    }

    @Test
    fun `mitgelieferte Liste lädt und sperrt bekannte Werbe-Hosts`() {
        val asset = File("src/main/assets/blocklist/hosts.txt")
        val real = asset.bufferedReader().use(HostBlocklist::parse)
        assertTrue("zu wenige Einträge: ${real.size}", real.size > 50_000)
        assertTrue(real.isBlocked("ad.doubleclick.net"))
        assertTrue(real.isBlocked("x.ad.doubleclick.net"))
        assertFalse(real.isBlocked("example.org"))
        assertTrue(File("src/main/assets/blocklist/LICENSE.txt").readText().contains("MIT License"))
    }
}
