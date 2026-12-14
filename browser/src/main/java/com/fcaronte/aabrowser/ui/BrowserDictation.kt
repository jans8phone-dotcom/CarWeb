package com.fcaronte.aabrowser.ui
import com.fcaronte.aabrowser.web.InputScripts
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.WebView
import com.fcaronte.aabrowser.utils.AppLog

/** Ein laufendes Diktat. [finish] = „fertig“: was bisher erkannt wurde, geht sofort an die Seite. */
internal class DictationHandle internal constructor(private val onFinish: () -> Unit) {
    fun finish() = onFinish()
}

/**
 * Stellt die Signaltöne der Spracherkennung stumm, solange das Diktat läuft: den Start-Piep hört man, die Pieps beim
 * Weiterhören nach einer Pause und am Ende nicht. Nur Ströme, die vorher nicht stumm waren, werden danach wieder laut.
 * Die Musik pausiert/duckt während der Erkennung ohnehin (die Erkennung nimmt den Audio-Fokus).
 */
private class BeepMute(context: Context?) {
    private val audio = context?.applicationContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val muted = mutableListOf<Int>()

    fun mute() {
        val am = audio ?: return
        if (muted.isNotEmpty()) return
        for (stream in STREAMS) {
            try {
                if (!am.isStreamMute(stream)) {
                    am.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                    muted.add(stream)
                }
            } catch (_: Exception) { // z. B. «Nicht stören»: diesen Strom auslassen
            }
        }
        AppLog.d("##BrowserScreen", "Voice input: beeps muted (${muted.size} streams)")
    }

    fun unmute() {
        val am = audio ?: return
        for (stream in muted) {
            try { am.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Exception) {}
        }
        muted.clear()
    }

    companion object {
        val STREAMS = intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_SYSTEM)
    }
}

/** Erst so lange nach «bereit» stumm schalten: der Start-Piep soll noch zu hören sein. */
private const val MUTE_AFTER_READY_MS = 700L
/** So lange nach dem Ende bleibt es stumm (der Schluss-Piep kommt kurz danach). */
private const val UNMUTE_DELAY_MS = 600L
/** Sicherheitsgrenze: spätestens dann wieder laut. */
private const val MUTE_MAX_MS = 60_000L

/** Wie lange nach einer Sprechpause noch auf Weiterreden gewartet wird, bevor der Text an die Seite geht. */
private const val CONTINUE_WAIT_MS = 3500L
/** Höchstens so viele Anschluss-Runden (Sicherheitsgrenze). */
private const val MAX_ROUNDS = 6
/** Stille, die die Spracherkennung abwarten soll, bevor sie eine Runde beendet (nicht jede Erkennung hält sich daran). */
private const val SILENCE_MS = 3000L

/**
 * Diktat ins Feld der Seite über die System-Spracherkennung (Mikro des Popups oder AndroidBridge.startDictation).
 *
 * Die System-Erkennung hört nach einer kurzen Pause auf. Damit man beim Sprechen kurz überlegen kann („Spiel … Joris“),
 * wird nach jeder Runde gleich weiter zugehört und der Text angehängt. Kommt [CONTINUE_WAIT_MS] lang nichts mehr,
 * geht der gesamte Text an die Seite. Ein Tipp auf die Karte („In ascolto…“) schickt sofort ab, was schon da ist.
 */
