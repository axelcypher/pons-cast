package de.axelcypher.pons.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UpdateSelectorTest {
    private val base = "https://github.com/axelcypher/pons-cast/releases/download/v0.2.0/"
    private val sha = "a".repeat(64)

    private fun asset(name: String, size: Long = 1000, digest: String? = "sha256:$sha", url: String = base + name) =
        GitHubAsset(name = name, downloadUrl = url, size = size, digest = digest)

    private fun release(vararg assets: GitHubAsset, draft: Boolean = false, prerelease: Boolean = false) =
        GitHubRelease(tagName = "v0.2.0", draft = draft, prerelease = prerelease, assets = assets.toList())

    @Test
    fun `Dateiname hin und zurück`() {
        val name = AssetName.format(App.RECEIVER, "0.2.0", 57)
        assertEquals("pons-cast-receiver-0.2.0-57.apk", name)
        assertEquals(AssetName.Parsed(App.RECEIVER, "0.2.0", 57), AssetName.parse(name))
        assertNull(AssetName.parse("pons-cast-receiver-0.2.0-57.aab"))
        assertNull(AssetName.parse("pons-cast-tv-0.2.0-57.apk"))
        assertNull(AssetName.parse("pons-cast-receiver-0.2-57.apk"))
    }

    @Test
    fun `wählt das passende neuere Asset der eigenen App`() {
        val candidate = UpdateSelector.select(
            release(asset("pons-cast-receiver-0.2.0-57.apk"), asset("pons-cast-sender-0.2.0-57.apk"), asset("pons-cast-receiver-0.2.0-57.aab")),
            App.SENDER,
            installedVersionCode = 40,
        )
        assertEquals(
            UpdateCandidate(App.SENDER, "v0.2.0", "0.2.0", 57, base + "pons-cast-sender-0.2.0-57.apk", 1000, sha),
            candidate,
        )
    }

    @Test
    fun `nichts bei gleicher oder älterer Version, Entwurf oder Vorabversion`() {
        val assets = arrayOf(asset("pons-cast-receiver-0.2.0-57.apk"))
        assertNull(UpdateSelector.select(release(*assets), App.RECEIVER, 57))
        assertNull(UpdateSelector.select(release(*assets), App.RECEIVER, 80))
        assertNull(UpdateSelector.select(release(*assets, draft = true), App.RECEIVER, 1))
        assertNull(UpdateSelector.select(release(*assets, prerelease = true), App.RECEIVER, 1))
    }

    @Test
    fun `nur Downloads aus dem eigenen Repo über HTTPS und mit plausibler Größe`() {
        val name = "pons-cast-receiver-0.2.0-57.apk"
        assertNull(UpdateSelector.select(release(asset(name, url = "http://github.com/axelcypher/pons-cast/releases/download/v0.2.0/$name")), App.RECEIVER, 1))
        assertNull(UpdateSelector.select(release(asset(name, url = "https://github.com/someone/else/releases/download/v0.2.0/$name")), App.RECEIVER, 1))
        assertNull(UpdateSelector.select(release(asset(name, url = "https://evil.example/$name")), App.RECEIVER, 1))
        assertNull(UpdateSelector.select(release(asset(name, size = 0)), App.RECEIVER, 1))
        assertNull(UpdateSelector.select(release(asset(name, size = UpdateSelector.MAX_APK_BYTES + 1)), App.RECEIVER, 1))
    }

    @Test
    fun `ohne gültigen Digest bleibt die Prüfsumme leer`() {
        assertNull(UpdateSelector.select(release(asset("pons-cast-receiver-0.2.0-57.apk", digest = null)), App.RECEIVER, 1)?.sha256)
        assertNull(UpdateSelector.select(release(asset("pons-cast-receiver-0.2.0-57.apk", digest = "md5:abc")), App.RECEIVER, 1)?.sha256)
    }
}
