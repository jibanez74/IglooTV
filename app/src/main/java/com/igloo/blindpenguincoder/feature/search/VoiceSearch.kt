package com.igloo.blindpenguincoder.feature.search

import androidx.compose.runtime.Composable

/** §11.6 */
interface VoiceSearch {
    /** False on a Fire TV: no button is composed, since one that can't act fails §12. Read once. */
    val available: Boolean

    /**
     * Leaving the composition or the host stopping cancels it; [onEvent] runs on the main thread.
     */
    @Composable
    fun rememberSession(onEvent: (VoiceSearchEvent) -> Unit): VoiceSearchSession
}

interface VoiceSearchSession {
    fun start()

    fun cancel()
}

/**
 * Starting comes before any microphone prompt, so every Done ends an attempt the pane knows is
 * active; Done can arrive before Listening (a denied prompt), and partials are optional.
 */
sealed interface VoiceSearchEvent {
    data object Starting : VoiceSearchEvent

    data object Listening : VoiceSearchEvent

    data class Partial(val text: String) : VoiceSearchEvent

    data class Done(val outcome: VoiceSearchOutcome) : VoiceSearchEvent
}

sealed interface VoiceSearchOutcome {
    data class Recognized(val text: String) : VoiceSearchOutcome {
        init {
            require(text.isNotBlank()) { "A recognised phrase has words; nothing heard is NoMatch." }
        }
    }

    data object Cancelled : VoiceSearchOutcome

    data object NoMatch : VoiceSearchOutcome

    data class Failed(val reason: VoiceSearchFailure) : VoiceSearchOutcome
}

enum class VoiceSearchFailure { Audio, Client, Network, Server, Permission, Language }

fun voiceSearchResult(results: List<String>?): VoiceSearchOutcome =
    results.orEmpty().firstOrNull { it.isNotBlank() }
        ?.let { VoiceSearchOutcome.Recognized(it.trim()) }
        ?: VoiceSearchOutcome.NoMatch

/** The platform's constants are spelled out because the JVM tests must not load `android.*`. */
fun voiceSearchError(code: Int): VoiceSearchOutcome = when (code) {
    ERROR_SPEECH_TIMEOUT, ERROR_NO_MATCH -> VoiceSearchOutcome.NoMatch
    ERROR_NETWORK_TIMEOUT, ERROR_NETWORK -> VoiceSearchOutcome.Failed(VoiceSearchFailure.Network)
    ERROR_AUDIO -> VoiceSearchOutcome.Failed(VoiceSearchFailure.Audio)
    ERROR_SERVER, ERROR_TOO_MANY_REQUESTS, ERROR_SERVER_DISCONNECTED ->
        VoiceSearchOutcome.Failed(VoiceSearchFailure.Server)
    ERROR_INSUFFICIENT_PERMISSIONS -> VoiceSearchOutcome.Failed(VoiceSearchFailure.Permission)
    // No retry helps: the device's language is the problem, so the notice must say so.
    ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> VoiceSearchOutcome.Failed(VoiceSearchFailure.Language)
    // ERROR_CLIENT, ERROR_RECOGNIZER_BUSY and anything newer than this table (ERROR_CANNOT_CHECK_SUPPORT
    // answers checkRecognitionSupport, which the app never calls).
    else -> VoiceSearchOutcome.Failed(VoiceSearchFailure.Client)
}

fun VoiceSearchOutcome.toNotice(): String? = when (this) {
    is VoiceSearchOutcome.Recognized, VoiceSearchOutcome.Cancelled -> null
    VoiceSearchOutcome.NoMatch -> "Didn't catch that. Try again."
    is VoiceSearchOutcome.Failed -> when (reason) {
        VoiceSearchFailure.Network -> "Couldn't search by voice: no network connection."
        VoiceSearchFailure.Server -> "Couldn't search by voice: the speech service didn't respond."
        VoiceSearchFailure.Audio -> "Couldn't search by voice: the microphone didn't work."
        VoiceSearchFailure.Client -> "Couldn't search by voice. Try again."
        VoiceSearchFailure.Permission -> "Voice search needs the microphone. Allow it when asked, or in the device's app settings."
        VoiceSearchFailure.Language -> "Couldn't search by voice: the speech service doesn't support this device's language."
    }
}

// SpeechRecognizer.ERROR_* by value; internal so the JVM test reads the same table.
internal const val ERROR_NETWORK_TIMEOUT = 1
internal const val ERROR_NETWORK = 2
internal const val ERROR_AUDIO = 3
internal const val ERROR_SERVER = 4
internal const val ERROR_CLIENT = 5
internal const val ERROR_SPEECH_TIMEOUT = 6
internal const val ERROR_NO_MATCH = 7
internal const val ERROR_RECOGNIZER_BUSY = 8
internal const val ERROR_INSUFFICIENT_PERMISSIONS = 9
internal const val ERROR_TOO_MANY_REQUESTS = 10
internal const val ERROR_SERVER_DISCONNECTED = 11
internal const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
internal const val ERROR_LANGUAGE_UNAVAILABLE = 13
