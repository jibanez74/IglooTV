package com.igloo.blindpenguincoder.feature.search

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleStartEffect
import java.util.Locale

/**
 * Not `ACTION_RECOGNIZE_SPEECH`'s overlay: on the Shield's Android 11 build it refuses to record
 * for any caller, while a recogniser bound in-process uses the app's own RECORD_AUDIO grant.
 */
class AndroidVoiceSearch(context: Context) : VoiceSearch {
    private val appContext: Context = context.applicationContext

    override val available: Boolean by lazy { SpeechRecognizer.isRecognitionAvailable(appContext) }

    @Composable
    override fun rememberSession(onEvent: (VoiceSearchEvent) -> Unit): VoiceSearchSession {
        val current = rememberUpdatedState(onEvent)
        val recognizer = remember { RecognizerSession(appContext) { current.value(it) } }
        DisposableEffect(recognizer) { onDispose { recognizer.cancel() } }
        // Home or another app stops the activity without disposing the pane: a phrase heard then
        // would act behind the user's back. A prompt is spared: its answer arrives once back.
        LifecycleStartEffect(recognizer) { onStopOrDispose { recognizer.stopListening() } }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission(), recognizer::onPermissionResult)
        return remember(recognizer, permission) {
            object : VoiceSearchSession {
                override fun start() {
                    val granted = appContext.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    recognizer.start(granted) { permission.launch(Manifest.permission.RECORD_AUDIO) }
                }

                override fun cancel() = recognizer.cancel()
            }
        }
    }
}

/**
 * One recogniser per attempt: a reused one hands callbacks queued for a cancelled attempt to the
 * new listener. `SpeechRecognizer.cancel` calls nothing back, so [cancel] reports Cancelled itself.
 */
private class RecognizerSession(
    private val context: Context,
    private val onEvent: (VoiceSearchEvent) -> Unit,
) {
    private var active: Attempt? = null

    private var awaitingPermission = false

    fun start(granted: Boolean, askPermission: () -> Unit) {
        if (active != null || awaitingPermission) return
        onEvent(VoiceSearchEvent.Starting)
        if (granted) {
            listen()
        } else {
            awaitingPermission = true
            askPermission()
        }
    }

    fun onPermissionResult(granted: Boolean) {
        if (!awaitingPermission) return
        awaitingPermission = false
        if (granted) listen() else onEvent(VoiceSearchEvent.Done(VoiceSearchOutcome.Failed(VoiceSearchFailure.Permission)))
    }

    private fun listen() {
        val attempt = Attempt(SpeechRecognizer.createSpeechRecognizer(context))
        active = attempt
        attempt.recognizer.startListening(listenIntent(context.packageName))
    }

    fun cancel() {
        if (active == null && !awaitingPermission) return
        awaitingPermission = false
        active?.let(::end)
        onEvent(VoiceSearchEvent.Done(VoiceSearchOutcome.Cancelled))
    }

    fun stopListening() {
        if (active != null) cancel()
    }

    private fun end(attempt: Attempt) {
        active = null
        attempt.recognizer.destroy()
    }

    private inner class Attempt(val recognizer: SpeechRecognizer) : RecognitionListener {
        init {
            recognizer.setRecognitionListener(this)
        }

        private val current: Boolean get() = active === this

        private fun finish(outcome: VoiceSearchOutcome) {
            if (!current) return
            end(this)
            onEvent(VoiceSearchEvent.Done(outcome))
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull { it.isNotBlank() }
            if (current && text != null) onEvent(VoiceSearchEvent.Partial(text))
        }

        override fun onResults(results: Bundle?) =
            finish(voiceSearchResult(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)))

        override fun onError(error: Int) = finish(voiceSearchError(error))

        override fun onReadyForSpeech(params: Bundle?) {
            if (current) onEvent(VoiceSearchEvent.Listening)
        }
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }
}

internal fun listenIntent(callingPackage: String): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    .putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault().toLanguageTag())
    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
    .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, callingPackage)
