// SPDX-License-Identifier: GPL-3.0-or-later
package com.fcaronte.aabrowser.direct

import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.os.ParcelFileDescriptor
import android.speech.RecognizerIntent
import net.prototux.aare.aap.channels.MicrophoneChannel
import java.io.FileOutputStream

/**
 * Microfono dell'autoradio in modalità diretta: l'audio PCM che l'auto manda sul canale del microfono diventa la
 * sorgente del riconoscimento vocale (EXTRA_AUDIO_SOURCE, Android 13+). Senza modalità diretta, senza il canale o
 * sotto Android 13 non cambia niente: si usa il microfono del telefono. Mai audio su disco né nel registro.
 */
object DirectMic {
    private const val TAG = "DirectMic"

    @Volatile private var channel: MicrophoneChannel? = null
    @Volatile private var sink: FileOutputStream? = null
    @Volatile private var rate = 16000
    @Volatile private var channels = 1

    /** Il contesto dello schermo dell'auto (la Main): il riconoscimento vocale ci si lega come quello dei comandi vocali. */
    @Volatile var uiContext: android.content.Context? = null

    internal fun attach(mic: MicrophoneChannel) {
        carMicFailed = false
        channel = mic
        mic.config?.let { rate = it.samplingRate; channels = it.numberOfChannels.coerceAtLeast(1) }
    }

    internal fun detach() {
        closeSink()
        micOpen = false
        channel = null
    }

    // Fine della frase: il riconoscitore con una sorgente audio nostra non sa quando smettere (il tubo non finisce mai),
    // quindi lo decidiamo qui e chiudiamo il tubo: lui vede la fine del file e dà il risultato.
    @Volatile private var startedAt = 0L
    @Volatile private var speechSeen = false
    @Volatile private var lastLoudAt = 0L

