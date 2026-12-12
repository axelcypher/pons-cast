package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.Transport
import de.axelcypher.pons.sender.proxy.ProxySource
import java.net.InetAddress

/** Ein Fernseher im Heimnetz, wie die Gerätesuche ihn gefunden hat. */
data class FoundReceiver(val id: String, val name: String, val address: InetAddress, val port: Int)

/** Sucht die aktuelle Adresse eines Fernsehers über seine ID (IPs ändern sich). */
fun interface ReceiverLocator {
    /**
     * `null`, wenn er in kurzer Zeit nicht auftaucht. Mit [fresh] gilt eine schon bekannte Adresse
     * nicht: die Suche löst neu auf (nach einem Netzfehler, die IP kann sich geändert haben).
     */
    suspend fun locate(receiverId: String, fresh: Boolean): FoundReceiver?
}

/** Baut den [Transport] zu einem gefundenen Fernseher. */
fun interface TransportFactory {
    fun create(receiver: FoundReceiver): Transport
}

/** Startet und beendet den Proxy-Modus (in der App mit Vordergrunddienst). */
interface ProxyHost {
    /** Startet den Proxy für [source], nur erreichbar für [tv]; liefert die Adresse für `play`. */
    fun start(source: ProxySource, tv: InetAddress): String

    fun stop()
}