internal fun startDictation(
    speechRecognizer: SpeechRecognizer,
    prompt: String,
    webView: () -> WebView?,
    setText: (String?) -> Unit = {},
    setListening: (Boolean) -> Unit,
): DictationHandle {
    val handler = Handler(Looper.getMainLooper())
    val beeps = BeepMute(webView()?.context)
    val unmuteNow = Runnable { beeps.unmute() }
    val heard = StringBuilder()
    var partial = ""
    var round = 0
    var heardSpeechThisRound = false
    var done = false
    var finishing = false
    var carRound = false

    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, SILENCE_MS)
    }

    fun currentText(): String = listOf(heard.toString(), partial).filter { it.isNotBlank() }.joinToString(" ").trim()

    fun deliver() {
        if (done) return
        done = true
        com.fcaronte.aabrowser.direct.DirectMic.stop()
        handler.removeCallbacksAndMessages(null)
        // Der Schluss-Piep kommt kurz nach dem Ende: erst danach wieder laut
        handler.postDelayed(unmuteNow, UNMUTE_DELAY_MS)
        val spokenText = currentText()
        setText(null)
        setListening(false)
        com.fcaronte.aabrowser.utils.DiagnosticLog.i("Dictation", "done: rounds=${round + 1}, text=\"$spokenText\"")
        if (spokenText.isEmpty()) return
        // Eine Seite, die das Diktat selbst angefordert hat (Suchkarte), bekommt den Text direkt:
        // kein Fokus aufs Feld, also keine Handy-Tastatur und kein Tastatur/Mikro-Fenster
        val quoted = org.json.JSONObject.quote(spokenText)
        val view = webView()
        view?.evaluateJavascript(
            "(function(t){try{return typeof window.aabDictationResult==='function'&&window.aabDictationResult(t)===true;}catch(e){return false;}})($quoted)"
        ) { handled ->
            if (handled == "true") {
                AppLog.d("##BrowserScreen", "Voice input written: callback")
            } else {
                // Come è stato scritto (exec, refocused:exec, no-target, ...): solo nei log
                view?.evaluateJavascript(
                    InputScripts.getInjectTextScript(spokenText)
                ) { written -> AppLog.d("##BrowserScreen", "Voice input written: $written") }
            }
        }
    }

    // In einer Anschluss-Runde: kommt in CONTINUE_WAIT_MS kein Wort, ist man fertig
    val noMoreSpeech = Runnable {
        if (!done && !heardSpeechThisRound) {
            try { speechRecognizer.cancel() } catch (_: Exception) {}
            deliver()
        }
    }

    fun listen() {
        if (done) return
        heardSpeechThisRound = false
        // Jede Runde eine eigene Audioquelle: Automikro, wenn es geht (Direktmodus oder normales Android Auto),
        // sonst wie bisher das Handy-Mikro
        val roundIntent = Intent(intent)
        val car = com.fcaronte.aabrowser.direct.DirectMic.start(roundIntent)
        carRound = car
        com.fcaronte.aabrowser.utils.DiagnosticLog.i("Dictation", "round $round, mic=${if (car) "car" else "phone"}")
        try {
            speechRecognizer.startListening(roundIntent)
        } catch (e: Exception) {
            AppLog.e("##BrowserScreen", "Voice input: startListening failed", e)
            deliver()
            return
        }
        if (round > 0) handler.postDelayed(noMoreSpeech, CONTINUE_WAIT_MS)
    }

    speechRecognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (round == 0 && !done) {
                handler.postDelayed({ if (!done) beeps.mute() }, MUTE_AFTER_READY_MS)
                handler.postDelayed(unmuteNow, MUTE_MAX_MS)
            }
        }
        override fun onBeginningOfSpeech() {
            heardSpeechThisRound = true
            handler.removeCallbacks(noMoreSpeech)
        }
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.i("Dictation", "error $error in round $round (partial=\"$partial\")")
            // Mit dem Automikro hat es nicht geklappt: dieselbe Runde gleich mit dem Handy-Mikro
            if (!done && carRound && com.fcaronte.aabrowser.direct.DirectMic.shouldFallBack(error)) {
                handler.postDelayed({ listen() }, 150)
                return
            }
            // Pause ohne Weiterreden (oder anderer Fehler): abschicken, was da ist
            deliver()
        }

        override fun onResults(results: Bundle?) {
            if (done) return
            // Mit dem Automikro kommt das Endergebnis manchmal leer, obwohl der Text als Zwischenergebnis
            // schon da war (und angezeigt wurde): dann das letzte Zwischenergebnis nehmen
            val piece = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().trim()
                .ifEmpty { partial }
            com.fcaronte.aabrowser.utils.DiagnosticLog.i("Dictation", "result in round $round: \"$piece\" (partial=\"$partial\")")
            if (piece.isNotEmpty()) heard.append(if (heard.isEmpty()) piece else " $piece")
            partial = ""
            setText(currentText().ifEmpty { null })
            if (finishing || piece.isEmpty() || round + 1 >= MAX_ROUNDS) {
                deliver()
            } else {
                // Weiter zuhören: man darf kurz überlegen
                round++
                handler.postDelayed({ listen() }, 150)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
            if (!text.isNullOrBlank()) {
                partial = text.trim()
                setText(currentText())
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    })
    listen()

    return DictationHandle {
        if (done) return@DictationHandle
        finishing = true
        // Sofort abschicken, was schon erkannt wurde (noch nichts gesagt = abbrechen)
        try { speechRecognizer.cancel() } catch (_: Exception) {}
        deliver()
    }
}
