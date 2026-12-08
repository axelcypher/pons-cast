package de.axelcypher.pons.update

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Welche der beiden Apps sich aktualisiert; bestimmt das Release-Asset. */
public enum class App(public val id: String) {
    RECEIVER("receiver"),
    SENDER("sender"),
}

/** Ausschnitt aus der GitHub-API `GET /repos/{owner}/{repo}/releases/latest`. */
@Serializable
public data class GitHubRelease(
    @SerialName("tag_name") val tagName: String,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    val assets: List<GitHubAsset> = emptyList(),
)

@Serializable
public data class GitHubAsset(
    val name: String,
    @SerialName("browser_download_url") val downloadUrl: String,
    val size: Long = 0,
    /** `sha256:<hex>`, von GitHub für jedes hochgeladene Asset berechnet; kann bei alten Releases fehlen. */
    val digest: String? = null,
)

internal val releaseJson = Json { ignoreUnknownKeys = true }

/** Fehler beim Prüfen, Laden oder Installieren eines Updates; die Nachricht ist für die Anzeige. */
public class UpdateException(message: String, cause: Throwable? = null) : Exception(message, cause)
