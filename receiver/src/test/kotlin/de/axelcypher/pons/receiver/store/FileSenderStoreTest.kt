package de.axelcypher.pons.receiver.store

import de.axelcypher.pons.protocol.PairedSender
import java.io.File
import java.io.IOException
import java.nio.file.Files
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class FileSenderStoreTest {
    /** Attrappe: „verpackt“ mit XOR und Präfix, damit man sieht, dass der Klartext nie in der Datei steht. */
    private class XorWrapper(var broken: Boolean = false) : KeyWrapper {
        var wraps = 0

        override fun wrap(plain: ByteArray): ByteArray {
            wraps++
            return byteArrayOf(0x55) + plain.map { (it.toInt() xor 0x5A).toByte() }
        }

        override fun unwrap(wrapped: ByteArray): ByteArray {
            check(!broken) { "Schlüssel weg" }
            require(wrapped[0] == 0x55.toByte())
            return wrapped.drop(1).map { (it.toInt() xor 0x5A).toByte() }.toByteArray()
        }
    }

    private val dir: File = Files.createTempDirectory("pons-store").toFile()
    private val file = File(dir, "senders.json")
    private val key = ByteArray(32) { it.toByte() }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun sender(id: String = "a".repeat(22), name: String = "Tablet", at: Long = 1L) = PairedSender(id, name, key, at)

    @Test
    fun `speichern, finden, entfernen`() {
        val store = FileSenderStore(file, XorWrapper())
        assertNull(store.find("a".repeat(22)))
        store.save(sender())
        assertEquals("Tablet", store.find("a".repeat(22))?.name)
        assertEquals(listOf(SenderSummary("a".repeat(22), "Tablet", 1L)), store.list.value)
        store.remove("a".repeat(22))
        assertNull(store.find("a".repeat(22)))
        assertTrue(store.list.value.isEmpty())
    }

    @Test
    fun `bleibt über einen Neustart erhalten, Schlüssel nur verpackt`() {
        val wrapper = XorWrapper()
        FileSenderStore(file, wrapper).save(sender())
        assertTrue(wrapper.wraps > 0)
        val text = file.readText()
        assertFalse("Klartext-Schlüssel in der Datei", text.contains(Hex.encode(key)))
        val reloaded = FileSenderStore(file, wrapper).find("a".repeat(22))
        assertArrayEquals(key, reloaded?.key)
        assertEquals(1L, reloaded?.pairedAtMs)
        assertFalse(File(dir, "senders.json.tmp").exists())
    }

    @Test
    fun `erneutes Koppeln ersetzt den Eintrag und rückt ihn ans Ende`() {
        val store = FileSenderStore(file, XorWrapper())
        store.save(sender("a".repeat(22), "Alt", 1))
        store.save(sender("b".repeat(22), "Handy", 2))
        store.save(sender("a".repeat(22), "Tablet", 3))
        assertEquals(listOf("Handy", "Tablet"), store.list.value.map { it.name })
    }

    @Test
    fun `kaputte Datei wird beiseitegelegt, nicht überschrieben`() {
        file.writeText("{kein json")
        val store = FileSenderStore(file, XorWrapper())
        assertTrue(store.list.value.isEmpty())
        assertEquals("{kein json", File(dir, "senders.json.bad").readText())
        store.save(sender())
        assertEquals("{kein json", File(dir, "senders.json.bad").readText())
        assertEquals("Tablet", FileSenderStore(file, XorWrapper()).find("a".repeat(22))?.name)
    }

    @Test
    fun `nicht lesbare Datei wird nie überschrieben und später erneut gelesen`() {
        file.mkdirs() // Lesen scheitert mit IOException
        val wrapper = XorWrapper()
        val store = FileSenderStore(file, wrapper)
        try {
            store.save(sender("b".repeat(22), "Handy", 2))
            fail("erwartet Fehler beim Speichern")
        } catch (_: IOException) {
            assertTrue(file.isDirectory)
        }
        // Datei wieder lesbar: Der nächste Zugriff liest sie und findet den alten Eintrag.
        file.delete()
        FileSenderStore(file, wrapper).save(sender())
        assertEquals("Tablet", store.find("a".repeat(22))?.name)
    }

    @Test
    fun `nicht zu öffnende Schlüssel gelten nicht als gekoppelt, bleiben aber erhalten`() {
        val wrapper = XorWrapper()
        FileSenderStore(file, wrapper).save(sender())
        wrapper.broken = true
        val locked = FileSenderStore(file, wrapper)
        assertNull(locked.find("a".repeat(22)))
        assertEquals(listOf("Tablet"), locked.list.value.map { it.name })
        // Ein anderer Sender wird gespeichert, der gesperrte Eintrag bleibt unverändert in der Datei.
        wrapper.broken = false
        locked.save(sender("b".repeat(22), "Handy", 2))
        val reopened = FileSenderStore(file, wrapper)
        assertArrayEquals(key, reopened.find("a".repeat(22))?.key)
        assertEquals(listOf("Tablet", "Handy"), reopened.list.value.map { it.name })
    }

    @Test
    fun `gesperrter Eintrag lässt sich entfernen und durch neues Koppeln ersetzen`() {
        val wrapper = XorWrapper()
        FileSenderStore(file, wrapper).apply {
            save(sender("a".repeat(22), "Tablet", 1))
            save(sender("b".repeat(22), "Handy", 2))
        }
        wrapper.broken = true
        val locked = FileSenderStore(file, wrapper)
        locked.remove("a".repeat(22))
        locked.save(sender("b".repeat(22), "Handy neu", 3))
        assertEquals(listOf("Handy neu"), locked.list.value.map { it.name })
        wrapper.broken = false
        val reopened = FileSenderStore(file, wrapper)
        assertNull(reopened.find("a".repeat(22)))
        assertEquals("Handy neu", reopened.find("b".repeat(22))?.name)
    }

    @Test
    fun `scheitert das Speichern, bleibt der alte Stand`() {
        val store = FileSenderStore(file, XorWrapper())
        store.save(sender("a".repeat(22)))
        dir.setWritable(false)
        try {
            store.save(sender("b".repeat(22)))
            if (dir.canWrite()) return // als root greift der Schreibschutz nicht
            fail("erwartet Fehler beim Speichern")
        } catch (_: Exception) {
            assertNull(store.find("b".repeat(22)))
            assertEquals(1, store.list.value.size)
        } finally {
            dir.setWritable(true)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `falsche Schlüssellänge wird abgelehnt`() {
        FileSenderStore(file, XorWrapper()).save(PairedSender("a".repeat(22), "Tablet", ByteArray(16), 1))
    }

    @Test
    fun `Hex hin und zurück`() {
        val bytes = ByteArray(256) { it.toByte() }
        assertArrayEquals(bytes, Hex.decode(Hex.encode(bytes)))
    }
}
