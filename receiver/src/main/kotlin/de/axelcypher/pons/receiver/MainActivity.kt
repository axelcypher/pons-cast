package de.axelcypher.pons.receiver

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import de.axelcypher.pons.receiver.ui.Hints
import de.axelcypher.pons.receiver.ui.HomeActions
import de.axelcypher.pons.receiver.ui.HomeScreen
import de.axelcypher.pons.update.ApkInstaller
import de.axelcypher.pons.update.InstallState
import kotlinx.coroutines.launch

/**
 * Startbildschirm am Fernseher: Name, Status, Koppeln (PIN), gekoppelte Geräte, Hinweise auf
 * fehlende Freigaben und Version. Startet den Dienst, falls er noch nicht läuft.
 */
class MainActivity : ComponentActivity() {
    private var hints by mutableStateOf(Hints())

    private val askLocalNetwork = registerForActivityResult(ActivityResultContracts.RequestPermission()) { refreshHints() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ReceiverService.start(this)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && !hasLocalNetwork()) {
            askLocalNetwork.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        val actions = HomeActions(
            openPairing = { runtime.openPairing() },
            closePairing = { runtime.closePairing() },
            refreshPairing = { runtime.refreshPairing() },
            clearPairingResult = { runtime.clearPairingResult() },
            rename = { runtime.rename(it) },
            removeSender = { id ->
                try {
                    runtime.store.remove(id)
                } catch (_: Exception) {
                    // Speichern oder Keystore gescheitert: Eintrag bleibt, Hinweis statt Absturz.
                    Toast.makeText(this, R.string.remove_failed, Toast.LENGTH_LONG).show()
                }
            },
            openOverlaySettings = {
                open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            },
            openInstallSettings = { open(ApkInstaller.permissionSettingsIntent(this)) },
            regenerateWebCode = { runtime.regenerateWebCode() },
        )
        setContent { PonsTheme { HomeScreen(runtime, hints, actions) } }
        // Braucht ein Update eine Bestätigung, zeigt Android den Dialog nur aus dem Vordergrund.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                ApkInstaller.state.collect { state ->
                    if (state is InstallState.NeedsConfirmation) open(state.confirmation)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshHints()
    }

    private fun refreshHints() {
        hints = Hints(
            overlayMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !Settings.canDrawOverlays(this),
            installMissing = !ApkInstaller.canInstall(this),
            localNetworkMissing = Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN && !hasLocalNetwork(),
        )
    }

    private fun hasLocalNetwork(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    /** Viele Fernseher haben die Einstellungsseiten nicht; dann bleibt nur ADB (Hinweistext). */
    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            // Hinweis bleibt stehen.
        } catch (_: SecurityException) {
            // dito
        }
    }
}
