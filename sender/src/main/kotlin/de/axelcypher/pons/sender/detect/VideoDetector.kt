package de.axelcypher.pons.sender.detect

import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.Validation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Sammelt Videos der aktuellen Seite aus zwei Quellen: Netzwerkanfragen der WebView
 * ([onRequest], aus `shouldInterceptRequest`) und Meldungen des eingeschleusten Skripts über
 * `<video>`-Elemente ([onPageReport]). Alles ist unvertrauenswürdig: Größen sind begrenzt,
 * `blob:`/`data:` wird verworfen, jede Adresse muss [Validation.requireUrl] bestehen.
 * Thread-sicher; die WebView ruft aus mehreren Threads.
 */
class VideoDetector(
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxCandidates: Int = MAX_CANDIDATES,
) {
    private val lock = Any()
    private val byUrl = LinkedHashMap<String, VideoCandidate>()
    private var pagePosition: Long? = null
    private val mutableCandidates = MutableStateFlow<List<VideoCandidate>>(emptyList())

    /** Kandidaten der aktuellen Seite, bester zuerst. */
    val candidates: StateFlow<List<VideoCandidate>> = mutableCandidates.asStateFlow()

    /** Neue Seite: alles vergessen. */
    fun reset() {
        synchronized(lock) {
            byUrl.clear()
            pagePosition = null
            publish()
        }
    }

    /**
     * Seitenwechsel ohne neues Dokument (`pushState`, SPA): Kandidaten vergessen, die vor mehr als
     * [graceMs] zuerst auftauchten, und die alte Position verwerfen. Was kurz vor dem Wechsel kam,
     * gehört oft schon zur neuen Ansicht und bleibt; das laufende Video meldet das Skript ohnehin neu.
     */
    fun navigated(graceMs: Long = NAVIGATION_GRACE_MS) {
        synchronized(lock) {
            val since = clock() - graceMs
            byUrl.values.removeAll { it.firstSeen < since }
            pagePosition = null
            publish()
        }
    }

    /** Eine Anfrage der WebView; [headers] sind ihre Request-Header. Liefert den Kandidaten oder `null`. */
    fun onRequest(url: String, headers: Map<String, String>): VideoCandidate? {
        if (url.length > Validation.MAX_URL_LENGTH) return null
        val hasRange = headers.keys.any { it.equals("Range", ignoreCase = true) }
        val kind = VideoUrls.classifyRequest(url, hasRange) ?: return null
        if (!isSendable(url)) return null
        val referer = headers.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value?.takeIf(::isUsableReferer)
        return add(url, kind, fromPage = false, referer = referer, positionMs = null)
    }

    /** Meldung des Skripts `video-detect.js` (JSON, siehe [PageReport]); Unbrauchbares wird still verworfen. */
    fun onPageReport(json: String) {
        if (json.length > MAX_REPORT_CHARS) return
        val report = try {
            JSON.decodeFromString(PageReport.serializer(), json)
        } catch (_: SerializationException) {
            return
        } catch (_: IllegalArgumentException) {
            return
        }
        val frame = report.frame?.takeIf(::isUsableReferer)
        val position = report.time
            ?.takeIf { it.isFinite() && it > 0 }
            ?.let { (it * 1000).toLong().coerceAtMost(Validation.MAX_POSITION_MS) }
        val sources = buildList {
            add(report.currentSrc to null)
            add(report.src to null)
            report.sources.take(MAX_SOURCES).forEach { add(it.src to it.type) }
        }
        for ((url, type) in sources) {
            if (url.isNullOrBlank() || url.length > Validation.MAX_URL_LENGTH) continue
            val lower = url.lowercase()
            if (lower.startsWith("blob:") || lower.startsWith("data:")) continue
            val kind = VideoUrls.classifyElementSource(url, type?.take(MAX_TYPE_CHARS)) ?: continue
            if (!isSendable(url)) continue
            add(url, kind, fromPage = true, referer = frame, positionMs = position)
        }
        // Bei Streams über Media Source (`blob:`) ist die Position nur am Element bekannt.
        if (position != null) synchronized(lock) { pagePosition = position }
    }

    /** Letzte im Browser gemeldete Wiedergabeposition auf dieser Seite, unabhängig vom Kandidaten. */
    fun pagePositionMs(): Long? = synchronized(lock) { pagePosition }

    private fun add(url: String, kind: VideoKind, fromPage: Boolean, referer: String?, positionMs: Long?): VideoCandidate =
        synchronized(lock) {
            val old = byUrl[url]
            val merged = if (old == null) {
                VideoCandidate(url, kind, fromPage, referer, clock(), positionMs)
            } else {
                old.copy(
                    kind = if (kind.rank > old.kind.rank) kind else old.kind,
                    fromPage = old.fromPage || fromPage,
                    // Der Referer aus der echten Anfrage ist genauer als die Adresse des Rahmens.
                    referer = if (!fromPage && referer != null) referer else old.referer ?: referer,
                    positionMs = positionMs ?: old.positionMs,
                )
            }
            byUrl[url] = merged
            if (byUrl.size > maxCandidates) {
                byUrl.values.sortedWith(ORDER).drop(maxCandidates).forEach { byUrl.remove(it.url) }
            }
            publish()
            merged
        }

    private fun publish() {
        mutableCandidates.value = byUrl.values.sortedWith(ORDER)
    }

    private fun isSendable(url: String): Boolean =
        try {
            Validation.requireUrl(url)
            true
        } catch (_: ProtocolException) {
            false
        }

    private fun isUsableReferer(value: String): Boolean {
        if (value.length > Validation.MAX_HEADER_VALUE || value.any { it.isISOControl() }) return false
        val lower = value.lowercase()
        return (lower.startsWith("http://") || lower.startsWith("https://")) && isSendable(value)
    }

    /** Meldung des Skripts; Felder wie in `assets/video-detect.js`. */
    @Serializable
    internal data class PageReport(
        val currentSrc: String? = null,
        val src: String? = null,
        val sources: List<Source> = emptyList(),
        val time: Double? = null,
        val frame: String? = null,
    )

    @Serializable
    internal data class Source(
        val src: String? = null,
        val type: String? = null,
    )

    companion object {
        const val MAX_CANDIDATES: Int = 30
        const val NAVIGATION_GRACE_MS: Long = 2_000
        const val MAX_REPORT_CHARS: Int = 32_768
        private const val MAX_SOURCES = 8
        private const val MAX_TYPE_CHARS = 100

        /** Rangfolge: Manifeste vor Dateien vor Vermutungen, vom `<video>` bestätigt zuerst, dann das zuerst gesehene. */
        val ORDER: Comparator<VideoCandidate> =
            compareByDescending<VideoCandidate> { it.kind.rank }
                .thenByDescending { it.fromPage }
                .thenBy { it.firstSeen }

        private val JSON = Json {
            ignoreUnknownKeys = true
            isLenient = false
        }
    }
}
