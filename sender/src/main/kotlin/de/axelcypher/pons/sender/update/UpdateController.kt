package de.axelcypher.pons.sender.update

import android.content.Context
import android.content.Intent
import de.axelcypher.pons.sender.BuildConfig
import de.axelcypher.pons.update.ApkInstaller
import de.axelcypher.pons.update.App
import de.axelcypher.pons.update.InstallState
import de.axelcypher.pons.update.UpdateCandidate
import de.axelcypher.pons.update.Updater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** Was die Oberfläche zum Update zeigt. */
sealed interface UpdateState {
    data object None : UpdateState

    data class Available(val versionName: String) : UpdateState

    data class Downloading(val percent: Int) : UpdateState

    /** Android braucht die Freigabe „Unbekannte Apps installieren“ für diese App. */
    data object NeedsPermission : UpdateState

    data class Failed(val message: String) : UpdateState
}

/**
 * Auto-Update aus den GitHub-Releases (docs/update.md): prüft beim Start und danach höchstens alle
 * [CHECK_INTERVAL_MS], installiert auf Tipp. Debug-Builds prüfen nicht, weil sie mit einem anderen
 * Schlüssel signiert sind und sich nicht aus einem Release aktualisieren lassen.
 */
class UpdateController(context: Context, private val scope: CoroutineScope) {
    private val context = context.applicationContext
    private val updater = Updater(this.context, App.SENDER)
    private val mutableState = MutableStateFlow<UpdateState>(UpdateState.None)
    val state: StateFlow<UpdateState> = mutableState.asStateFlow()

    /** Installationsverlauf aus dem Modul `update` (z. B. Bestätigung nötig). */
    val install = ApkInstaller.state

    /** Zuletzt gezeigte Bestätigung: jede nur einmal zeigen, auch nach Abbrechen und Rückkehr. */
    private var shownConfirmation: Intent? = null

    /**
     * Liefert die Bestätigung aus [state] nur beim ersten Mal; danach `null`. Sonst öffnete jedes
     * Fortsetzen der App den Systemdialog erneut, solange der Zustand noch `NeedsConfirmation` ist.
     */
    fun confirmationToShow(state: InstallState): Intent? {
        if (state !is InstallState.NeedsConfirmation || state.confirmation === shownConfirmation) return null
        shownConfirmation = state.confirmation
        return state.confirmation
    }

    private var candidate: UpdateCandidate? = null
    private var lastCheck = 0L

    fun checkIfDue(now: Long = System.currentTimeMillis()) {
        if (BuildConfig.DEBUG || now - lastCheck < CHECK_INTERVAL_MS) return
        lastCheck = now
        scope.launch {
            try {
                candidate = updater.check()
                mutableState.value = candidate?.let { UpdateState.Available(it.versionName) } ?: UpdateState.None
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Kein Netz oder GitHub nicht erreichbar: beim nächsten Mal wieder versuchen.
                lastCheck = 0L
            }
        }
    }

    fun installNow() {
        val update = candidate ?: return
        if (!ApkInstaller.canInstall(context)) {
            mutableState.value = UpdateState.NeedsPermission
            return
        }
        scope.launch {
            try {
                mutableState.value = UpdateState.Downloading(0)
                val apk = updater.download(update) { bytes ->
                    val percent = if (update.size > 0) (bytes * 100 / update.size).toInt().coerceIn(0, 100) else 0
                    mutableState.value = UpdateState.Downloading(percent)
                }
                updater.install(apk)
                mutableState.value = UpdateState.Available(update.versionName)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableState.value = UpdateState.Failed("Das Update konnte nicht geladen werden. Bitte später noch einmal.")
            }
        }
    }

    fun permissionIntent(): Intent = ApkInstaller.permissionSettingsIntent(context)

    /** Nach der Rückkehr aus den Einstellungen wieder „Update verfügbar“ zeigen. */
    fun permissionHandled() {
        candidate?.let { mutableState.value = UpdateState.Available(it.versionName) }
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 6 * 60 * 60_000L
    }
}
