package de.axelcypher.pons.sender.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.view.View
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.net.toUri
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import de.axelcypher.pons.sender.BuildConfig
import de.axelcypher.pons.sender.cast.PageContext
import de.axelcypher.pons.sender.detect.VideoDetector
import de.axelcypher.pons.sender.filter.HostBlocklist
import java.io.ByteArrayInputStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** Zustand des Browsers für die Oberfläche. */
data class BrowserState(
    val url: String? = null,
    val title: String? = null,
    val progress: Int = 100,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    /** Vollbild-Video der Seite (`onShowCustomView`). */
    val fullscreen: View? = null,
    /** Steigt, wenn die WebView neu erzeugt wurde (Absturz des Renderers). */
    val generation: Int = 0,
)

/**
 * Die WebView des Senders samt Werbefilter ([HostBlocklist]), Pop-up-Sperre ([NavigationPolicy],
 * keine neuen Fenster), Videoerkennung ([VideoDetector] über Netzwerkanfragen und das Skript
 * `video-detect.js`) und eingeschränkten Rechten (kein Dateizugriff, keine Kamera, kein Standort).
 */
class BrowserController(
    private val context: Context,
    private val blocklist: () -> HostBlocklist,
    private val detector: VideoDetector,
    private val script: String,
) {
    private val mutableState = MutableStateFlow(BrowserState())
    val state: StateFlow<BrowserState> = mutableState.asStateFlow()

    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null

    var webView: WebView = create()
        private set

    fun load(url: String) {
        webView.loadUrl(url)
    }

    fun back() {
        if (webView.canGoBack()) webView.goBack()
    }

    fun forward() {
        if (webView.canGoForward()) webView.goForward()
    }

    fun reload() {
        webView.reload()
    }

    fun exitFullscreen() {
        fullscreenCallback?.onCustomViewHidden()
        fullscreenCallback = null
        mutableState.update { it.copy(fullscreen = null) }
    }

    /** Pausiert alle Videos der Seite (auch in Rahmen), nachdem das Video an den Fernseher ging. */
    fun pauseVideos() {
        webView.evaluateJavascript("window.__ponsCast && window.__ponsCast.pauseAll()", null)
    }

    fun page(): PageContext = PageContext(webView.url ?: mutableState.value.url.orEmpty(), webView.title, webView.settings.userAgentString)

    fun cookieFor(url: String): String? = CookieManager.getInstance().getCookie(url)

    fun onPause() {
        webView.onPause()
        CookieManager.getInstance().flush()
    }

    fun onResume() {
        webView.onResume()
    }

    fun destroy() {
        webView.destroy()
    }

    @SuppressLint("SetJavaScriptEnabled") // Video-Seiten brauchen JavaScript; die Brücke nimmt nur geprüfte Meldungen an.
    private fun create(): WebView {
        val view = WebView(context)
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            setSupportMultipleWindows(true)
            javaScriptCanOpenWindowsAutomatically = false
            builtInZoomControls = true
            displayZoomControls = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            // Schriftgröße folgt der Systemeinstellung, wie im Chrome-Browser.
            textZoom = (context.resources.configuration.fontScale * 100).toInt().coerceIn(50, 300)
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
        view.addJavascriptInterface(Bridge(detector), BRIDGE_NAME)
        // Ab WebView 85 läuft das Skript in jedem Rahmen vor der Seite, sonst nur im Hauptrahmen nach dem Laden.
        var documentStart = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, script, setOf("*"))
            documentStart = true
        }
        view.webViewClient = Client(injectOnFinish = !documentStart)
        view.webChromeClient = Chrome()
        // Downloads werden ignoriert: keine Dateien auf dem Tablet ablegen.
        view.setDownloadListener { _, _, _, _, _ -> }
        return view
    }

    private fun recreate() {
        val old = webView
        val lastUrl = mutableState.value.url
        webView = create()
        runCatching { old.destroy() }
        mutableState.update { it.copy(generation = it.generation + 1, fullscreen = null, progress = 100) }
        lastUrl?.let(webView::loadUrl)
    }

    private inner class Client(private val injectOnFinish: Boolean) : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (blocklist().isBlocked(url.host)) {
                return if (request.isForMainFrame) blockedPage(url) else emptyResponse()
            }
            val scheme = url.scheme?.lowercase()
            if (scheme == "http" || scheme == "https") detector.onRequest(url.toString(), request.requestHeaders.orEmpty())
            return null
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            NavigationPolicy.decide(
                target = request.url.toString(),
                currentPage = view.url,
                isMainFrame = request.isForMainFrame,
                hasGesture = request.hasGesture(),
                isRedirect = request.isRedirect,
            ) == NavigationPolicy.Decision.BLOCK

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            detector.reset()
            mutableState.update { it.copy(url = url, title = null) }
        }

        override fun onPageFinished(view: WebView, url: String?) {
            if (injectOnFinish) view.evaluateJavascript(script, null)
            mutableState.update { it.copy(url = url ?: it.url, title = view.title, canGoBack = view.canGoBack(), canGoForward = view.canGoForward()) }
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            // Neuer Pfad ohne Neuladen (pushState): alte Kandidaten weg. Nur Query oder # geändert
            // (replaceState mit ?t= o. Ä.) zählt nicht, sonst verschwände das laufende Video.
            val previous = mutableState.value.url
            if (!isReload && url != null && previous != null && pathOf(url) != pathOf(previous)) {
                detector.navigated()
            }
            mutableState.update { it.copy(url = url ?: it.url, canGoBack = view.canGoBack(), canGoForward = view.canGoForward()) }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            // Abgestürzte Seite: WebView ersetzen statt die App zu beenden.
            if (view === webView) recreate()
            return true
        }
    }

    private inner class Chrome : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            mutableState.update { it.copy(progress = newProgress) }
        }

        override fun onReceivedTitle(view: WebView, title: String?) {
            mutableState.update { it.copy(title = title) }
        }

        /** Keine neuen Fenster. Tippt die Nutzerin auf einen Link mit `target=_blank`, öffnet er im selben Fenster. */
        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
            val hit = view.hitTestResult
            val link = hit.extra?.takeIf { hit.type == WebView.HitTestResult.SRC_ANCHOR_TYPE }
            if (isUserGesture && link != null && AddressInput.isWebUrl(link) && !blocklist().isBlocked(link.toUri().host)) {
                view.loadUrl(link)
            }
            return false
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            fullscreenCallback = callback
            mutableState.update { it.copy(fullscreen = view) }
        }

        override fun onHideCustomView() {
            fullscreenCallback = null
            mutableState.update { it.copy(fullscreen = null) }
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String?, callback: GeolocationPermissions.Callback?) {
            callback?.invoke(origin, false, false)
        }

        override fun onShowFileChooser(view: WebView?, filePathCallback: ValueCallback<Array<Uri>>?, params: FileChooserParams?): Boolean {
            filePathCallback?.onReceiveValue(null)
            return true
        }
    }

    /** Brücke für `video-detect.js`; einzige Methode, Eingaben prüft [VideoDetector]. */
    private class Bridge(private val detector: VideoDetector) {
        @JavascriptInterface
        fun report(json: String?) {
            if (json != null) detector.onPageReport(json)
        }
    }

    private companion object {
        const val BRIDGE_NAME = "PonsCastBridge"

        /** Adresse ohne Query und Fragment (Schema, Host, Pfad). */
        fun pathOf(url: String): String = url.substringBefore('#').substringBefore('?')

        fun emptyResponse(): WebResourceResponse = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        fun blockedPage(url: Uri): WebResourceResponse {
            val host = (url.host ?: "").filter { it.isLetterOrDigit() || it == '.' || it == '-' }
            val html = """
                <!doctype html><html lang="de"><head><meta name="viewport" content="width=device-width,initial-scale=1">
                <style>body{background:#161616;color:#f2f2f2;font:15px/1.45 Roboto,sans-serif;padding:16px}h1{font-size:20px;font-weight:600}b{font-weight:600;color:#f2f2f2}p{color:#a6a6a6}</style></head>
                <body><h1>Gesperrt</h1><p><b>$host</b> steht auf der Liste für Werbung und Tracker.</p>
                <p>Mit dem Pfeil oben links geht es zurück.</p></body></html>
            """.trimIndent()
            return WebResourceResponse("text/html", "utf-8", ByteArrayInputStream(html.toByteArray(Charsets.UTF_8)))
        }
    }
}
