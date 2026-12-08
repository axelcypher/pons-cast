package de.axelcypher.pons.protocol

import kotlin.math.abs

/**
 * Sperre gegen wiederholte Befehle: Eine Nachricht gilt nur, wenn ihre Zeit höchstens
 * [windowMs] von der eigenen Uhr abweicht und ihr IV in diesem Fenster noch nicht vorkam.
 * Erst nach erfolgreicher Entschlüsselung aufrufen, damit Fremde die Liste nicht füllen.
 */
internal class ReplayGuard(
    private val windowMs: Long = Protocol.CLOCK_SKEW_MS,
    private val capacity: Int = 4096,
) {
    enum class Result { ACCEPTED, STALE, REPLAYED }

    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun check(senderId: String, time: Long, nonce: String, now: Long): Result {
        if (abs(now - time) > windowMs) return Result.STALE
        seen.entries.removeAll { it.value < now }
        val key = "$senderId\n$nonce"
        if (key in seen) return Result.REPLAYED
        if (seen.size >= capacity) seen.remove(seen.keys.first())
        // Die Nachricht wäre bis time + windowMs gültig; so lange muss ihr IV gesperrt bleiben.
        seen[key] = time + windowMs
        return Result.ACCEPTED
    }
}
