package com.jarvis.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.Normalizer
import java.text.SimpleDateFormat
import java.util.*

data class Ev(val id: Long, val title: String, val start: Long, val allDay: Boolean)

/** Lógica compartida: calendario del celular, Discord y lectura de fechas en español. */
object Jarvis {

    fun hasCalendar(ctx: Context): Boolean =
        ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Eventos del calendario del celular (incluye Google Calendar si está sincronizado). */
    fun events(ctx: Context, from: Long, to: Long): List<Ev> {
        if (!hasCalendar(ctx)) return emptyList()
        val out = ArrayList<Ev>()
        try {
            val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(b, from)
            ContentUris.appendId(b, to)
            val cols = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.ALL_DAY
            )
            ctx.contentResolver.query(
                b.build(), cols, null, null, CalendarContract.Instances.BEGIN + " ASC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val allDay = c.getInt(3) == 1
                    var begin = c.getLong(2)
                    if (allDay) begin -= TimeZone.getDefault().getOffset(begin)
                    out.add(Ev(c.getLong(0), c.getString(1) ?: "Sin título", begin, allDay))
                }
            }
        } catch (e: Exception) {
        }
        return out.sortedBy { it.start }
    }

    fun startOfDay(ms: Long): Long {
        val c = Calendar.getInstance()
        c.timeInMillis = ms
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .trim()

    fun hm(ms: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ms))

    private fun sameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    fun dayText(ms: Long): String {
        val a = Calendar.getInstance()
        a.timeInMillis = ms
        val t = Calendar.getInstance()
        if (sameDay(a, t)) return "hoy"
        t.add(Calendar.DAY_OF_YEAR, 1)
        if (sameDay(a, t)) return "mañana"
        return SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "CL")).format(Date(ms))
    }

    fun evLine(e: Ev): String =
        if (e.allDay) "${e.title}, ${dayText(e.start)}, todo el día"
        else "${e.title}, ${dayText(e.start)} a las ${hm(e.start)}"

    fun briefing(ctx: Context, name: String): String {
        val now = System.currentTimeMillis()
        val sod = startOfDay(now)
        val list = events(ctx, sod, sod + 86400000L - 1).filter { it.start >= sod }
        val fecha = SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "CL")).format(Date(now))
        val saludo = if (name.isBlank()) "Buenos días." else "Buenos días $name."
        if (!hasCalendar(ctx)) return "$saludo Hoy es $fecha. No tengo permiso para leer tu calendario."
        if (list.isEmpty()) return "$saludo Hoy es $fecha. No tienes eventos hoy."
        val partes = list.joinToString("; ") {
            if (it.allDay) it.title + " todo el día" else it.title + " a las " + hm(it.start)
        }
        val n = list.size
        return "$saludo Hoy es $fecha. Tienes $n " + (if (n == 1) "evento" else "eventos") + ": $partes."
    }

    /** Publica un mensaje en Discord con un webhook. Devuelve null si salió bien, o el motivo del error. */
    fun discord(hook: String, text: String): String? {
        if (hook.isBlank()) return "Falta el webhook de Discord en Ajustes."
        return try {
            val c = URL(hook).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            val body = JSONObject().put("content", text.take(1900)).put("username", "Jarvis").toString()
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = c.responseCode
            c.disconnect()
            if (code in 200..299) null else "Discord respondió $code. Revisa el webhook."
        } catch (e: Exception) {
            "No pude conectar con Discord. Revisa tu internet y el webhook."
        }
    }

    /** Entiende "mañana a las 5 de la tarde", "el lunes a las 9", "hoy a las 18:30". */
    fun parseWhen(raw: String): Long? {
        val n = norm(raw)
        val nd = n.replace("de la manana", "")
        val cal = Calendar.getInstance()
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        var day = -1
        if (Regex("\\bhoy\\b").containsMatchIn(nd)) day = 0
        else if (nd.contains("pasado manana")) day = 2
        else if (Regex("\\bmanana\\b").containsMatchIn(nd)) day = 1
        val names = listOf("domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado")
        val today = cal.get(Calendar.DAY_OF_WEEK) - 1
        for (i in names.indices) {
            if (Regex("\\b" + names[i] + "\\b").containsMatchIn(nd)) {
                var d = (i - today + 7) % 7
                if (d == 0) d = 7
                day = d
            }
        }
        val m = Regex("(?:a las?|a la)\\s*(\\d{1,2})(?::(\\d{2}))?\\s*(am|pm|de la manana|de la tarde|de la noche)?").find(n)
        if (day == -1 && m == null) return null
        var h = 9
        var mi = 0
        if (m != null) {
            h = m.groupValues[1].toInt()
            mi = m.groupValues[2].ifEmpty { "0" }.toInt()
            val suf = m.groupValues[3]
            if ((suf == "pm" || suf.contains("tarde") || suf.contains("noche")) && h < 12) h += 12
            else if ((suf == "am" || suf.contains("manana")) && h == 12) h = 0
            else if (suf.isEmpty() && h < 8) h += 12
        }
        val hadDay = day != -1
        if (day == -1) day = 0
        cal.add(Calendar.DAY_OF_YEAR, day)
        cal.set(Calendar.HOUR_OF_DAY, h)
        cal.set(Calendar.MINUTE, mi)
        if (!hadDay && cal.timeInMillis < System.currentTimeMillis()) cal.add(Calendar.DAY_OF_YEAR, 1)
        return cal.timeInMillis
    }

    fun cleanTitle(t: String): String {
        var s = t
        s = Regex(
            "\\b(hoy|ma[nñ]ana|pasado ma[nñ]ana|lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo)\\b",
            RegexOption.IGNORE_CASE
        ).replace(s, "")
        s = Regex(
            "\\b(a las?|a la)\\s*\\d{1,2}([:.]\\d{2})?\\s*(am|pm|hrs?|de la ma[nñ]ana|de la tarde|de la noche)?",
            RegexOption.IGNORE_CASE
        ).replace(s, "")
        s = s.replace(Regex("\\s{2,}"), " ").trim()
        return s.replaceFirstChar { it.uppercase() }
    }
}
