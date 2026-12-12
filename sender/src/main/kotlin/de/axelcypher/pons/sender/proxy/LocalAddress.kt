package de.axelcypher.pons.sender.proxy

import java.io.IOException
import java.net.DatagramSocket
import java.net.InetAddress

/** Eigene Adresse im Heimnetz, über die [target] erreichbar ist (ohne ein Paket zu senden). */
object LocalAddress {
    fun towards(target: InetAddress): InetAddress? =
        try {
            DatagramSocket().use { socket ->
                // UDP-"connect" legt nur die Route fest; dabei wählt das System die passende Schnittstelle.
                socket.connect(target, DISCARD_PORT)
                socket.localAddress?.takeUnless { it.isAnyLocalAddress || it.isLoopbackAddress }
            }
        } catch (_: IOException) {
            null
        } catch (_: RuntimeException) {
            // JDK und Android melden eine fehlende Route unterschiedlich (UncheckedIOException, SecurityException).
            null
        }

    private const val DISCARD_PORT = 9
}
