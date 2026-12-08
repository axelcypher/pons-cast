package de.axelcypher.pons.update

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

class UpdateClientTest {
    private val apk = ByteArray(200_000) { (it % 251).toByte() }
    private val sha = MessageDigest.getInstance("SHA-256").digest(apk).joinToString("") { "%02x".format(it) }
    private val url = "https://github.com/axelcypher/pons-cast/releases/download/v0.2.0/pons-cast-receiver-0.2.0-57.apk"

    private fun candidate(size: Long = apk.size.toLong(), sha256: String? = sha) =
        UpdateCandidate(App.RECEIVER, "v0.2.0", "0.2.0", 57, url, size, sha256)

    private fun fetcher(status: Int = 200, body: ByteArray, length: Long = body.size.toLong()) =
        HttpFetcher { _, _ -> HttpStream(status, length, ByteArrayInputStream(body)) }

    private fun tempDir(): File = Files.createTempDirectory("pons-update").toFile()

    @Test
    fun `liest das neueste Release und ignoriert unbekannte Felder`() {
        val json = """{"tag_name":"v0.2.0","draft":false,"prerelease":false,"html_url":"x",
            "assets":[{"name":"pons-cast-receiver-0.2.0-57.apk","browser_download_url":"$url","size":5,"digest":"sha256:$sha","uploader":{}}]}"""
        val release = UpdateClient(fetcher(body = json.toByteArray())).latestRelease()
        assertEquals("v0.2.0", release?.tagName)
        assertEquals("sha256:$sha", release?.assets?.single()?.digest)
    }

    @Test
    fun `ohne Release null, andere Fehler als UpdateException`() {
        assertNull(UpdateClient(fetcher(404, ByteArray(0))).latestRelease())
        expectFailure { UpdateClient(fetcher(403, ByteArray(0))).latestRelease() }
        expectFailure { UpdateClient(fetcher(200, "kein json".toByteArray())).latestRelease() }
    }

    @Test
    fun `Download mit passender Größe und Prüfsumme`() {
        val target = File(tempDir(), "update.apk")
        var progress = 0L
        UpdateClient(fetcher(body = apk)).download(candidate(), target) { progress = it }
        assertArrayEquals(apk, target.readBytes())
        assertEquals(apk.size.toLong(), progress)
    }

    @Test
    fun `falsche Prüfsumme, falsche Größe oder Abbruch hinterlassen keine Datei`() {
        val dir = tempDir()
        val target = File(dir, "update.apk")
        expectFailure { UpdateClient(fetcher(body = apk)).download(candidate(sha256 = "0".repeat(64)), target) }
        expectFailure { UpdateClient(fetcher(body = apk)).download(candidate(size = apk.size - 1L), target) }
        expectFailure { UpdateClient(fetcher(body = apk, length = -1)).download(candidate(size = apk.size + 1L), target) }
        expectFailure { UpdateClient(fetcher(status = 500, body = ByteArray(0))).download(candidate(), target) }
        assertFalse(target.exists())
        assertEquals(0, dir.listFiles()?.size)
    }

    @Test
    fun `ohne Digest reicht die Größe`() {
        val target = File(tempDir(), "update.apk")
        UpdateClient(fetcher(body = apk)).download(candidate(sha256 = null), target)
        assertEquals(apk.size.toLong(), target.length())
    }

    private fun expectFailure(block: () -> Unit) {
        try {
            block()
        } catch (_: UpdateException) {
            return
        }
        fail("UpdateException erwartet")
    }
}
