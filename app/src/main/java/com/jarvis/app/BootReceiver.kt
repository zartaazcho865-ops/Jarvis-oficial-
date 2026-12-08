package com.jarvis.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Al prender el celular, Jarvis se activa solo. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val p = Prefs(context)
        if (p.serviceOn) {
            try {
                context.startForegroundService(Intent(context, JarvisService::class.java))
            } catch (e: Exception) {
            }
        }
        if (p.wakeOn) {
            // En Android 14 o más nuevo el micrófono no puede arrancar solo al prender el celular:
            // si falla, basta con abrir la app una vez.
            try {
                context.startForegroundService(Intent(context, WakeService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
