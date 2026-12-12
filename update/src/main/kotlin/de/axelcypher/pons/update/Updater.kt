package de.axelcypher.pons.update

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Ablauf für die Apps: [check] fragt GitHub, [download] lädt und prüft, [install] installiert.
 * Wann geprüft wird (Start, alle paar Stunden), entscheidet die App; GitHub erlaubt ohne Token
 * 60 Anfragen je Stunde und Adresse.
 */
public class Updater(
    context: Context,
    private val app: App,
    private val client: UpdateClient = UpdateClient(),
) {
    private val context = context.applicationContext

    public suspend fun check(): UpdateCandidate? =
        withContext(Dispatchers.IO) {
            client.latestRelease()?.let { UpdateSelector.select(it, app, context.installedVersionCode()) }
        }

    public suspend fun download(candidate: UpdateCandidate, onProgress: (Long) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val apk = File(dir, AssetName.format(candidate.app, candidate.versionName, candidate.versionCode))
            client.download(candidate, apk, onProgress)
            try {
                ApkVerifier(context).verify(apk, candidate)
            } catch (e: UpdateException) {
                apk.delete()
                throw e
            }
            apk
        }

    public suspend fun install(apk: File) {
        withContext(Dispatchers.IO) { ApkInstaller.install(context, apk) }
    }
}
