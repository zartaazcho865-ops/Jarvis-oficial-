package com.jarvis.app

import android.speech.tts.TextToSpeech
import java.util.Locale

/** Deja la voz de Jarvis lo más natural posible: elige la mejor voz en español disponible. */
object VoiceUtil {
    fun setup(tts: TextToSpeech, speed: Float) {
        try {
            var r = tts.setLanguage(Locale("es", "CL"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) r = tts.setLanguage(Locale("es", "US"))
            if (r == TextToSpeech.LANG_MISSING_DATA || r == TextToSpeech.LANG_NOT_SUPPORTED) tts.setLanguage(Locale("es", "ES"))
            val best = tts.voices
                ?.filter { it.locale.language == "es" }
                ?.maxWithOrNull(
                    compareBy({ if (it.locale.country in listOf("CL", "US", "MX", "419", "AR")) 1 else 0 }, { it.quality })
                )
            if (best != null) tts.voice = best
            tts.setSpeechRate(speed.coerceIn(0.6f, 1.6f))
            tts.setPitch(0.92f)
        } catch (e: Exception) {
        }
    }
}
