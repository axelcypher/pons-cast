package de.axelcypher.pons.update

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.security.MessageDigest

/**
 * Prüft eine geladene APK vor der Installation: gleiche App, erwarteter und höherer Versionscode,
 * gleicher Signierschlüssel. Android lehnt ein Update mit anderem Schlüssel ohnehin ab; die Prüfung
 * hier liefert eine klare Meldung und installiert gar nicht erst.
 */
public class ApkVerifier(private val context: Context) {
    public fun verify(apk: File, candidate: UpdateCandidate) {
        val pm = context.packageManager
        val archive = archiveInfo(pm, apk) ?: throw UpdateException("Update-Datei ist keine lesbare App")
        if (archive.packageName != context.packageName) throw UpdateException("Update gehört zu einer anderen App")
        val code = archive.versionCodeCompat()
        if (code != candidate.versionCode) throw UpdateException("Versionscode der Datei passt nicht zum Release")
        val installed = installedInfo(pm)
        if (code <= installed.versionCodeCompat()) throw UpdateException("Update ist nicht neuer als die installierte Version")
        val archiveSigners = signerDigests(archive)
        val installedSigners = signerDigests(installed)
        // Liefert ein älteres Android die Zertifikate der Datei nicht, entscheidet die Installation selbst.
        if (archiveSigners.isNotEmpty() && installedSigners.isNotEmpty() && archiveSigners.intersect(installedSigners).isEmpty()) {
            throw UpdateException("Update ist mit einem anderen Schlüssel signiert")
        }
    }

    @SuppressLint("PackageManagerGetSignatures") // Nur zum Vergleich von Datei und installierter App, ab API 24.
    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? {
        val path = apk.absolutePath
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNING_CERTIFICATES)?.takeIf { it.signingInfo != null }
                ?: pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(path, PackageManager.GET_SIGNATURES)
        }
    }

    @SuppressLint("PackageManagerGetSignatures") // Siehe archiveInfo.
    private fun installedInfo(pm: PackageManager): PackageInfo =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }

    private fun signerDigests(info: PackageInfo): Set<String> {
        val certificates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && info.signingInfo != null) {
            val signing = info.signingInfo!!
            if (signing.hasMultipleSigners()) signing.apkContentsSigners else signing.signingCertificateHistory
        } else {
            @Suppress("DEPRECATION")
            info.signatures
        }
        return certificates.orEmpty().map { signature ->
            MessageDigest.getInstance("SHA-256").digest(signature.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }
}

/** Versionscode der installierten App (für [UpdateSelector.select]). */
public fun Context.installedVersionCode(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0)).versionCodeCompat()
    } else {
        packageManager.getPackageInfo(packageName, 0).versionCodeCompat()
    }

internal fun PackageInfo.versionCodeCompat(): Long =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        longVersionCode
    } else {
        @Suppress("DEPRECATION")
        versionCode.toLong()
    }
