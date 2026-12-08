package de.axelcypher.pons.receiver

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NamingTest {
    @Test
    fun `Namensregeln`() {
        assertTrue(NameRules.isValid("Fernseher"))
        assertTrue(NameRules.isValid("Wohnzimmer-TV Ü"))
        assertFalse(NameRules.isValid(""))
        assertFalse(NameRules.isValid(" Fernseher"))
        assertFalse(NameRules.isValid("a".repeat(NameRules.MAX_LENGTH + 1)))
        assertFalse(NameRules.isValid("TV\nZwei"))
    }

    @Test
    fun `NSD-Namen werden auf 63 Bytes gekürzt, ohne Zeichen zu zerteilen`() {
        assertEquals("Fernseher", NsdNames.fit("Fernseher"))
        val umlauts = "ä".repeat(40)
        val fitted = NsdNames.fit(umlauts)
        assertEquals(31, fitted.length)
        assertTrue(fitted.toByteArray(Charsets.UTF_8).size <= NsdNames.MAX_BYTES)
        val emoji = "📺".repeat(20)
        assertEquals("📺".repeat(15), NsdNames.fit(emoji))
    }

    @Test
    fun `Zeitangaben`() {
        assertEquals("0:00", TimeText.format(-5))
        assertEquals("1:05", TimeText.format(65_400))
        assertEquals("1:02:03", TimeText.format(3_723_000))
    }

    @Test
    fun `Fernbedienung im Player`() {
        assertEquals(PlayerKeys.Action.TOGGLE, PlayerKeys.actionFor(KeyEvent.KEYCODE_DPAD_CENTER))
        assertEquals(PlayerKeys.Action.TOGGLE, PlayerKeys.actionFor(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals(PlayerKeys.Action.BACK_10, PlayerKeys.actionFor(KeyEvent.KEYCODE_DPAD_LEFT))
        assertEquals(PlayerKeys.Action.FORWARD_10, PlayerKeys.actionFor(KeyEvent.KEYCODE_DPAD_RIGHT))
        assertEquals(PlayerKeys.Action.CLOSE, PlayerKeys.actionFor(KeyEvent.KEYCODE_BACK))
        assertNull(PlayerKeys.actionFor(KeyEvent.KEYCODE_VOLUME_UP))
        assertNull(PlayerKeys.actionFor(KeyEvent.KEYCODE_HOME))
    }
}
