package de.axelcypher.pons.sender.cast

import de.axelcypher.pons.protocol.ErrorCode
import de.axelcypher.pons.protocol.PairedReceiver
import de.axelcypher.pons.protocol.PendingPairing
import de.axelcypher.pons.protocol.Pin
import de.axelcypher.pons.protocol.ProtocolException
import de.axelcypher.pons.protocol.SenderClient
import de.axelcypher.pons.protocol.SenderIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Schritte der Kopplung, wie die Oberfläche sie zeigt. */
sealed interface PairingState {
    data object Idle : PairingState

    data class Working(val receiverName: String) : PairingState

    /** Die PIN vom Fernseher eingeben; [problem] nach einer falschen Eingabe. */
    data class NeedPin(val receiverName: String, val problem: String? = null) : PairingState

    /** Gekoppelt; [warning], wenn das Speichern scheiterte (gilt dann nur bis zum Schließen der App). */
    data class Paired(val receiverName: String, val warning: String? = null) : PairingState

    data class Problem(val receiverName: String, val message: String) : PairingState
}

/**
 * Kopplung mit PIN (docs/protocol.md): Am Fernseher „Koppeln“ drücken, [begin] tauscht die
 * Schlüssel, [confirm] beweist die PIN. Bei falscher PIN verfällt die begonnene Kopplung am
 * Fernseher; der Controller beginnt dann selbst neu, damit die Nutzerin nur die Zahl wiederholt.
 */
class PairingController(
    private val identity: SenderIdentity,
    private val transports: TransportFactory,
    /** Speichert den neuen Fernseher (läuft auf [io]); `false`, wenn das Speichern scheiterte. */
    private val onPaired: (PairedReceiver) -> Boolean,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val mutableState = MutableStateFlow<PairingState>(PairingState.Idle)
    val state: StateFlow<PairingState> = mutableState.asStateFlow()

    private var client: SenderClient? = null
    private var pending: PendingPairing? = null
    private var name: String = ""
    private var job: Job? = null

    fun begin(receiver: FoundReceiver) {
        job?.cancel()
        name = receiver.name
        client = SenderClient(identity, transports.create(receiver))
        job = scope.launch { start(problemAfter = null) }
    }

    fun confirm(pin: String) {
        val current = client ?: return
        val started = pending ?: return
        if (!Pin.isWellFormed(pin)) {
            mutableState.value = PairingState.NeedPin(name, "Bitte alle ${Pin.LENGTH} Ziffern eingeben.")
            return
        }
        job?.cancel()
        job = scope.launch {
            mutableState.value = PairingState.Working(name)
            try {
                val paired = withContext(io) { current.confirmPairing(started, pin) }
                pending = null
                val saved = withContext(io) { onPaired(paired) }
                mutableState.value = PairingState.Paired(paired.name, Problems.SAVE_FAILED.takeUnless { saved })
            } catch (e: CancellationException) {
                throw e
            } catch (e: ProtocolException) {
                pending = null
                if (e.code == ErrorCode.PAIRING_FAILED) start(problemAfter = Problems.of(e)) else problem(e)
            } catch (e: Exception) {
                pending = null
                problem(e)
            }
        }
    }

    fun reset() {
        job?.cancel()
        client = null
        pending = null
        mutableState.value = PairingState.Idle
    }

    private suspend fun start(problemAfter: String?) {
        val current = client ?: return
        mutableState.value = PairingState.Working(name)
        try {
            val started = withContext(io) { current.startPairing() }
            pending = started
            name = started.receiverName
            mutableState.value = PairingState.NeedPin(name, problemAfter)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            problem(e)
        }
    }

    private fun problem(error: Throwable) {
        mutableState.value = PairingState.Problem(name, Problems.of(error))
    }
}
