package de.axelcypher.pons.protocol

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Befehle des Senders an den Empfänger; reisen nur verschlüsselt in einem [Envelope]. */
@Serializable
public sealed interface Command

/**
 * Spielt [url] ab. [headers] schickt der Empfänger bei jeder Anfrage an den Videoserver mit
 * (nur die Namen aus [Validation.ALLOWED_HEADERS], z. B. Referer, Cookie, User-Agent).
 */
@Serializable
@SerialName("play")
public data class Play(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val mimeType: String? = null,
    val title: String? = null,
    val startMs: Long = 0,
) : Command

/**
 * Öffnet das YouTube-Video [videoId] in der YouTube-App des Empfängers, ab [startMs]. YouTube lässt
 * sich nicht per Adresse abspielen; die eigene App kennt Anmeldung und Werbefreiheit der Nutzerin.
 */
@Serializable
@SerialName("youtube")
public data class OpenYouTube(val videoId: String, val startMs: Long = 0) : Command

@Serializable
@SerialName("pause")
public data object Pause : Command

@Serializable
@SerialName("resume")
public data object Resume : Command

@Serializable
@SerialName("stop")
public data object Stop : Command

/** Springt an [positionMs] (ab Anfang). */
@Serializable
@SerialName("seek")
public data class Seek(val positionMs: Long) : Command

/** Springt um [deltaMs] vor (positiv) oder zurück (negativ). */
@Serializable
@SerialName("seek_by")
public data class SeekBy(val deltaMs: Long) : Command

/** Fragt nur den Zustand ab. */
@Serializable
@SerialName("status")
public data object GetStatus : Command

/** Der Sender meldet sich ab; der Empfänger vergisst ihn. */
@Serializable
@SerialName("forget")
public data object Forget : Command

/** Zustand der Wiedergabe am Empfänger. */
@Serializable
public enum class PlaybackState { IDLE, LOADING, PLAYING, PAUSED, ENDED, ERROR }

/** Antworten des Empfängers; reisen verschlüsselt und an die Anfrage gebunden zurück. */
@Serializable
public sealed interface Reply

@Serializable
@SerialName("status")
public data class Status(
    val state: PlaybackState,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val title: String? = null,
    val message: String? = null,
) : Reply

@Serializable
@SerialName("done")
public data object Done : Reply

@Serializable
@SerialName("failed")
public data class Failed(val code: ErrorCode, val message: String) : Reply
