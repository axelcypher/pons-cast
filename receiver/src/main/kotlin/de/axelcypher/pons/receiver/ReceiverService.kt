package de.axelcypher.pons.receiver

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hält den Objektgraphen für Dienst und Oberfläche. */
class ReceiverApp : Application() {
    lateinit var runtime: ReceiverRuntime
        private set

    override fun onCreate() {
        super.onCreate()
        runtime = ReceiverRuntime(this)
    }
}

internal val Context.runtime: ReceiverRuntime get() = (applicationContext as ReceiverApp).runtime

/**
 * Vordergrunddienst: hält Steuerserver und NSD-Anmeldung am Leben, startet mit der App, beim
 * Einschalten und nach einem Selbst-Update ([BootReceiver]) und prüft regelmäßig auf Updates.
 *
 * Dienst-Typ `connectedDevice`: Der Dienst ist die Gegenstelle für Tablet und Handy im Heimnetz.
 * `mediaPlayback` darf ab targetSdk 35 nicht aus `BOOT_COMPLETED` starten und passt auch nicht,
 * weil die Wiedergabe in einer sichtbaren Activity läuft. Voraussetzung für den Typ ab Android 14
 * ist eine der Netz-Berechtigungen; der Dienst hält dafür ein Multicast-Lock, damit mDNS-Antworten
 * auch im WLAN-Stromsparmodus ankommen.
 */
class ReceiverService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var multicastLock: WifiManager.MulticastLock? = null

    override fun onCreate() {
        super.onCreate()
        startInForeground()
        acquireMulticastLock()
        runtime.startNetwork()
        scope.launch { updateLoop() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        runtime.stopNetwork()
        multicastLock?.takeIf { it.isHeld }?.release()
        multicastLock = null
        super.onDestroy()
    }

    private suspend fun updateLoop() {
        // Testbuilds sind anders signiert und würden nie passen; nur Release-Builds aktualisieren sich.
        if (BuildConfig.DEBUG) return
        delay(FIRST_UPDATE_CHECK_MS)
        while (true) {
            runtime.runUpdate()
            delay(UPDATE_INTERVAL_MS)
        }
    }

    private fun startInForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager?.createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.service_channel), NotificationManager.IMPORTANCE_MIN),
            )
        }
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.service_title))
            .setContentText(getString(R.string.service_text))
            .setContentIntent(open)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .build()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)
    }

    private fun acquireMulticastLock() {
        val wifi = applicationContext.getSystemService(WifiManager::class.java) ?: return
        multicastLock = wifi.createMulticastLock("pons-cast-mdns").apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    companion object {
        private const val CHANNEL = "service"
        private const val NOTIFICATION_ID = 1
        private const val FIRST_UPDATE_CHECK_MS = 2 * 60_000L
        private const val UPDATE_INTERVAL_MS = 6 * 60 * 60_000L

        /** Startet den Dienst; aus dem Hintergrund kann Android das verweigern (dann bleibt es beim Versuch). */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, ReceiverService::class.java))
            } catch (_: IllegalStateException) {
                // ForegroundServiceStartNotAllowedException: Start ist nur aus erlaubten Anlässen möglich.
            }
        }
    }
}

/** Startet den Dienst beim Einschalten und nach einem Selbst-Update (das Update beendet den Prozess). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> ReceiverService.start(context)
        }
    }
}
