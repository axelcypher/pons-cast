package de.axelcypher.pons.sender.proxy

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.webkit.CookieManager
import de.axelcypher.pons.sender.MainActivity
import de.axelcypher.pons.sender.R
import de.axelcypher.pons.sender.cast.ProxyHost
import java.io.IOException
import java.net.InetAddress

/**
 * [ProxyHost] der App: startet den [ProxyServer] und hält mit [ProxyService] den Prozess am Leben,
 * auch wenn das Tablet gesperrt wird. Cookies kommen je Adresse aus dem `CookieManager` der WebView.
 */
class AndroidProxyHost(context: Context) : ProxyHost {
    private val context = context.applicationContext

    override fun start(source: ProxySource, tv: InetAddress): String {
        stop()
        val local = LocalAddress.towards(tv) ?: throw IOException("Keine eigene Adresse im Heimnetz")
        val server = ProxyServer(local, tv, source, cookies = { url -> CookieManager.getInstance().getCookie(url) }).start()
        synchronized(ProxyHolder) { ProxyHolder.server = server }
        val intent = Intent(context, ProxyService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(intent) else context.startService(intent)
        } catch (e: RuntimeException) {
            // z. B. ForegroundServiceStartNotAllowedException: ohne Dienst keinen Server stehen lassen.
            server.close()
            synchronized(ProxyHolder) { if (ProxyHolder.server === server) ProxyHolder.server = null }
            throw IOException("Dienst für den Proxy ließ sich nicht starten", e)
        }
        return server.entryUrl
    }

    /**
     * Schließt den Server. Den Dienst beendet er selbst ([ProxyHolder.stopRequest]): ein
     * `stopService` vor `startForeground` brächte die App sonst zum Absturz.
     */
    override fun stop() {
        synchronized(ProxyHolder) {
            ProxyHolder.server?.close()
            ProxyHolder.server = null
        }
        ProxyHolder.stopRequest?.invoke()
    }
}

/** Der laufende Proxy (höchstens einer) und sein Dienst; gemeinsam für [AndroidProxyHost] und [ProxyService]. */
internal object ProxyHolder {
    @Volatile var server: ProxyServer? = null

    /** Bittet den laufenden Dienst, sich zu beenden, falls kein Server mehr läuft. */
    @Volatile var stopRequest: (() -> Unit)? = null
}

/**
 * Vordergrunddienst, solange der Proxy läuft. Typ `mediaPlayback`: Das Tablet liefert ein Video an
 * den Fernseher aus, das ist Wiedergabe für die Nutzerin, auch bei gesperrtem Bildschirm. Hält
 * WLAN- und CPU-Sperre, damit die Übertragung nicht abreißt. Endet mit Stopp oder einem neuen Video
 * (über [AndroidProxyHost.stop]) oder nach [IDLE_TIMEOUT_MS] ohne Anfragen des Fernsehers; die Frist
 * ist lang, weil ein pausierter Player nichts anfragt und danach weiterlaufen soll.
 */
class ProxyService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val idleCheck = object : Runnable {
        override fun run() {
            val server = ProxyHolder.server
            if (server == null || System.currentTimeMillis() - server.lastActivity > IDLE_TIMEOUT_MS) {
                server?.close()
                // Nur den eigenen Server austragen; ein gerade neu gestarteter bleibt (Start-Befehl folgt).
                val idle = synchronized(ProxyHolder) {
                    if (ProxyHolder.server === server) ProxyHolder.server = null
                    ProxyHolder.server == null
                }
                if (idle) stopSelf() else handler.postDelayed(this, CHECK_INTERVAL_MS)
            } else {
                handler.postDelayed(this, CHECK_INTERVAL_MS)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = notification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        ProxyHolder.stopRequest = stopRequest
        // Schon wieder gestoppt, bevor der Dienst lief: jetzt (nach startForeground) sauber enden.
        if (ProxyHolder.server == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        acquireLocks()
        handler.removeCallbacks(idleCheck)
        handler.postDelayed(idleCheck, CHECK_INTERVAL_MS)
        // Nach einem Absturz nicht von selbst neu starten: ohne Server gäbe es nichts zu tun.
        return START_NOT_STICKY
    }

    /** Beendet den Dienst, wenn kein Server mehr läuft; auf dem Hauptthread, wie [onStartCommand]. */
    private val stopRequest: () -> Unit = { handler.post { if (ProxyHolder.server == null) stopSelf() } }

    override fun onDestroy() {
        if (ProxyHolder.stopRequest === stopRequest) ProxyHolder.stopRequest = null
        handler.removeCallbacks(idleCheck)
        wifiLock?.takeIf { it.isHeld }?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }

    @SuppressLint("WakelockTimeout") // Freigabe in onDestroy; der Dienst endet spätestens nach IDLE_TIMEOUT_MS ohne Anfragen.
    private fun acquireLocks() {
        if (wifiLock == null) {
            val wifi = applicationContext.getSystemService(WifiManager::class.java)
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wifi?.createWifiLock(mode, "pons:proxy")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
        if (wakeLock == null) {
            val power = getSystemService(PowerManager::class.java)
            wakeLock = power?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "pons:proxy")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        }
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.proxy_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL) else legacyBuilder()
        return builder
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.proxy_notification_title))
            .setContentText(getString(R.string.proxy_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .build()
    }

    @Suppress("DEPRECATION")
    private fun legacyBuilder(): Notification.Builder = Notification.Builder(this)

    private companion object {
        const val CHANNEL = "proxy"
        const val NOTIFICATION_ID = 1
        const val CHECK_INTERVAL_MS = 60_000L
        const val IDLE_TIMEOUT_MS = 2 * 60 * 60_000L
    }
}
