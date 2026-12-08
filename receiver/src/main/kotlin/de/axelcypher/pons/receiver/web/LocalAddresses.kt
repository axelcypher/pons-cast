package de.axelcypher.pons.receiver.web

import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException

/** Adressen, unter denen die Lesezeichen-Seite im Heimnetz erreichbar ist (für die Anzeige am TV). */
object LocalAddresses {
    /** Private IPv4-Adressen aktiver Schnittstellen, sortiert; leer, wenn kein Netz. */
    fun homeIpv4(): List<String> =
        try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
                .flatMap { it.inetAddresses.toList() }
                .let(::pick)
        } catch (_: SocketException) {
            emptyList()
        }

    internal fun pick(addresses: List<InetAddress>): List<String> =
        addresses.filterIsInstance<Inet4Address>().filter { it.isSiteLocalAddress }.mapNotNull { it.hostAddress }.distinct().sorted()

    fun url(address: String, port: Int): String = "http://$address:$port/"
}
