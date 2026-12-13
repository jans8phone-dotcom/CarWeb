package com.fcaronte.aabrowser.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.fcaronte.aabrowser.mediaservice.CarMediaService
import com.fcaronte.aabrowser.utils.AppLog

/**
 * Microfono dei comandi vocali della Main (barra delle schede e menu): ascolta una frase e passa a [onResult]
 * le trascrizioni (la più probabile per prima). [onError] riceve il codice di SpeechRecognizer
 * (ERROR_INSUFFICIENT_PERMISSIONS anche senza il permesso del microfono, ERROR_CLIENT se il riconoscimento manca).
 */
class VoiceCommandInput internal constructor(
    private val context: Context,
    private val onResult: (List<String>) -> Unit,
    private val onError: (Int) -> Unit
) {
    var isListening by mutableStateOf(false)
        private set

    /** Quello che si sta capendo mentre si parla. */
    var partialText by mutableStateOf<String?>(null)
        private set

    private var recognizer: SpeechRecognizer? = null

    // L'ultimo testo capito mentre si parlava: se alla fine il riconoscimento chiude senza risultato (con l'audio dell'auto
    // succede dopo la chiusura del flusso) si usa quello
    private var lastPartial: String? = null
    private var carRound = false

    // In auto anche il player di Android Auto mostra "In ascolto…" e il testo capito. Da qui e non dalla
    // composizione: con la Main dietro (tasto 🎤 del player, doppio tocco su ⏮) l'interfaccia è ferma
    private fun setListening(listening: Boolean, text: String? = null) {
        isListening = listening
        if (!listening) com.fcaronte.aabrowser.direct.DirectMic.stop()
        partialText = text
        CarMediaService.showVoiceListening(listening, text)
    }

    fun toggle() {
        if (isListening) cancel() else start()
    }

    fun start() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
        if (!granted) {
            onError(SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            onError(SpeechRecognizer.ERROR_CLIENT)
            return
        }
        val speech = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also { recognizer = it }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }
        lastPartial = null
        setListening(true)
        carRound = com.fcaronte.aabrowser.direct.DirectMic.start(intent)   // Automikro: Direktmodus oder normales Android Auto
        com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "voice command: mic=${if (carRound) "car" else "phone"}")
        try {
            speech.cancel()
            speech.setRecognitionListener(listener)
            speech.startListening(intent)
        } catch (e: Exception) {
            AppLog.e(TAG, "startListening failed", e)
            setListening(false)
            onError(SpeechRecognizer.ERROR_CLIENT)
        }
    }

    fun cancel() {
        setListening(false)
        try {
            recognizer?.cancel()
        } catch (_: Exception) {
        }
    }

    internal fun release() {
        cancel()
        try {
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            // Annullato da noi (secondo tocco, schermata chiusa): niente avvisi
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "voice command: recognizer error $error (partial=\"$lastPartial\")")
            if (!isListening) return
            // Finale vuoto ma il testo si è visto scrivere: vale quello (nessun passaggio al microfono del telefono)
            lastPartial?.takeIf { it.isNotBlank() && (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) }?.let { text ->
                android.util.Log.i(TAG, "recognizer error $error: using the last partial text")
                lastPartial = null
                setListening(false)
                onResult(listOf(text))
                return
            }
            // Con l'audio dell'auto il riconoscimento è fallito: si riprova subito con il microfono del telefono
            if (carRound && com.fcaronte.aabrowser.direct.DirectMic.shouldFallBack(error)) {
                isListening = false
                start()
                return
            }
            setListening(false)
            onError(error)
        }

        override fun onResults(results: Bundle?) {
            if (!isListening) return
            setListening(false)
            var texts = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                .filter { it.isNotBlank() }
            if (texts.isEmpty() && !lastPartial.isNullOrBlank()) {
                android.util.Log.i(TAG, "empty result: using the last partial text")
                texts = listOf(lastPartial!!)
            }
            android.util.Log.i(TAG, "recognizer result: ${texts.size} phrases")
            if (texts.isEmpty()) onError(SpeechRecognizer.ERROR_NO_MATCH) else onResult(texts)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull { it.isNotBlank() }
                ?.let { lastPartial = it; setListening(true, it) }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private companion object {
        const val TAG = "VoiceCommandInput"
    }
}

@Composable
fun rememberVoiceCommandInput(onResult: (List<String>) -> Unit, onError: (Int) -> Unit): VoiceCommandInput {
    val context = LocalContext.current
    val currentOnResult by rememberUpdatedState(onResult)
    val currentOnError by rememberUpdatedState(onError)
    val input = remember(context) {
        VoiceCommandInput(context, onResult = { currentOnResult(it) }, onError = { currentOnError(it) })
    }
    DisposableEffect(input) {
        onDispose { input.release() }
    }
    return input
}
