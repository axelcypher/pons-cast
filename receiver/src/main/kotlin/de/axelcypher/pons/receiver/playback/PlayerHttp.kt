package de.axelcypher.pons.receiver.playback

import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

/**
 * HTTP für den Player: OkHttp mit [SafeDns] und je Video einem [GuardInterceptor]. Weiterleitungen
 * folgt OkHttp selbst, auch zwischen http und https.
 */
object PlayerHttp {
    /** Prüft echte Schnittstellen des Geräts; Fehler beim Abfragen gelten als „nicht lokal“. */
    val systemPolicy: AddressPolicy = AddressPolicy { address ->
        try {
            NetworkInterface.getByInetAddress(address) != null
        } catch (_: SocketException) {
            false
        }
    }

    fun baseClient(policy: AddressPolicy = systemPolicy): OkHttpClient =
        OkHttpClient.Builder()
            .dns(SafeDns(policy))
            .followRedirects(true)
            .followSslRedirects(true)
            .connectTimeout(CONNECT_TIMEOUT_S, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_S, TimeUnit.SECONDS)
            .build()

    /**
     * Client für ein Video: gleicher Verbindungs-Pool, dazu Adressprüfung und Cookie nur für
     * [cookieHost] (bei [cookieHttpsOnly] nur über https).
     */
    fun forVideo(base: OkHttpClient, policy: AddressPolicy, cookieHost: String?, cookie: String?, cookieHttpsOnly: Boolean = true): OkHttpClient =
        base.newBuilder().addNetworkInterceptor(GuardInterceptor(policy, cookieHost, cookie, cookieHttpsOnly)).build()

    private const val CONNECT_TIMEOUT_S = 15L
    private const val READ_TIMEOUT_S = 20L
}

/** Lässt nur Adressen durch, die nicht der Fernseher selbst sind; sonst wie ein unbekannter Host. */
class SafeDns(private val policy: AddressPolicy, private val upstream: Dns = Dns.SYSTEM) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val allowed = upstream.lookup(hostname).filterNot(policy::isSelf)
        if (allowed.isEmpty()) throw UnknownHostException("$hostname zeigt auf den Fernseher selbst")
        return allowed
    }
}

/**
 * Netzwerk-Interceptor, sieht also jede Anfrage einzeln, auch nach Weiterleitungen und für
 * HLS-Segmente: bricht ab, wenn die Verbindung doch beim Fernseher selbst gelandet ist (z. B. eine
 * IP-Adresse ohne DNS), und setzt das Cookie nur für den Host der Video-Adresse ([CookieScope]).
 */
class GuardInterceptor(
    private val policy: AddressPolicy,
    private val cookieHost: String?,
    private val cookie: String?,
    private val cookieHttpsOnly: Boolean = true,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val address = chain.connection()?.route()?.socketAddress?.address
        if (address != null && policy.isSelf(address)) throw IOException("Der Fernseher darf sich nicht selbst abfragen")
        val request = chain.request()
        val scoped = cookie?.takeIf {
            cookieHost != null && CookieScope.allows(cookieHost, cookieHttpsOnly, request.url.host, request.isHttps)
        }
        val builder = request.newBuilder().removeHeader("Cookie")
        if (scoped != null) builder.header("Cookie", scoped)
        return chain.proceed(builder.build())
    }
}
