package com.jarvis.app

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener

/**
 * Escucha todo el tiempo esperando la palabra «Jarvis» (como Siri).
 * Al oírla muestra el panel sobre cualquier app, escucha la orden, la ejecuta y responde.
 */
class WakeService : Service() {

    private lateinit var prefs: Prefs
    private lateinit var overlay: Overlay
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private var mode = 0          // 0 = esperando "Jarvis", 1 = esperando la orden
    private var wakeSeen = false
    private var busy = false      // ejecutando o hablando
    private var active = false    // el reconocedor está escuchando
    private var paused = false    // la pantalla de Jarvis está usando el micrófono
    private var running = false
    private var errCount = 0

    /** Si dejas de hablar ~1 segundo, termina antes de esperar el silencio largo del sistema. */
    private val stopRun = Runnable {
        try {
            rec?.stopListening()
        } catch (e: Exception) {
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        overlay = Overlay(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH, "Jarvis te escucha", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CH_ALERT, "Respuestas de Jarvis", NotificationManager.IMPORTANCE_HIGH))
        AppIndex.warm(this)
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.let { VoiceUtil.setup(it, prefs.speed) }
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) { main.post { afterSpeak() } }
                    override fun onError(utteranceId: String?) { main.post { afterSpeak() } }
                })
                ttsReady = true
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                prefs.wakeOn = false
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_PAUSE -> {
                paused = true
                main.removeCallbacks(stopRun)
                try {
                    rec?.cancel()
                } catch (e: Exception) {
                }
                active = false
                return START_STICKY
            }
            ACTION_RESUME -> {
                paused = false
                main.postDelayed({ listen() }, 500)
                return START_STICKY
            }
        }
        if (!prefs.wakeOn ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            stopSelf()
            return START_NOT_STICKY
        }
        val stop = PendingIntent.getService(
            this, 1, Intent(this, WakeService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE
        )
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis te escucha")
            .setContentText("Di «Jarvis» para hablarme")
            .setContentIntent(open)
            .addAction(Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), "Detener", stop).build())
            .setOngoing(true)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                startForeground(2, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(2, n)
            }
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!running) {
            running = true
            main.post { listen() }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        try {
            rec?.destroy()
        } catch (e: Exception) {
        }
        rec = null
        tts?.shutdown()
        overlay.hide()
        super.onDestroy()
    }

    // ---------- escucha ----------

    private fun listen() {
        if (!running || busy || active || paused) return
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            stopSelf()
            return
        }
        if (rec == null) {
            rec = SpeechRecognizer.createSpeechRecognizer(this)
            rec?.setRecognitionListener(listener)
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1100L)
            .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        if (Build.VERSION.SDK_INT >= 33) {
            // Ayuda al reconocedor a acertar el nombre y las palabras más usadas.
            i.putStringArrayListExtra(
                RecognizerIntent.EXTRA_BIASING_STRINGS,
                arrayListOf("Jarvis", "Jarvis abre", "Jarvis busca", "WhatsApp", "YouTube", "Wi-Fi", "Bluetooth", "Google")
            )
        }
        try {
            active = true
            rec?.startListening(i)
        } catch (e: Exception) {
            active = false
            restartLater(1500)
        }
    }

    private fun restartLater(ms: Long) {
        main.postDelayed({ listen() }, ms)
    }

    private fun resetRecognizer() {
        try {
            rec?.destroy()
        } catch (e: Exception) {
        }
        rec = null
        active = false
    }

    private fun scheduleEarlyStop() {
        main.removeCallbacks(stopRun)
        main.postDelayed(stopRun, 1000)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return
            if (l.isEmpty()) return
            if (mode == 0) {
                if (!wakeSeen && l.any { Commands.hasWake(it) }) {
                    wakeSeen = true
                    overlay.show("JARVIS", "Te escucho…")
                }
                if (wakeSeen) {
                    val hit = l.firstOrNull { Commands.hasWake(it) }
                    if (hit != null && Commands.splitWake(hit).second.length >= 3) scheduleEarlyStop()
                }
            } else if (l[0].isNotBlank()) {
                overlay.show("TÚ DIJISTE", l[0])
                scheduleEarlyStop()
            }
        }

        override fun onResults(results: Bundle?) {
            main.removeCallbacks(stopRun)
            active = false
            errCount = 0
            val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: arrayListOf()
            if (mode == 1) {
                val text = l.firstOrNull()?.trim().orEmpty()
                if (text.isEmpty()) giveUp("No te escuché.") else process(text)
                return
            }
            val hit = l.firstOrNull { Commands.hasWake(it) }
            if (hit == null) {
                wakeSeen = false
                overlay.hide()
                restartLater(120)
                return
            }
            val rest = Commands.splitWake(hit).second
            if (rest.length >= 3) {
                process(rest)
            } else {
                mode = 1
                overlay.show("JARVIS", "Dime…")
                restartLater(80)
            }
        }

        override fun onError(error: Int) {
            main.removeCallbacks(stopRun)
            active = false
            if (paused) return
            if (mode == 1) {
                giveUp("No te escuché.")
                return
            }
            if (wakeSeen) {
                // Oyó el nombre pero la frase se cortó: pasa a esperar la orden.
                mode = 1
                overlay.show("JARVIS", "Dime…")
                restartLater(80)
                return
            }
            overlay.hide()
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> restartLater(150)
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> {
                    resetRecognizer()
                    restartLater(1200)
                }
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> stopSelf()
                else -> {
                    errCount++
                    resetRecognizer()
                    restartLater(minOf(1500L * errCount, 10000L))
                }
            }
        }
    }

    // ---------- ejecutar y responder ----------

    private fun giveUp(msg: String) {
        mode = 0
        wakeSeen = false
        overlay.show("JARVIS", msg)
        overlay.hideLater(1800)
        restartLater(700)
    }

    private fun process(text: String) {
        busy = true
        overlay.show("TÚ DIJISTE", text)
        Thread {
            val reply = try {
                Commands.handle(this, text, prefs)
            } catch (e: Exception) {
                "Algo falló con esa orden."
            }
            main.post { respond(reply) }
        }.start()
    }

    private fun respond(reply: String) {
        if (overlay.canShow()) overlay.show("JARVIS", reply) else notifyReply(reply)
        if (prefs.voice && ttsReady) {
            tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, Bundle(), "reply")
        } else {
            main.postDelayed({ afterSpeak() }, 1200)
        }
    }

    private fun afterSpeak() {
        busy = false
        wakeSeen = false
        if (Commands.awaitingAnswer()) {
            // Jarvis hizo una pregunta (por ejemplo, confirmar que apague el celular): escucha sin pedir el nombre.
            mode = 1
            overlay.show("JARVIS", "Di sí o no…")
        } else {
            mode = 0
            overlay.hideLater(2200)
        }
        main.postDelayed({ listen() }, 300)
    }

    private fun notifyReply(text: String) {
        val n = Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(3, n)
    }

    companion object {
        const val CH = "jarvis_wake"
        const val CH_ALERT = "jarvis_replies"
        const val ACTION_STOP = "com.jarvis.app.STOP_WAKE"
        const val ACTION_PAUSE = "com.jarvis.app.PAUSE_WAKE"
        const val ACTION_RESUME = "com.jarvis.app.RESUME_WAKE"
    }
}
