package de.axelcypher.pons.sender

import android.Manifest
import android.content.ActivityNotFoundException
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
import de.axelcypher.pons.sender.ui.SenderUi
import de.axelcypher.pons.sender.ui.SenderUiHost
import de.axelcypher.pons.update.InstallState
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = graph()
        browser = BrowserController(this, { graph.blocklist.value }, graph.detector, graph.videoScript)
        val version = getString(R.string.version_label, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        needsLocalNetwork = !hasLocalNetwork()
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
                    ),
                )
            }
        }
        // Android verlangt für ein Update eine Bestätigung: Systemdialog zeigen, solange die App vorn ist.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                graph.updates.install.collect { state ->
                    if (state is InstallState.NeedsConfirmation) {
                        try {
                            startActivity(state.confirmation)
                        } catch (_: ActivityNotFoundException) {
                            // Ohne Systemdialog bleibt die alte Version; nächster Versuch beim nächsten Start.
                        }
                    }
                }
            }
        }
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
