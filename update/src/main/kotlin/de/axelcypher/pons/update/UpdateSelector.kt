package de.axelcypher.pons.update

/**
 * Name der APKs im GitHub-Release: `pons-cast-<app>-<X.Y.Z>-<versionCode>.apk`. Das Modul `dist`
 * benennt die Dateien so (docs/releasing.md); der Updater liest den Versionscode aus dem Namen.
 */
public object AssetName {
    private val PATTERN = Regex("""^pons-cast-(receiver|sender)-(\d+\.\d+\.\d+)-(\d{1,10})\.apk$""")

    public data class Parsed(val app: App, val versionName: String, val versionCode: Long)

    public fun format(app: App, versionName: String, versionCode: Long): String =
        "pons-cast-${app.id}-$versionName-$versionCode.apk"

    public fun parse(name: String): Parsed? {
        val match = PATTERN.matchEntire(name) ?: return null
        val app = App.entries.first { it.id == match.groupValues[1] }
        return Parsed(app, match.groupValues[2], match.groupValues[3].toLong())
    }
}

/** Ein Update, das neuer ist als die installierte App. */
public data class UpdateCandidate(
    val app: App,
    val tag: String,
    val versionName: String,
    val versionCode: Long,
    val url: String,
    val size: Long,
    /** SHA-256 in Kleinbuchstaben-Hex aus dem `digest` des Assets, sonst `null`. */
    val sha256: String?,
)

/** Wählt aus einem Release das passende Asset; reine Logik ohne Netz. */
public object UpdateSelector {
    /** Obergrenze für eine APK; schützt den Speicher vor einem kaputten oder fremden Asset. */
    public const val MAX_APK_BYTES: Long = 200L * 1024 * 1024

    private val SHA256 = Regex("^sha256:([0-9a-fA-F]{64})$")

    /**
     * Liefert das Update für [app], wenn das Release fertig (kein Entwurf, keine Vorabversion) ist
     * und ein Asset mit höherem Versionscode als [installedVersionCode] enthält.
     */
    public fun select(release: GitHubRelease, app: App, installedVersionCode: Long): UpdateCandidate? {
        if (release.draft || release.prerelease) return null
        return release.assets
            .mapNotNull { asset -> AssetName.parse(asset.name)?.let { asset to it } }
            .filter { (asset, parsed) ->
                parsed.app == app &&
                    parsed.versionCode > installedVersionCode &&
                    asset.size in 1..MAX_APK_BYTES &&
                    isGitHubDownload(asset.downloadUrl)
            }
            .maxByOrNull { (_, parsed) -> parsed.versionCode }
            ?.let { (asset, parsed) ->
                UpdateCandidate(
                    app = app,
                    tag = release.tagName,
                    versionName = parsed.versionName,
                    versionCode = parsed.versionCode,
                    url = asset.downloadUrl,
                    size = asset.size,
                    sha256 = asset.digest?.let { SHA256.matchEntire(it)?.groupValues?.get(1)?.lowercase() },
                )
            }
    }

    /** Nur Downloads von github.com über HTTPS; GitHub leitet von dort auf seinen Speicher weiter. */
    internal fun isGitHubDownload(url: String): Boolean = url.startsWith("https://github.com/${UpdateSource.REPOSITORY}/releases/download/")
}
