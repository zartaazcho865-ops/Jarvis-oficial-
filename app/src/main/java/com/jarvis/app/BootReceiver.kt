package com.jarvis.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Al prender el celular, Jarvis se activa solo. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && Prefs(context).serviceOn) {
            try {
                context.startForegroundService(Intent(context, JarvisService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}
