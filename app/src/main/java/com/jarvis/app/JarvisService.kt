package com.jarvis.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import java.util.Calendar

/**
 * Servicio que queda activo en segundo plano: vigila tu calendario, te avisa antes de cada evento
 * (las notificaciones se reflejan en tu reloj) y manda el resumen diario.
 */
class JarvisService : Service() {

    private lateinit var prefs: Prefs
    private val handler = Handler(Looper.getMainLooper())

    private val loop = object : Runnable {
        override fun run() {
            Thread {
                try {
                    tick()
                } catch (e: Exception) {
                }
            }.start()
            handler.postDelayed(this, 30000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_FG, "Jarvis activo", NotificationManager.IMPORTANCE_LOW)
        )
        val alerts = NotificationChannel(CH_ALERT, "Avisos de Jarvis", NotificationManager.IMPORTANCE_HIGH)
        alerts.enableVibration(true)
        nm.createNotificationChannel(alerts)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n = Notification.Builder(this, CH_FG)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Jarvis activo")
            .setContentText("Atento a tu agenda")
            .setContentIntent(openApp())
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, n)
        }
        handler.removeCallbacks(loop)
        handler.post(loop)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        super.onDestroy()
    }

    private fun openApp(): PendingIntent =
        PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )

    private fun alert(title: String, text: String) {
        val n = Notification.Builder(this, CH_ALERT)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setContentIntent(openApp())
            .setAutoCancel(true)
            .build()
        val id = (System.currentTimeMillis() % 100000L).toInt() + 10
        getSystemService(NotificationManager::class.java).notify(id, n)
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val lead = prefs.remMin * 60000L

        val list = Jarvis.events(this, now - 60000L, now + lead + 60000L)
        for (e in list) {
            if (e.allDay) continue
            val diff = e.start - now
            val key = "${e.id}:${e.start}"
            if (diff <= lead && diff > -60000L && !prefs.fired(key)) {
                prefs.markFired(key)
                val mins = Math.max(0L, Math.round(diff / 60000.0))
                val txt = if (mins <= 0L) "Ahora: ${e.title}" else "En $mins minutos: ${e.title}"
                alert("Jarvis", txt)
                if (prefs.remDiscord) Jarvis.discord(prefs.hook, "⏰ $txt")
            }
        }

        if (prefs.briefOn) {
            val c = Calendar.getInstance()
            val key = "${c.get(Calendar.YEAR)}-${c.get(Calendar.DAY_OF_YEAR)}"
            val nowMin = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
            val due = nowMin >= prefs.briefHour * 60 + prefs.briefMin
            if (due && prefs.lastBrief != key) {
                prefs.lastBrief = key
                val b = Jarvis.briefing(this, prefs.name)
                alert("Resumen del día", b)
                if (prefs.hook.isNotBlank()) Jarvis.discord(prefs.hook, "☀️ $b")
            }
        }
    }

    companion object {
        const val CH_FG = "jarvis_fg"
        const val CH_ALERT = "jarvis_alerts"
    }
}
