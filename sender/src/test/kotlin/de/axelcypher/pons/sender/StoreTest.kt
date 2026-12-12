package de.axelcypher.pons.sender

import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.sender.cast.FoundReceiver
import de.axelcypher.pons.sender.discovery.DiscoveryRecords
import de.axelcypher.pons.sender.store.Bookmarks
import de.axelcypher.pons.sender.store.ReceiverStore
import de.axelcypher.pons.sender.store.Sealer
import java.io.File
import java.net.InetAddress
import java.nio.file.Files
import java.security.GeneralSecurityException
import java.security.ProviderException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoreTest {
    private val random = SecureRandom()

    /** AES-GCM wie im Keystore, nur mit festem Schlüssel. */
    private class TestSealer(private val key: ByteArray = ByteArray(32) { it.toByte() }) : Sealer {
        override fun seal(plain: ByteArray): ByteArray {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv)) }
            return iv + c.doFinal(plain)
        }

        override fun open(sealed: ByteArray): ByteArray {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
            }
            return c.doFinal(sealed, 12, sealed.size - 12)
        }
    }

    private fun receiver(name: String) = PairedReceiver(Ids.generate(random), name, ByteArray(32).also(random::nextBytes))

    @Test
    fun `speichert verschlüsselt, lädt wieder und merkt sich die Auswahl`() {
        val dir = Files.createTempDirectory("pons").toFile()
        val file = File(dir, "receivers.bin")
        val store = ReceiverStore(file, TestSealer())
        val a = receiver("Wohnzimmer")
        val b = receiver("Küche")
        store.add(a)
        store.add(b)
        assertEquals(b.id, store.state.value.selected?.id)
        store.select(a.id)
        assertFalse("Schlüssel darf nicht im Klartext stehen", String(file.readBytes(), Charsets.ISO_8859_1).contains("Wohnzimmer"))

        val reloaded = ReceiverStore(file, TestSealer())
        assertEquals(listOf("Wohnzimmer", "Küche"), reloaded.state.value.list.map { it.name })
        assertEquals(a.id, reloaded.state.value.selected?.id)
        assertArrayEquals(a.key, reloaded.state.value.selected?.key)

        reloaded.remove(a.id)
        assertEquals(b.id, reloaded.state.value.selected?.id)
        reloaded.select("unbekannt")
        assertEquals(b.id, reloaded.state.value.selected?.id)
    }

    @Test
    fun `gleiche ID ersetzt den alten Eintrag`() {
        val store = ReceiverStore(File(Files.createTempDirectory("pons").toFile(), "r.bin"), TestSealer())
        val a = receiver("Alt")
        store.add(a)
        store.add(PairedReceiver(a.id, "Neu", ByteArray(32)))
        assertEquals(listOf("Neu"), store.state.value.list.map { it.name })
    }

    @Test
    fun `kaputte Datei oder fremder Schlüssel ergeben eine leere Liste`() {
        val dir = Files.createTempDirectory("pons").toFile()
        val file = File(dir, "receivers.bin")
        ReceiverStore(file, TestSealer()).add(receiver("TV"))
        assertTrue(ReceiverStore(file, TestSealer(ByteArray(32) { 9 })).state.value.list.isEmpty())
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertTrue(ReceiverStore(file, TestSealer()).state.value.list.isEmpty())
        val failing = object : Sealer {
            override fun seal(plain: ByteArray) = plain

            override fun open(sealed: ByteArray): ByteArray = throw GeneralSecurityException("weg")
        }
        assertNull(ReceiverStore(file, failing).state.value.selected)
    }

    @Test
    fun `Speicherfehler wirft nicht, die Liste im Speicher gilt weiter`() {
        val file = File(Files.createTempDirectory("pons").toFile(), "r.bin")
        val brokenKey = object : Sealer {
            override fun seal(plain: ByteArray): ByteArray = throw GeneralSecurityException("Schlüssel ungültig")

            override fun open(sealed: ByteArray): ByteArray = sealed
        }
        val store = ReceiverStore(file, brokenKey)
        val a = receiver("A")
        val b = receiver("B")
        assertFalse(store.add(a))
        assertFalse(store.add(b))
        assertFalse(store.select(a.id))
        assertEquals(a.id, store.state.value.selected?.id)
        assertFalse(store.remove(a.id))
        assertEquals(listOf(b.id), store.state.value.list.map { it.id })
        assertFalse(file.exists())

        val crashing = object : Sealer {
            override fun seal(plain: ByteArray): ByteArray = throw IllegalStateException("Keystore")

            override fun open(sealed: ByteArray): ByteArray = sealed
        }
        assertFalse(ReceiverStore(file, crashing).add(a))

        // Übernommen aus dem Review (R1-M2): Laufzeitfehler des Keystores beim Laden ergibt eine leere Liste.
        file.writeBytes(ByteArray(64) { 1 })
        val providerFailure = object : Sealer {
            override fun seal(plain: ByteArray): ByteArray = plain

            override fun open(sealed: ByteArray): ByteArray = throw ProviderException("Keystore operation failed")
        }
        val before = file.readBytes()
        val unreadable = ReceiverStore(file, providerFailure)
        assertTrue(unreadable.state.value.list.isEmpty())
        // Vielleicht nur vorübergehend: Die Datei bleibt, Änderungen gelten nur im Speicher.
        assertFalse(unreadable.add(a))
        assertEquals(listOf(a.id), unreadable.state.value.list.map { it.id })
        assertArrayEquals(before, file.readBytes())
        assertTrue(ReceiverStore(File(file.parentFile, "ok.bin"), TestSealer()).add(a))
    }

    @Test
    fun `Lesezeichen anlegen, umbenennen, löschen, begrenzen`() {
        var list = Bookmarks.add(emptyList(), "  Nachrichten \u0007", "https://www.example.org/")
        list = Bookmarks.add(list, "", "https://video.example.net/a")
        assertEquals(listOf("Nachrichten", "video.example.net"), list.map { it.title })
        list = Bookmarks.add(list, "Doppelt", "https://www.example.org/")
        assertEquals(2, list.size)
        assertEquals("Doppelt", list.first().title)
        list = Bookmarks.rename(list, "https://video.example.net/a", "Videos")
        assertTrue(Bookmarks.contains(list, "https://video.example.net/a"))
        assertEquals(list, Bookmarks.decode(Bookmarks.encode(list)))
        list = Bookmarks.remove(list, "https://www.example.org/")
        assertEquals(listOf("Videos"), list.map { it.title })
        var full = emptyList<de.axelcypher.pons.sender.store.Bookmark>()
        repeat(Bookmarks.MAX_BOOKMARKS + 5) { full = Bookmarks.add(full, "t$it", "https://example.org/$it") }
        assertEquals(Bookmarks.MAX_BOOKMARKS, full.size)
        assertTrue(Bookmarks.decode("kaputt").isEmpty())
        assertTrue(Bookmarks.decode(null).isEmpty())
    }

    @Test
    fun `NSD-Einträge werden geprüft`() {
        val address = InetAddress.getByName("192.0.2.30")
        val id = Ids.generate(random)
        assertEquals(
            FoundReceiver(id, "Wohnzimmer", address, 47_610),
            DiscoveryRecords.toReceiver("Wohnzimmer", mapOf("id" to id.toByteArray(), "v" to "1".toByteArray()), address, 47_610),
        )
        assertEquals("Fernseher", DiscoveryRecords.toReceiver("\u0001", mapOf("id" to id.toByteArray()), address, 1)?.name)
        assertNull(DiscoveryRecords.toReceiver("TV", mapOf("id" to "zu kurz".toByteArray()), address, 47_610))
        assertNull(DiscoveryRecords.toReceiver("TV", mapOf("id" to id.toByteArray(), "v" to "2".toByteArray()), address, 47_610))
        assertNull(DiscoveryRecords.toReceiver("TV", emptyMap(), address, 47_610))
        assertNull(DiscoveryRecords.toReceiver("TV", mapOf("id" to id.toByteArray()), null, 47_610))
        assertNull(DiscoveryRecords.toReceiver("TV", mapOf("id" to id.toByteArray()), address, 0))
    }
}
