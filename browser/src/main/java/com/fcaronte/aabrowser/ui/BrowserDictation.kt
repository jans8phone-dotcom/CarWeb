package com.fcaronte.aabrowser.ui
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.fcaronte.aabrowser.web.InputScripts
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.webkit.WebView
import com.fcaronte.aabrowser.utils.AppLog

/**
 * Dictation into the page field through the system recognizer (the mic of the input popup): the first result is written into the
 * field that has the focus. [webView] is read when the result arrives, [setListening] drives the «in ascolto» card.
 */
internal fun startDictation(
    speechRecognizer: SpeechRecognizer,
    prompt: String,
    webView: () -> WebView?,
    setListening: (Boolean) -> Unit,
) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
    }
    speechRecognizer.setRecognitionListener(object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {
            setListening(false)
        }

        override fun onError(error: Int) {
            setListening(false)
        }

        override fun onResults(results: Bundle?) {
            val spokenText =
                results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
            if (!spokenText.isNullOrEmpty()) {
                // Come è stato scritto (exec, refocused:exec, no-target, ...): solo nei log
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
                        view?.evaluateJavascript(
                            InputScripts.getInjectTextScript(spokenText)
                        ) { written -> AppLog.d("##BrowserScreen", "Voice input written: $written") }
                    }
                }
            }
            setListening(false)
        }

        override fun onPartialResults(partialResults: Bundle?) {}
        override fun onEvent(eventType: Int, params: Bundle?) {}
    })
    speechRecognizer.startListening(intent)
}
