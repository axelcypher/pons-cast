package de.axelcypher.pons.sender

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import de.axelcypher.pons.sender.browser.BrowserController
import de.axelcypher.pons.sender.browser.SharedText
import de.axelcypher.pons.sender.ui.SenderUi
import de.axelcypher.pons.sender.ui.SenderUiHost
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** Einzige Activity: Browser, Fernseher, Fernbedienung (Oberfläche in [SenderUi]). */
class MainActivity : ComponentActivity() {
    private lateinit var browser: BrowserController
    private var needsLocalNetwork by mutableStateOf(false)

    private val localNetwork = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        needsLocalNetwork = !granted
        if (granted) graph().discovery.start()
    }
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val updatePermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        graph().updates.permissionHandled()
    }

    /** Geteilte Adresse für die Oberfläche (Teilen-Ziel); `null`, sobald geöffnet. */
    private val sharedLink = MutableStateFlow<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = graph()
        browser = BrowserController(this, { graph.blocklist.value }, graph.detector, graph.videoScript)
        val version = getString(R.string.version_label, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        needsLocalNetwork = !hasLocalNetwork()
        if (savedInstanceState == null) takeShared(intent)
        setContent {
            PonsTheme {
                SenderUi(
                    graph,
                    browser,
                    SenderUiHost(
                        versionLabel = version,
                        needsLocalNetwork = needsLocalNetwork,
                        requestLocalNetwork = { localNetwork.launch(LOCAL_NETWORK) },
                        requestNotifications = ::requestNotifications,
                        openUpdatePermission = { updatePermission.launch(graph.updates.permissionIntent()) },
                        sharedLink = sharedLink,
                        sharedLinkOpened = { sharedLink.value = null },
                    ),
                )
            }
        }
        // Android verlangt für ein Update eine Bestätigung: Systemdialog zeigen, solange die App vorn ist.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.updates.install.collect { state ->
                    val confirmation = graph.updates.confirmationToShow(state) ?: return@collect
                    try {
                        startActivity(confirmation)
                    } catch (_: ActivityNotFoundException) {
                        // Ohne Systemdialog bleibt die alte Version; nächster Versuch beim nächsten Update.
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeShared(intent)
    }

    /** „Teilen“ aus einer anderen App: erste Adresse im Text im Browser öffnen. */
    private fun takeShared(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        // Aus „Zuletzt verwendet“ neu gestartet: der alte Teilen-Auftrag ist schon erledigt.
        if (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        SharedText.firstUrl(intent.getStringExtra(Intent.EXTRA_TEXT))?.let { sharedLink.value = it }
    }

    override fun onStart() {
        super.onStart()
        needsLocalNetwork = !hasLocalNetwork()
        if (!needsLocalNetwork) graph().discovery.start()
        graph().updates.checkIfDue()
    }

    override fun onResume() {
        super.onResume()
        browser.onResume()
    }

    override fun onPause() {
        browser.onPause()
        super.onPause()
    }

    override fun onStop() {
        // Eine laufende Lesezeichen-Abfrage könnte sonst die Fernsehersuche im Hintergrund neu starten.
        graph().sharedBookmarks.cancel()
        graph().discovery.stop()
        super.onStop()
    }

    override fun onDestroy() {
        browser.destroy()
        super.onDestroy()
    }

    private fun graph(): AppGraph = (application as SenderApp).graph

    /** Ab Android 17 ist der Zugriff aufs Heimnetz eine Laufzeitberechtigung (docs/sender.md). */
    private fun hasLocalNetwork(): Boolean =
        Build.VERSION.SDK_INT < LOCAL_NETWORK_SDK ||
            ContextCompat.checkSelfPermission(this, LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private companion object {
        /** Als Text, weil die Konstante erst mit API 37 existiert. */
        const val LOCAL_NETWORK = "android.permission.ACCESS_LOCAL_NETWORK"
        const val LOCAL_NETWORK_SDK = 37
    }
}
