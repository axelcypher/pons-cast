package de.axelcypher.pons.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Zustand der laufenden Installation; die App zeigt ihn an. */
public sealed interface InstallState {
    public data object Idle : InstallState

    public data object Installing : InstallState

    /**
     * Android verlangt eine Bestätigung. Die App startet [confirmation], sobald sie im Vordergrund
     * ist (aus dem Hintergrund darf sie keine Aktivität öffnen). Nach dem ersten Selbst-Update ist
     * das ab Android 12 nicht mehr nötig.
     */
    public data class NeedsConfirmation(val confirmation: Intent) : InstallState

    public data object Installed : InstallState

    public data class Failed(val message: String) : InstallState
}

/** Installiert eine geprüfte APK über PackageInstaller und meldet den Verlauf in [state]. */
public object ApkInstaller {
    internal const val ACTION_RESULT = "de.axelcypher.pons.update.INSTALL_RESULT"

    private val mutableState = MutableStateFlow<InstallState>(InstallState.Idle)
    public val state: StateFlow<InstallState> = mutableState.asStateFlow()

    /** Ob die App Updates installieren darf (ab Android 8 je App, davor „Unbekannte Herkunft“ für alle). */
    public fun canInstall(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            @Suppress("DEPRECATION")
            Settings.Secure.getInt(context.contentResolver, Settings.Secure.INSTALL_NON_MARKET_APPS, 0) == 1
        }

    /** Öffnet die Einstellung, in der man das Installieren erlaubt. */
    public fun permissionSettingsIntent(context: Context): Intent =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
        } else {
            Intent(Settings.ACTION_SECURITY_SETTINGS)
        }

    /** Startet die Installation; blockiert beim Kopieren der Datei, also nicht im Main-Thread aufrufen. */
    public fun install(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        mutableState.value = InstallState.Installing
        var sessionId = -1
        try {
            sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { output ->
                        input.copyTo(output)
                        session.fsync(output)
                    }
                }
                val intent = Intent(context, InstallResultReceiver::class.java).setAction(ACTION_RESULT)
                // Mutable, weil das System Status-Extras einträgt; das Intent ist explizit an unseren Receiver gerichtet.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                session.commit(PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            // Halb geschriebene Sitzung verwerfen, sonst belegt sie Speicher bis zum nächsten Neustart.
            if (sessionId >= 0) runCatching { installer.abandonSession(sessionId) }
            mutableState.value = InstallState.Failed(
                if (e is SecurityException) "Installieren ist für diese App nicht erlaubt" else "Installation konnte nicht starten: ${e.message}",
            )
        }
    }

    internal fun report(state: InstallState) {
        mutableState.value = state
    }
}

/** Empfängt das Ergebnis der PackageInstaller-Sitzung. */
public class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ApkInstaller.ACTION_RESULT) return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val state = when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> confirmationIntent(intent)
                ?.let { InstallState.NeedsConfirmation(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                ?: InstallState.Failed("Bestätigung der Installation fehlt")
            PackageInstaller.STATUS_SUCCESS -> InstallState.Installed
            else -> InstallState.Failed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "Installation fehlgeschlagen ($status)")
        }
        ApkInstaller.report(state)
    }

    private fun confirmationIntent(intent: Intent): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_INTENT)
        }
}
