package de.axelcypher.pons.receiver

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import de.axelcypher.pons.protocol.Ids
import de.axelcypher.pons.protocol.Validation
import de.axelcypher.pons.receiver.playback.MainThread
import de.axelcypher.pons.receiver.store.KeyWrapper
import de.axelcypher.pons.receiver.web.AccessCodes
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** [MainThread] über den Looper der App; ein abgelaufener Auftrag wird verworfen, falls er noch nicht lief. */
class LooperMainThread : MainThread {
    private val handler = Handler(Looper.getMainLooper())

    override fun <T> call(timeoutMs: Long, block: () -> T): T {
        if (Looper.myLooper() == Looper.getMainLooper()) return block()
        val task = FutureTask(block)
        handler.post(task)
        try {
            return task.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: ExecutionException) {
            throw e.cause ?: e
        } finally {
            task.cancel(false)
        }
    }
}

/**
 * Verpackt Kanalschlüssel mit AES-256-GCM; der Schlüssel liegt im Android Keystore und verlässt ihn
 * nie. Ablage: 12 Bytes IV, dann Chiffrat mit Tag.
 */
class KeystoreKeyWrapper(private val alias: String = "pons-cast-sender-keys") : KeyWrapper {
    private val key: SecretKey by lazy { loadOrCreate() }

    override fun wrap(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        check(iv.size == IV_BYTES) { "Unerwartete IV-Länge" }
        return iv + cipher.doFinal(plain)
    }

    override fun unwrap(wrapped: ByteArray): ByteArray {
        require(wrapped.size > IV_BYTES) { "Verpackter Schlüssel zu kurz" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, wrapped, 0, IV_BYTES))
        return cipher.doFinal(wrapped, IV_BYTES, wrapped.size - IV_BYTES)
    }

    private fun loadOrCreate(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (store.containsAlias(alias)) {
            // Nie unter vorhandenem Alias neu erzeugen: das machte alle Kopplungen endgültig unlesbar.
            return store.getKey(alias, null) as? SecretKey ?: throw IllegalStateException("Schlüssel im Keystore gerade nicht lesbar")
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
        const val KEY_BITS = 256
    }
}

/**
 * Kennung und Name des Empfängers (nicht geheim, deshalb SharedPreferences) sowie der Zugangscode der
 * Lesezeichen-Seite (steht ohnehin auf dem Bildschirm; App-privat, kein Backup).
 */
class ReceiverSettings(context: Context) {
    private val prefs = context.getSharedPreferences("receiver", Context.MODE_PRIVATE)

    /** Bleibt über Neustarts und Updates gleich; der Sender erkennt den Fernseher daran. */
    val receiverId: String = prefs.getString(KEY_ID, null)?.takeIf { isValidId(it) }
        ?: Ids.generate(SecureRandom()).also { id -> prefs.edit { putString(KEY_ID, id) } }

    var name: String
        get() = prefs.getString(KEY_NAME, null)?.takeIf { NameRules.isValid(it) } ?: DEFAULT_NAME
        set(value) {
            require(NameRules.isValid(value)) { "Ungültiger Name" }
            prefs.edit { putString(KEY_NAME, value) }
        }

    /** Zugangscode der Lesezeichen-Seite, beim ersten Abruf erzeugt. */
    val webCode: String
        @Synchronized get() = prefs.getString(KEY_WEB_CODE, null)?.takeIf(AccessCodes::isValid) ?: regenerateWebCode()

    @Synchronized
    fun regenerateWebCode(): String = AccessCodes.generate(SecureRandom()).also { code -> prefs.edit { putString(KEY_WEB_CODE, code) } }

    private fun isValidId(id: String): Boolean = runCatching { Validation.requireId("receiverId", id) }.isSuccess

    companion object {
        const val DEFAULT_NAME = "Fernseher"
        private const val KEY_ID = "receiver_id"
        private const val KEY_NAME = "name"
        private const val KEY_WEB_CODE = "web_code"
    }
}

/** Zählt sichtbare Aktivitäten: Ist die App vorn, darf der Dienst den Player auch ohne Overlay-Freigabe öffnen. */
class ForegroundTracker : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private var playersStarted = 0
    private val playerVisibleFlow = MutableStateFlow(false)

    /**
     * Ob gerade ein Vollbild-Player sichtbar ist. Gezählt, weil beim schnellen Wechsel das `onStop`
     * der alten Player-Instanz erst nach dem `onStart` der neuen kommt.
     */
    val playerVisible: StateFlow<Boolean> = playerVisibleFlow.asStateFlow()

    val inForeground: Boolean get() = started > 0

    override fun onActivityStarted(activity: Activity) {
        started++
        if (activity is PlayerActivity) playerVisibleFlow.value = ++playersStarted > 0
    }

    override fun onActivityStopped(activity: Activity) {
        started = (started - 1).coerceAtLeast(0)
        if (activity is PlayerActivity) {
            playersStarted = (playersStarted - 1).coerceAtLeast(0)
            playerVisibleFlow.value = playersStarted > 0
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivityPaused(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
