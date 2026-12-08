package de.axelcypher.pons.sender.discovery

import de.axelcypher.pons.protocol.Protocol
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.sender.cast.FoundReceiver
import java.net.InetAddress

/** Prüft einen NSD-Eintrag des Empfängers (TXT `id`, `v`); alles darin ist unvertrauenswürdig. */
object DiscoveryRecords {
    fun toReceiver(serviceName: String?, attributes: Map<String, ByteArray?>, address: InetAddress?, port: Int): FoundReceiver? {
        if (address == null || port !in 1..65_535) return null
        val id = attributes["id"]?.toString(Charsets.UTF_8) ?: return null
        val version = attributes["v"]?.toString(Charsets.UTF_8)?.toIntOrNull()
        if (version != null && version != Protocol.VERSION) return null
        try {
            Validation.requireId("receiverId", id)
        } catch (_: ProtocolException) {
            return null
        }
        val name = serviceName
            ?.filterNot { it.isISOControl() }
            ?.trim()
            ?.take(Validation.MAX_NAME_LENGTH)
            ?.ifEmpty { null }
            ?: "Fernseher"
        return FoundReceiver(id, name, address, port)
    }
}
