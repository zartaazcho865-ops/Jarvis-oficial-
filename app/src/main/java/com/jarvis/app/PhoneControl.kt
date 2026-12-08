package com.jarvis.app

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent

/** Control del celular por voz: Wi-Fi, datos, Bluetooth, brillo, apagar, bloquear, capturas... */
object PhoneControl {

    private fun open(ctx: Context, i: Intent): Boolean {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun needAccess(ctx: Context, what: String): String {
        open(ctx, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        return "Para $what necesito el permiso de Accesibilidad. Te abrí la pantalla: busca Jarvis y actívalo."
    }

    /** Devuelve la respuesta si la orden era de control del celular, o null si no lo era. */
    fun handle(ctx: Context, n: String): String? {
        val off = Regex("\\b(apaga|desactiva|desconecta|quita|corta|deshabilita|cierra)\\b").containsMatchIn(n)
        val on = Regex("\\b(enciende|prende|activa|conecta|habilita|pon|abre)\\b").containsMatchIn(n)

        // apagar o reiniciar el celular (pide confirmación)
        if (Regex("\\b(apaga|apagate)\\b.*\\b(celular|celu|telefono|movil|dispositivo|equipo)\\b|^apagate$").containsMatchIn(n)) {
            if (!JarvisAccess.enabled()) return needAccess(ctx, "apagar el celular")
            return Commands.ask("¿Seguro que quieres apagar el celular? Di sí o no.") {
                JarvisAccess.instance?.startPower(false)
                "Apagando el celular."
            }
        }
        if (Regex("\\b(reinicia|reiniciar)\\b.*\\b(celular|celu|telefono|movil|dispositivo|equipo)\\b").containsMatchIn(n)) {
            if (!JarvisAccess.enabled()) return needAccess(ctx, "reiniciar el celular")
            return Commands.ask("¿Seguro que quieres reiniciar el celular? Di sí o no.") {
                JarvisAccess.instance?.startPower(true)
                "Reiniciando el celular."
            }
        }

        // bloquear pantalla y capturas
        if (Regex("\\b(bloquea|apaga)\\b.*\\b(pantalla|celular|celu|telefono)\\b").containsMatchIn(n) ||
            Regex("^bloquea(te)?$").containsMatchIn(n)
        ) {
            val a = JarvisAccess.instance ?: return needAccess(ctx, "bloquear la pantalla")
            return if (Build.VERSION.SDK_INT >= 28 && a.global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)) "Pantalla bloqueada."
            else "No pude bloquear la pantalla."
        }
        if (Regex("captura de pantalla|screenshot|pantallazo|\\bcaptura\\b").containsMatchIn(n)) {
            val a = JarvisAccess.instance ?: return needAccess(ctx, "sacar capturas de pantalla")
            return if (Build.VERSION.SDK_INT >= 28 && a.global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)) "Captura tomada."
            else "No pude sacar la captura."
        }

        // navegación del sistema
        if (Regex("^(ve|volver|vuelve|regresa|ir)( al| a la)? (inicio|pantalla de inicio|home)$|^inicio$").containsMatchIn(n))
            return global(ctx, AccessibilityService.GLOBAL_ACTION_HOME, "ir al inicio", "Voy al inicio.")
        if (Regex("^(ve |vuelve |regresa |volver )?atras$").containsMatchIn(n))
            return global(ctx, AccessibilityService.GLOBAL_ACTION_BACK, "volver atrás", "Atrás.")
        if (Regex("(apps|aplicaciones) recientes|multitarea").containsMatchIn(n))
            return global(ctx, AccessibilityService.GLOBAL_ACTION_RECENTS, "abrir las apps recientes", "Apps recientes.")
        if (Regex("\\b(abre|muestra|ver|baja)\\b.*\\bnotificaciones\\b").containsMatchIn(n))
            return global(ctx, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS, "abrir las notificaciones", "Notificaciones.")
        if (Regex("ajustes rapidos|panel rapido|configuracion rapida").containsMatchIn(n))
            return global(ctx, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS, "abrir los ajustes rápidos", "Ajustes rápidos.")

        // Wi-Fi, internet, datos, Bluetooth, modo avión
        if (Regex("\\bdatos( moviles| celulares)?\\b|red movil").containsMatchIn(n) && (on || off)) {
            val want = !off
            val i = if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            else Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
            return viaSettings(ctx, i, listOf("datos moviles", "datos", "mobile data", "red movil", "datos celulares"), want, "datos móviles")
        }
        if (Regex("wi-?fi|\\bwifi\\b|\\binternet\\b").containsMatchIn(n) && (on || off) && !Regex("busca|buscar").containsMatchIn(n)) {
            return wifi(ctx, !off)
        }
        if (n.contains("bluetooth") && (on || off)) return bluetooth(ctx, !off)
        if (Regex("modo avion|modo vuelo|avion\\b").containsMatchIn(n) && (on || off)) return airplane(ctx, !off)

        // No molestar y brillo
        if (Regex("no molestar").containsMatchIn(n)) return dnd(ctx, off)
        if (n.contains("brillo")) return brightness(ctx, n)

        // música y cámara
        if (Regex("^(pausa|pausar|pausa la (musica|cancion|reproduccion)|detene la musica)$").containsMatchIn(n))
            return media(ctx, KeyEvent.KEYCODE_MEDIA_PAUSE, "Pausado.")
        if (Regex("^(continua|reanuda|sigue|play|reproduce)( la (musica|cancion))?$").containsMatchIn(n))
            return media(ctx, KeyEvent.KEYCODE_MEDIA_PLAY, "Reproduciendo.")
        if (Regex("^(siguiente|proxima|pasa|salta)( la)?( cancion)?$|cancion siguiente").containsMatchIn(n))
            return media(ctx, KeyEvent.KEYCODE_MEDIA_NEXT, "Siguiente.")
        if (Regex("^(anterior|cancion anterior|vuelve a la anterior)$").containsMatchIn(n))
            return media(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS, "Anterior.")
        if (Regex("\\b(camara|selfie)\\b|^(toma|tomame|saca|sacame)( una)? foto").containsMatchIn(n)) {
            return if (open(ctx, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))) "Abriendo la cámara." else "No pude abrir la cámara."
        }
        return null
    }

    // ---------- piezas ----------

    private fun global(ctx: Context, action: Int, what: String, ok: String): String {
        val a = JarvisAccess.instance ?: return needAccess(ctx, what)
        return if (a.global(action)) ok else "No pude hacerlo."
    }

    /** Abre la pantalla de ajustes y, si hay Accesibilidad, toca el interruptor. */
    private fun viaSettings(ctx: Context, i: Intent, words: List<String>, want: Boolean, name: String): String {
        if (!open(ctx, i)) return "No pude abrir los ajustes de $name."
        val a = JarvisAccess.instance
            ?: return "Abrí los ajustes de $name. Toca el interruptor. Si activas Accesibilidad para Jarvis, lo hago yo solo."
        a.startToggle(words, want, true, name)
        return (if (want) "Enciendo " else "Apago ") + name + "."
    }

    private fun wifi(ctx: Context, want: Boolean): String {
        try {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            if (wm.isWifiEnabled == want) return "El Wi-Fi ya está " + (if (want) "encendido." else "apagado.")
        } catch (e: Exception) {
        }
        val i = if (Build.VERSION.SDK_INT >= 30) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS)
        return viaSettings(ctx, i, listOf("wi-fi", "wifi", "usar wi-fi"), want, "Wi-Fi")
    }

    private fun bluetooth(ctx: Context, want: Boolean): String {
        try {
            val ad = BluetoothAdapter.getDefaultAdapter()
            if (ad != null && ad.isEnabled == want) return "El Bluetooth ya está " + (if (want) "encendido." else "apagado.")
        } catch (e: Exception) {
        }
        return viaSettings(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), listOf("bluetooth", "usar bluetooth"), want, "Bluetooth")
    }

    private fun airplane(ctx: Context, want: Boolean): String {
        try {
            val cur = Settings.Global.getInt(ctx.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            if (cur == want) return "El modo avión ya está " + (if (want) "activado." else "desactivado.")
        } catch (e: Exception) {
        }
        return viaSettings(
            ctx, Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            listOf("modo avion", "modo vuelo", "avion", "airplane"), want, "modo avión"
        )
    }

    private fun dnd(ctx: Context, turnOff: Boolean): String {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            open(ctx, Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return "Necesito permiso para No molestar. Te abrí la pantalla: activa Jarvis."
        }
        nm.setInterruptionFilter(
            if (turnOff) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY
        )
        return if (turnOff) "No molestar desactivado." else "No molestar activado."
    }

    private fun brightness(ctx: Context, n: String): String {
        if (!Settings.System.canWrite(ctx)) {
            open(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
            return "Necesito permiso para cambiar el brillo. Te abrí la pantalla: actívalo para Jarvis."
        }
        return try {
            val cr = ctx.contentResolver
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            val cur = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            val pct = Regex("(\\d{1,3})\\s*(%|por ciento)?").find(n)?.groupValues?.get(1)?.toIntOrNull()
            val v = when {
                pct != null && Regex("al \\d|a \\d|en \\d|\\d\\s*(%|por ciento)").containsMatchIn(n) -> (pct.coerceIn(1, 100) * 255 / 100)
                Regex("maximo|a tope|al maximo").containsMatchIn(n) -> 255
                Regex("minimo|al minimo").containsMatchIn(n) -> 8
                Regex("sube|aumenta|mas|mayor").containsMatchIn(n) -> minOf(255, cur + 60)
                Regex("baja|disminuye|menos|menor|reduce").containsMatchIn(n) -> maxOf(8, cur - 60)
                else -> return "Dime si quieres subir o bajar el brillo, o un porcentaje."
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, v)
            "Brillo al ${v * 100 / 255} por ciento."
        } catch (e: Exception) {
            "No pude cambiar el brillo."
        }
    }

    private fun media(ctx: Context, code: Int, ok: String): String {
        return try {
            val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            ok
        } catch (e: Exception) {
            "No pude controlar la música."
        }
    }
}