    internal fun onData(data: ByteArray, offset: Int, length: Int) {
        val out = sink ?: return
        bytesIn += length
        val now = SystemClock.elapsedRealtime()
        // La voce si riconosce sul segnale com'è arrivato; l'amplificazione viene dopo, altrimenti anche il rumore sembrerebbe voce
        var sum = 0.0
        var n = 0
        var i = offset
        while (i + 1 < offset + length) {
            val sample = ((data[i].toInt() and 0xff) or (data[i + 1].toInt() shl 8)).toShort().toInt()
            sum += sample.toDouble() * sample
            n++
            i += 2
        }
        val rms = if (n > 0) Math.sqrt(sum / n) else 0.0
        if (rms > peakRms) peakRms = rms
        // Rumore di fondo: il più basso dei primi 0,6 s; la voce è quello che sta sopra
        if (now - startedAt < NOISE_MS) {
            if (noiseRms < 0.0 || rms < noiseRms) noiseRms = rms
        }
        val threshold = maxOf(MIN_LOUD_RMS, (if (noiseRms > 0) noiseRms else 0.0) * 2.5)
        if (n > 0 && rms > threshold) {
            speechSeen = true
            lastLoudAt = now
        }
        amplify(data, offset, length)
        try {
            out.write(data, offset, length)
        } catch (_: Exception) {
            stop()
            return
        }
        val silentFor = now - lastLoudAt
        // Automikro im normalen Android Auto: laengere Pause erlauben (Fahrgeraeusch, man ueberlegt kurz beim Namen)
        val endSilence = if (projRec != null) PROJ_END_SILENCE_MS else END_SILENCE_MS
        val end = (speechSeen && silentFor > endSilence) ||
            (!speechSeen && now - startedAt > NO_SPEECH_MS) || now - startedAt > MAX_LISTEN_MS
        if (end) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "end of speech (heard=$speechSeen, noise=${noiseRms.toInt()}, peak=${peakRms.toInt()}, gain=${"%.1f".format(gain)})")
            closeSink()
            main.post { stop() }
        }
    }

    @Volatile private var peakRms = 0.0
    @Volatile private var noiseRms = -1.0
    private const val MIN_LOUD_RMS = 200.0
    @Volatile private var gain = 1.0
    @Volatile private var recentPeak = 0.0

    /**
     * I microfoni delle auto danno un segnale basso (picchi di poche centinaia su 32767) e il riconoscimento non capisce: si
     * porta il picco recente verso un livello normale, al massimo 20 volte.
     */
    private fun amplify(data: ByteArray, offset: Int, length: Int) {
        var peak = 0
        var i = offset
        while (i + 1 < offset + length) {
            val sample = ((data[i].toInt() and 0xff) or (data[i + 1].toInt() shl 8)).toShort().toInt()
            if (kotlin.math.abs(sample) > peak) peak = kotlin.math.abs(sample)
            i += 2
        }
        recentPeak = maxOf(peak.toDouble(), recentPeak * 0.995)
        val wanted = if (recentPeak > 30) (TARGET_PEAK / recentPeak).coerceIn(1.0, MAX_GAIN) else 1.0
        gain += (wanted - gain) * 0.2
        if (gain <= 1.01) return
        i = offset
        while (i + 1 < offset + length) {
            val sample = ((data[i].toInt() and 0xff) or (data[i + 1].toInt() shl 8)).toShort().toInt()
            val boosted = (sample * gain).toInt().coerceIn(-32768, 32767)
            data[i] = (boosted and 0xff).toByte()
            data[i + 1] = (boosted shr 8).toByte()
            i += 2
        }
    }

    private const val TARGET_PEAK = 9000.0
    private const val MAX_GAIN = 20.0
    private const val NOISE_MS = 600L
    private const val END_SILENCE_MS = 1200L
    private const val PROJ_END_SILENCE_MS = 2200L
    private const val NO_SPEECH_MS = 7000L
    private const val MAX_LISTEN_MS = 20000L

    /** Il riconoscimento non ha funzionato con l'audio dell'auto: da qui in avanti si usa il microfono del telefono. */
    @Volatile var carMicFailed = false
        private set
    @Volatile private var bytesIn = 0L

    /**
     * Chiamata quando il riconoscimento finisce con un errore ([error] è il codice di SpeechRecognizer). Se l'errore è
     * arrivato presto o senza audio dall'auto, il microfono dell'auto non serve: si ripiega sul telefono. Vero = riprovare.
     */
    fun shouldFallBack(error: Int): Boolean {
        if (carMicFailed || startedAt == 0L) return false
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "recognizer error $error after $elapsed ms, $bytesIn bytes from the car")
        if (elapsed > 4000 && bytesIn > 0) return false
        carMicFailed = true
        stop()
        return true
    }

    val available: Boolean get() = Build.VERSION.SDK_INT >= 33 && (channel != null || projAudio != null)

    /**
     * Automikro im normalen Android Auto (ohne Direktmodus): liefert den CarAudioManager des Hosts (gesetzt von der Main
     * im Auto), null = nicht im Auto. Das Audio laeuft dann genauso durch [onData] wie im Direktmodus.
     */
    @Volatile var projAudio: (() -> Any?)? = null
    @Volatile private var projRec: com.google.android.gms.car.CarAudioRecord? = null

    private fun preparePipe(intent: Intent) {
        closeSink()
        startedAt = SystemClock.elapsedRealtime()
        bytesIn = 0L
        peakRms = 0.0
        noiseRms = -1.0
        gain = 1.0
        recentPeak = 0.0
        speechSeen = false
        lastLoudAt = startedAt
        closeTask?.let { main.removeCallbacks(it) }
        closeTask = null
        val pipe = ParcelFileDescriptor.createPipe()
        sink = FileOutputStream(pipe[1].fileDescriptor)
        sinkFd = pipe[1]
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, channels)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
        intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
    }

    private fun startProjected(intent: Intent): Boolean {
        val mgr = projAudio?.invoke() as? com.google.android.gms.car.CarAudioManager
        if (mgr == null) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone (Android Auto): no audio manager from the host")
            return false
        }
        return try {
            val streams = mgr.audioRecordStreams
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone (Android Auto): streams ${streams?.joinToString()}")
            val stream = streams?.firstOrNull() ?: return false
            val configs = mgr.getAudioRecordConfigurations(stream) ?: emptyArray()
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone (Android Auto): configs ${configs.joinToString { "${it.sampleRate}Hz/${it.channelConfig}/${it.audioFormat}" }}")
            var idx = configs.indexOfFirst { it.sampleRate == 16000 }
            if (idx < 0) idx = 0
            val cfg = configs.getOrNull(idx)
            rate = cfg?.sampleRate ?: 16000
            channels = if (cfg?.channelConfig == android.media.AudioFormat.CHANNEL_IN_STEREO) 2 else 1
            val size = maxOf(mgr.getAudioRecordMinBufferSize(stream, idx), 2048) * 2
            val rec = mgr.createCarAudioRecord(stream, idx, size)
            projRec?.let { old -> runCatching { old.stop() }; runCatching { old.release() } }
            projRec = rec
            preparePipe(intent)
            rec.startRecording()
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone (Android Auto) open ($rate Hz, $channels ch, buffer $size)")
            Thread({
                val buf = ByteArray(size / 2)
                try {
                    while (sink != null && projRec === rec) {
                        val n = rec.read(buf, 0, buf.size)
                        if (n < 0) break
                        if (n > 0) onData(buf, 0, n)
                    }
                } catch (e: Exception) {
                    com.fcaronte.aabrowser.utils.DiagnosticLog.w(TAG, "car microphone (Android Auto) read: ${e.javaClass.simpleName}")
                } finally {
                    if (projRec === rec) {
                        projRec = null
                        runCatching { rec.stop() }
                        runCatching { rec.release() }
                    }
                    com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone (Android Auto) closed ($bytesIn bytes received)")
                }
            }, "CarMicReader").start()
            true
        } catch (e: Throwable) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.w(TAG, "car microphone (Android Auto) not available: ${e.javaClass.simpleName}: ${e.message}")
            closeSink()
            projRec?.let { r -> runCatching { r.release() } }
            projRec = null
            false
        }
    }

    /**
     * Apre il microfono dell'auto e mette nell'[intent] la sorgente audio. Restituisce false (intent intatto) se
     * non è possibile: chi chiama ascolta con il microfono del telefono.
     */
    fun start(intent: Intent): Boolean {
        if (Build.VERSION.SDK_INT < 33 || carMicFailed || !com.fcaronte.aabrowser.settings.AppSettings.directCarMic.value) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone skipped (sdk=${Build.VERSION.SDK_INT}, failedBefore=$carMicFailed, setting=${com.fcaronte.aabrowser.settings.AppSettings.directCarMic.value}, projection=${projAudio != null})")
            return false
        }
        val mic = channel ?: return startProjected(intent)
        return try {
            // Niente chiusura del microfono prima di riaprirlo: l'autoradio (Ford SYNC 3) si bloccava con apri/chiudi ravvicinati
            closeSink()
            startedAt = SystemClock.elapsedRealtime()
            bytesIn = 0L
            peakRms = 0.0
            noiseRms = -1.0
            gain = 1.0
            recentPeak = 0.0
            speechSeen = false
            lastLoudAt = startedAt
            closeTask?.let { main.removeCallbacks(it) }
            closeTask = null
            val pipe = ParcelFileDescriptor.createPipe()
            sink = FileOutputStream(pipe[1].fileDescriptor)
            sinkFd = pipe[1]
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, channels)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, android.media.AudioFormat.ENCODING_PCM_16BIT)
            intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, rate)
            if (!micOpen) {
                mic.openMic()
                micOpen = true
                openedAt = SystemClock.elapsedRealtime()
            }
            com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone requested ($rate Hz, $channels ch)")
            true
        } catch (e: Exception) {
            com.fcaronte.aabrowser.utils.DiagnosticLog.w(TAG, "car microphone not available: ${e.javaClass.simpleName}")
            closeSink()
            false
        }
    }

    @Volatile private var sinkFd: ParcelFileDescriptor? = null

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var micOpen = false
    private var openedAt = 0L
    private var closeTask: Runnable? = null
    private const val MIN_OPEN_MS = 1500L

    private fun closeSink() {
        sink = null
        runCatching { sinkFd?.close() }
        sinkFd = null
    }

    /** Smette di mandare audio e chiude il microfono dell'auto, mai prima di [MIN_OPEN_MS] dall'apertura. */
    fun stop() {
        closeSink()
        projRec?.let { r ->
            projRec = null
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        if (!micOpen) return
        closeTask?.let { main.removeCallbacks(it) }
        val wait = (openedAt + MIN_OPEN_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
        val task = Runnable {
            closeTask = null
            if (sink == null && micOpen) {
                micOpen = false
                runCatching { channel?.closeMic() }
                com.fcaronte.aabrowser.utils.DiagnosticLog.i(TAG, "car microphone closed ($bytesIn bytes received)")
            }
        }
        closeTask = task
        main.postDelayed(task, wait)
    }
}
