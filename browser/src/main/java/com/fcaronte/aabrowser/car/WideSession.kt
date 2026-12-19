package com.fcaronte.aabrowser.car

import android.content.Intent
import android.util.Log
import androidx.car.app.CarContext
import com.fcaronte.aabrowser.voice.VoiceCommandRouter
import com.fcaronte.aabrowser.voice.VoiceCommands
import androidx.car.app.Screen
import androidx.car.app.Session

/**
 * Tocco sulla scheda del player di Android Auto: se la sessione non dichiara un'app (l'opzione "Il tocco sul player apre
 * CarWeb", vedi CarMediaService) arriva alla prima app del pacchetto nel menu, cioè qui, con l'azione
 * MEDIA_SHOW_PLAYBACK_VIEW. "Ok Google, apri CarWeb" arriva sempre qui: con la stessa opzione passa alla Main
 * (MainHandOver). Non si può evitare da qui: se la Wide si chiude, Android Auto la riapre subito (log del 20/10
 * e del 06/11/2026). Per questo la Wide non chiama navigationStarted() e la navigazione in corso di Maps non si ferma
 * (vedi WideScreen).
 */
class WideSession : Session() {
    override fun onCreateScreen(intent: Intent): Screen {
        Log.d(TAG, "onCreateScreen: ${describe(intent)}")
        if (MainHandOver.opensMainOnStart(intent)) {
            Log.i(TAG, "Wide started: CarWeb (Main) comes to the front")
            MainHandOver.openMainSoon(carContext)
        }
        return WideScreen(carContext)
    }

    override fun onNewIntent(intent: Intent) {
        Log.d(TAG, "onNewIntent: ${describe(intent)}")
        // Aperta da Gemini mentre era già avviata: davanti va la Main
        if (MainHandOver.isAssistantOpen(intent) && MainHandOver.wantsMain()) {
            MainHandOver.openMainSoon(carContext)
            return
        }
        // "Portami a …" ridato alla Wide: è lei il navigatore attivo di Android Auto. La pagina di Maps è già aperta
        if (intent.action == CarContext.ACTION_NAVIGATE) {
            if (VoiceCommandRouter.isOwnNavigation()) {
                Log.d(TAG, "Navigation request came back to the Wide: the Maps page stays")
            } else {
                // Una richiesta di navigazione (Gemini, «portami a …») data alla Wide come navigatore: il testo vale come comando
                // («cerca … su YouTube», «metti la radio»); se non è un comando è una destinazione e si aprono le indicazioni
                val text = VoiceCommands.destinationFromNavigation(intent.dataString)
                if (text != null) {
                    val parsed = VoiceCommands.parse(text)
                    val command = if (parsed is VoiceCommands.Command.Unmatched) VoiceCommands.Command.Navigate(text) else parsed
                    Log.i(TAG, "Navigation request used as a voice command: ${command::class.simpleName}")
                    VoiceCommandRouter.dispatch(command, VoiceCommandRouter.Target.WIDE)
                } else {
                    Log.i(TAG, "Navigation request without a destination text: ignored")
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun describe(intent: Intent): String {
        val extras = intent.extras?.let { bundle -> bundle.keySet().joinToString { key -> "$key=${bundle.get(key)}" } }
        return "action=${intent.action} categories=${intent.categories} extras=[$extras]"
    }

    private companion object {
        const val TAG = "WideSession"
    }
}
