package com.jarvis.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.provider.ContactsContract
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Todas las órdenes de Jarvis. Se usan igual desde la pantalla y desde la voz «Jarvis». */
object Commands {

    private var torchOn = false

    // ---------- palabra de activación ----------

    private val WAKE_SET = setOf(
        "jarvis", "yarvis", "jarbis", "yarbis", "harvis", "charvis", "garvis", "darvis",
        "jarvi", "yarvi", "jarviz", "yarviz", "jarvin", "jervis", "yervis", "gervis"
    )

    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[b.length]
    }

    private fun isWakeToken(tok: String): Boolean {
        val w = Jarvis.norm(tok).replace(Regex("[^a-z]"), "")
        if (w.length !in 4..9) return false
        if (w in WAKE_SET) return true
        if (w.length in 5..8 && lev(w, "jarvis") <= 1) return true
        return w.length in 5..7 && lev(w, "jarvis") <= 2 && w[0] in "jyhgcd"
    }

    fun hasWake(text: String): Boolean = text.trim().split(Regex("\\s+")).any { isWakeToken(it) }

    /** Separa el nombre de la orden: devuelve (¿dijo Jarvis?, orden sin el nombre). */
    fun splitWake(text: String): Pair<Boolean, String> {
        val toks = text.trim().split(Regex("\\s+"))
        val idx = toks.indexOfFirst { isWakeToken(it) }
        if (idx < 0) return false to text.trim()
        val rest = (toks.take(idx) + toks.drop(idx + 1)).joinToString(" ")
            .trim(' ', ',', '.', '!', '¡', '¿', '?')
        return true to rest
    }

    // ---------- confirmaciones (apagar el celular, etc.) ----------

    @Volatile
    private var pending: (() -> String)? = null

    @Volatile
    private var pendingAt = 0L

    fun ask(question: String, action: () -> String): String {
        pending = action
        pendingAt = System.currentTimeMillis()
        return question
    }

    fun awaitingAnswer(): Boolean = pending != null && System.currentTimeMillis() - pendingAt < 20000

    // ---------- textos ----------

    private const val HELP =
        "Puedes pedirme: buscar en Google, qué es o quién es algo, el clima, abrir una app, " +
            "poner alarmas y temporizadores, llamar o mandar WhatsApp, rutas en el mapa, música en YouTube, " +
            "encender o apagar el Wi-Fi, el Bluetooth o los datos, el brillo, la linterna, el volumen, " +
            "bloquear o apagar el celular, capturas de pantalla, tu agenda y mensajes a Discord."

    private val JOKES = listOf(
        "¿Qué le dice un jaguar a otro? Jaguar you.",
        "¿Por qué los pájaros vuelan al sur? Porque caminando se demoran mucho.",
        "¿Qué hace una abeja en el gimnasio? Zumba.",
        "¿Cómo se despiden los químicos? Ácido un placer.",
        "¿Qué le dice un techo a otro techo? Techo de menos."
    )

    private val VERBS = mapOf(
        "busques" to "busca", "buscar" to "busca", "abras" to "abre", "abrir" to "abre",
        "pongas" to "pon", "poner" to "pon", "enciendas" to "enciende", "encender" to "enciende",
        "prendas" to "prende", "prender" to "prende", "apagues" to "apaga", "apagar" to "apaga",
        "llames" to "llama", "llamar" to "llama", "mandes" to "manda", "mandar" to "manda",
        "envies" to "envia", "enviar" to "envia", "actives" to "activa", "activar" to "activa",
        "desactives" to "desactiva", "desactivar" to "desactiva", "bloquees" to "bloquea",
        "bloquear" to "bloquea", "subas" to "sube", "subir" to "sube", "bajes" to "baja",
        "bajar" to "baja", "reinicies" to "reinicia", "reiniciar" to "reinicia",
        "googlees" to "googlea", "investigues" to "investiga", "agregues" to "agrega",
        "agregar" to "agrega", "crear" to "crea", "anotes" to "anota", "tomes" to "toma",
        "tomar" to "toma", "quites" to "quita", "silencies" to "silencia", "silenciar" to "silencia",
        "reproduzcas" to "reproduce", "reproducir" to "reproduce", "calcules" to "calcula",
        "calcular" to "calcula", "traducir" to "traduce", "traduzcas" to "traduce"
    )

    private val FILLER = Regex(
        "(?i)^(?:(?:oye|hey|ok|okey|hola|mira|a ver|no s[eé]|nose|bueno|entonces|porfa|por favor|" +
            "puedes|podr[ií]as?|me puedes|me podr[ií]as|me haces el favor de|quiero que(?: me)?|" +
            "necesito que(?: me)?|quisiera que(?: me)?|jarvis)[ ,]+)+"
    )

    private val QUESTION_LEAD = Regex(
        "^(?:quiero saber|necesito saber|me gustaria saber|me puedes decir|dime)\\s+(?=(?:que|quien|como|cuando|donde|cuanto|por que|cual)\\b)"
    )

    // ---------- utilidades ----------

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun open(ctx: Context, i: Intent): Boolean {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            true
        } catch (e: Exception) {
            false
        }
    }

    private fun view(ctx: Context, url: String): Boolean =
        open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    private fun google(ctx: Context, q: String): Boolean =
        view(ctx, "https://www.google.com/search?q=" + enc(q))

    private fun httpGet(url: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "Jarvis/3.0 (asistente android)")
        return try {
            c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }

    /** Quita el nombre, muletillas y deja el verbo en forma de orden ("abrir" -> "abre"). */
    private fun clean(raw: String): String {
        var q = splitWake(raw).second
        q = q.replace(FILLER, "").replace(Regex("(?i)\\s*por favor\\s*$"), "").trim().trim(',', '.', '!', ' ')
        val sp = q.indexOf(' ')
        val first = if (sp < 0) q else q.substring(0, sp)
        VERBS[Jarvis.norm(first)]?.let { q = it + (if (sp < 0) "" else q.substring(sp)) }
        return q
    }

    // ---------- entrada principal ----------

    fun handle(ctx: Context, raw: String, prefs: Prefs): String {
        val q = clean(raw)
        if (q.isEmpty()) return "Dime."
        var n = Jarvis.norm(q).replace(QUESTION_LEAD, "")

        // respuesta a una confirmación pendiente
        val p = pending
        if (p != null) {
            val fresh = System.currentTimeMillis() - pendingAt < 20000
            pending = null
            if (fresh) {
                if (Regex("^(si|claro|confirmo|dale|hazlo|adelante|ok|okey|de una|por supuesto)\\b").containsMatchIn(n)) return p()
                if (Regex("^(no|cancela|cancelar|olvidalo|mejor no|para)\\b").containsMatchIn(n)) return "Cancelado."
            }
        }

        // cortesía e identidad
        if (Regex("^(gracias|muchas gracias)").containsMatchIn(n)) return "Para eso estoy."
        if (Regex("quien eres|como te llamas").containsMatchIn(n)) return "Soy Jarvis, tu asistente."
        if (Regex("^(ayuda|que puedes hacer|comandos)").containsMatchIn(n)) return HELP
        if (Regex("chiste|hazme reir|algo gracioso").containsMatchIn(n)) return JOKES.random()

        // hora y fecha
        if (Regex("hora (es|son)|dime la hora|que hora").containsMatchIn(n))
            return "Son las ${Jarvis.hm(System.currentTimeMillis())}."
        if (Regex("(dia|fecha) (es|estamos)|fecha de hoy|que dia es").containsMatchIn(n))
            return "Hoy es " + SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "CL")).format(Date()) + "."

        // teléfono
        if (Regex("bateria|cuanta carga").containsMatchIn(n)) return battery(ctx)
        if (Regex("linterna|\\bflash\\b").containsMatchIn(n)) return torch(ctx, n)
        if (Regex("volumen|silenciar|silencio").containsMatchIn(n)) return volume(ctx, n)
        PhoneControl.handle(ctx, n)?.let { return it }

        // alarmas y temporizadores (antes que agendar eventos)
        if (Regex("temporizador|\\btimer\\b|cronometro").containsMatchIn(n) ||
            Regex("(avisame|recuerdame) en \\d+").containsMatchIn(n)
        ) return timer(ctx, n)
        if (Regex("alarma|despiertame").containsMatchIn(n)) return alarm(ctx, n)

        // agenda
        if (Regex("resumen|briefing|como viene (el|mi) dia|buenos dias").containsMatchIn(n))
            return Jarvis.briefing(ctx, prefs.name)
        if (Regex("(que|cual).*(tengo|agenda)|mi agenda|proximos eventos|mis eventos|que hay (hoy|manana)").containsMatchIn(n))
            return agenda(ctx, n)
        if (Regex("^(agrega|anota|crea|agenda|agendame|recuerdame|programa)\\b").containsMatchIn(n))
            return addEvent(ctx, q)

        // Discord
        Regex(
            "(?i)(?:manda|m[aá]ndale|env[ií]a|env[ií]ale|publica|escribe|dile)\\s+(?:un mensaje\\s+)?(?:a |en |por )?discord\\s*(?:que|:)?\\s*(.+)"
        ).find(q)?.let {
            return Jarvis.discord(prefs.hook, it.groupValues[1]) ?: "Listo, enviado a Discord."
        }

        // WhatsApp
        Regex(
            "(?i)(?:manda|m[aá]ndale|env[ií]a|env[ií]ale|escr[ií]bele|dile)\\s+(?:un\\s+)?(?:whatsapp|wasap|wsp|mensaje)?\\s*(?:a|al)?\\s*([\\p{L}0-9 ]+?)\\s+(?:que|diciendo)\\s+(.+)"
        ).find(q)?.let { return whatsapp(ctx, it.groupValues[1].trim(), it.groupValues[2].trim()) }

        // llamadas
        Regex("^(?:llama|llamale|marca|telefonea)\\s+(?:a|al|a la)?\\s*(.+)").find(n)?.let {
            return call(ctx, it.groupValues[1].trim())
        }

        // mapas
        Regex("(?:como llego a|llevame a|llevame hasta|navega a|navegar a|ruta a|ruta hacia|direcciones a)\\s+(.+)").find(n)?.let {
            val ok = view(ctx, "google.navigation:q=" + enc(it.groupValues[1]))
            return if (ok) "Abro la ruta a ${it.groupValues[1]}." else "No pude abrir el mapa."
        }
        if (Regex("donde (hay|queda|esta)|que hay cerca|cerca de mi|mas cercan[oa]").containsMatchIn(n)) {
            val ok = view(ctx, "geo:0,0?q=" + enc(q))
            return if (ok) "Busco en el mapa." else "No pude abrir el mapa."
        }

        // traducción
        Regex("^(?:traduce|traduceme)\\s+(.+?)\\s+(?:al|en|a)\\s+(ingles|frances|portugues|aleman|italiano|japones|chino|espanol)$")
            .find(n)?.let {
                val code = mapOf(
                    "ingles" to "en", "frances" to "fr", "portugues" to "pt", "aleman" to "de",
                    "italiano" to "it", "japones" to "ja", "chino" to "zh-CN", "espanol" to "es"
                )[it.groupValues[2]] ?: "en"
                view(ctx, "https://translate.google.com/?sl=auto&tl=$code&op=translate&text=" + enc(it.groupValues[1]))
                return "Abro el traductor."
            }

        // YouTube y música
        if (n.contains("youtube") && Regex("^(busca|buscame|pon|ponme|reproduce|toca|muestrame)\\b").containsMatchIn(n)) {
            val term = n.replace(Regex("^(busca|buscame|pon|ponme|reproduce|toca|muestrame)\\s+"), "")
                .replace(Regex("\\s*(en|de) youtube\\s*"), " ").replace("youtube", "").trim()
            if (term.isNotEmpty()) {
                val ok = view(ctx, "https://www.youtube.com/results?search_query=" + enc(term))
                return if (ok) "Busco $term en YouTube." else "No pude abrir YouTube."
            }
        }
        if (n.contains("spotify") && Regex("^(busca|buscame|pon|ponme|reproduce|toca)\\b").containsMatchIn(n)) {
            val term = n.replace(Regex("^(busca|buscame|pon|ponme|reproduce|toca)\\s+"), "")
                .replace(Regex("\\s*(en|de) spotify\\s*"), " ").replace("spotify", "").trim()
            if (term.isNotEmpty()) {
                val ok = view(ctx, "spotify:search:" + enc(term)) ||
                    view(ctx, "https://open.spotify.com/search/" + enc(term))
                return if (ok) "Busco $term en Spotify." else "No pude abrir Spotify."
            }
        }
        Regex("^(?:pon|ponme|reproduce|toca)\\s+(?:musica de\\s+|la cancion\\s+|el video de\\s+)?(.+)").find(n)?.let {
            val ok = view(ctx, "https://www.youtube.com/results?search_query=" + enc(it.groupValues[1]))
            return if (ok) "Pongo ${it.groupValues[1]} en YouTube." else "No pude abrir YouTube."
        }

        // calculadora
        Regex("^(?:cuanto es|cuanto son|calcula|calculame)\\s+(.+)").find(n)?.let {
            val r = calc(it.groupValues[1]) ?: return "No pude calcular eso."
            return "El resultado es $r."
        }

        // clima y noticias
        if (Regex("\\b(clima|temperatura|va a llover|que tiempo|tiempo hace)\\b").containsMatchIn(n)) {
            val place = Regex("\\ben ([a-z ]+)$").find(n)?.groupValues?.get(1)?.trim().orEmpty()
            google(ctx, "clima $place".trim())
            return "Abro el clima en Google."
        }
        if (Regex("\\bnoticias\\b").containsMatchIn(n)) {
            view(ctx, "https://news.google.com/?hl=es-419&gl=CL&ceid=CL:es-419")
            return "Abro las noticias."
        }

        // imágenes y búsqueda en Google
        Regex("^(?:busca|buscame|muestrame)\\s+(?:en google\\s+)?(?:imagenes|fotos)\\s+de\\s+(.+)").find(n)?.let {
            view(ctx, "https://www.google.com/search?tbm=isch&q=" + enc(it.groupValues[1]))
            return "Busco imágenes de ${it.groupValues[1]}."
        }
        searchTerm(n)?.let { term ->
            google(ctx, term)
            return "Busco $term en Google."
        }

        // preguntas con respuesta hablada (Wikipedia)
        val topic = Regex("^(?:que|quien) (?:es|son|fue|fueron|era|eran)\\s+(.+)").find(n)?.groupValues?.get(1)
            ?: Regex("^(?:que significa|que quiere decir|cuentame (?:de|sobre|acerca de)|hablame (?:de|sobre)|dime algo (?:de|sobre))\\s+(.+)")
                .find(n)?.groupValues?.get(1)
        if (topic != null) {
            val a = wiki(topic.removePrefix("el ").removePrefix("la ").removePrefix("los ").removePrefix("las ").trim())
            if (a != null) return a
            google(ctx, n)
            return "No encontré un resumen. Te muestro los resultados en Google."
        }

        // abrir apps
        Regex("^(?:abre|abri|inicia|lanza|ejecuta|entra a|ve a)\\s+(?:la app de |la aplicacion de |la aplicacion |la app |el |la )?(.+)").find(n)?.let {
            return openApp(ctx, it.groupValues[1].trim())
        }

        // si no entendí, lo busco en Google
        google(ctx, n)
        return "No estoy seguro de eso. Lo busco en Google."
    }

    /** "busca en Google qué es X", "busca X en internet", "googlea X"... */
    private fun searchTerm(n: String): String? {
        var m = Regex(
            "^(?:busca|buscame|googlea|googleame|investiga|averigua|encuentra|encuentrame|consulta)\\s+" +
                "(?:en\\s+(?:google|internet|la web|el navegador|chrome)\\s+)?" +
                "(?:sobre\\s+|acerca de\\s+|informacion (?:de|sobre)\\s+)?(.+)$"
        ).find(n)
        if (m == null) m = Regex("^en\\s+(?:google|internet|la web)\\s+(?:busca(?:me)?\\s+)?(.+)$").find(n)
        if (m == null) m = Regex("^google\\s+(.+)$").find(n)
        return m?.groupValues?.get(1)
            ?.replace(Regex("\\s+en\\s+(google|internet|la web)\\s*$"), "")
            ?.trim()?.ifEmpty { null }
    }

    // ---------- teléfono ----------

    private fun battery(ctx: Context): String {
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return "Tienes $pct por ciento de batería" + (if (bm.isCharging) ", cargando." else ".")
    }

    private fun torch(ctx: Context, n: String): String {
        return try {
            val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return "Este celular no tiene linterna."
            val on = if (Regex("apaga|desactiva|quita").containsMatchIn(n)) false
            else if (Regex("enciende|prende|activa|pon").containsMatchIn(n)) true
            else !torchOn
            cm.setTorchMode(id, on)
            torchOn = on
            if (on) "Linterna encendida." else "Linterna apagada."
        } catch (e: Exception) {
            "No pude usar la linterna."
        }
    }

    private fun volume(ctx: Context, n: String): String {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val s = AudioManager.STREAM_MUSIC
        val max = am.getStreamMaxVolume(s)
        return when {
            Regex("maximo|al maximo|a tope").containsMatchIn(n) -> {
                am.setStreamVolume(s, max, AudioManager.FLAG_SHOW_UI); "Volumen al máximo."
            }
            Regex("silenci|mute|silencio").containsMatchIn(n) -> {
                am.setStreamVolume(s, 0, AudioManager.FLAG_SHOW_UI); "Silenciado."
            }
            Regex("sube|aumenta|mas fuerte|mas alto").containsMatchIn(n) -> {
                am.setStreamVolume(s, minOf(max, am.getStreamVolume(s) + 3), AudioManager.FLAG_SHOW_UI); "Subí el volumen."
            }
            Regex("baja|disminuye|mas bajo|reduce").containsMatchIn(n) -> {
                am.setStreamVolume(s, maxOf(0, am.getStreamVolume(s) - 3), AudioManager.FLAG_SHOW_UI); "Bajé el volumen."
            }
            else -> "Dime si quieres subir, bajar o silenciar el volumen."
        }
    }

    private fun alarm(ctx: Context, n: String): String {
        val m = Regex(
            "(?:a las?|para las?|a la)\\s*(\\d{1,2})(?::|\\.)?(\\d{2})?\\s*(am|pm|de la manana|de la tarde|de la noche)?"
        ).find(n) ?: return "¿A qué hora? Por ejemplo: pon una alarma a las 7 de la mañana."
        var h = m.groupValues[1].toInt()
        var mi = m.groupValues[2].ifEmpty { "0" }.toInt()
        val suf = m.groupValues[3]
        val after = n.substring(m.range.last + 1).trimStart()
        if (after.startsWith("y media")) mi = 30 else if (after.startsWith("y cuarto")) mi = 15
        if ((suf == "pm" || suf.contains("tarde") || suf.contains("noche")) && h < 12) h += 12
        else if ((suf == "am" || suf.contains("manana")) && h == 12) h = 0
        if (h > 23 || mi > 59) return "Esa hora no es válida."
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, h)
            .putExtra(AlarmClock.EXTRA_MINUTES, mi)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (open(ctx, i)) "Alarma puesta a las %02d:%02d.".format(h, mi) else "No pude poner la alarma."
    }

    private fun timer(ctx: Context, n0: String): String {
        val n = n0.replace("media hora", "30 minutos").replace(Regex("\\b(un|una)\\s+(minuto|hora|segundo)"), "1 $2")
        val m = Regex("(\\d+)\\s*(segundo|minuto|hora)s?").find(n)
            ?: return "¿De cuánto tiempo? Por ejemplo: temporizador de 5 minutos."
        val v = m.groupValues[1].toInt()
        val secs = when (m.groupValues[2]) {
            "hora" -> v * 3600
            "minuto" -> v * 60
            else -> v
        }
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
            .putExtra(AlarmClock.EXTRA_LENGTH, secs)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Jarvis")
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        return if (open(ctx, i)) "Temporizador de ${m.groupValues[1]} ${m.groupValues[2]}${if (v == 1) "" else "s"}."
        else "No pude poner el temporizador."
    }

    // ---------- agenda ----------

    private fun agenda(ctx: Context, n: String): String {
        if (!Jarvis.hasCalendar(ctx)) return "Necesito permiso para leer tu calendario."
        val now = System.currentTimeMillis()
        val nd = n.replace("de la manana", "")
        val sod = Jarvis.startOfDay(now)
        val list = when {
            nd.contains("manana") -> Jarvis.events(ctx, sod + 86400000L, sod + 2 * 86400000L - 1)
            nd.contains("hoy") -> Jarvis.events(ctx, now, sod + 86400000L - 1)
            else -> Jarvis.events(ctx, now, now + 30L * 86400000L).take(3)
        }
        return if (list.isEmpty()) "No tienes eventos en ese periodo."
        else list.joinToString(". ") { Jarvis.evLine(it) } + "."
    }

    private fun addEvent(ctx: Context, raw: String): String {
        val ms = Jarvis.parseWhen(raw)
            ?: return "Dime también cuándo, por ejemplo: agrega reunión mañana a las 5 de la tarde."
        val body = raw.replace(
            Regex("^\\S+\\s+(?:(?:un|una|el|la)\\s+)?(?:evento|recordatorio)?\\s*(?:de |para |que )?", RegexOption.IGNORE_CASE),
            ""
        )
        val title = Jarvis.cleanTitle(body).ifEmpty { "Evento" }
        val i = Intent(Intent.ACTION_INSERT)
            .setData(CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, title)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, ms)
            .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, ms + 3600000L)
        return if (open(ctx, i)) "Abrí tu calendario con $title, ${Jarvis.dayText(ms)} a las ${Jarvis.hm(ms)}. Toca guardar."
        else "No encontré una app de calendario."
    }

    // ---------- contactos, llamadas y WhatsApp ----------

    private fun findContact(ctx: Context, name: String): Pair<String, String>? {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val target = Jarvis.norm(name)
        var best: Pair<String, String>? = null
        try {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { c ->
                while (c.moveToNext()) {
                    val dn = c.getString(0) ?: continue
                    val nm = Jarvis.norm(dn)
                    if (nm == target) { best = dn to (c.getString(1) ?: ""); break }
                    if (best == null && nm.contains(target)) best = dn to (c.getString(1) ?: "")
                }
            }
        } catch (e: Exception) {
        }
        return best
    }

    private fun call(ctx: Context, who: String): String {
        val digits = who.replace(" ", "")
        if (Regex("^\\+?\\d{3,}$").matches(digits)) {
            return if (open(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(digits)))))
                "Marcando $digits. Toca el botón verde." else "No pude abrir el teléfono."
        }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "Necesito permiso para leer tus contactos. Actívalo en los permisos de la app."
        val c = findContact(ctx, who) ?: return "No encontré a $who en tus contactos."
        return if (open(ctx, Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(c.second)))))
            "Marcando a ${c.first}. Toca el botón verde." else "No pude abrir el teléfono."
    }

    private fun whatsapp(ctx: Context, who: String, msg: String): String {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED)
            return "Necesito permiso para leer tus contactos. Actívalo en los permisos de la app."
        val c = findContact(ctx, who) ?: return "No encontré a $who en tus contactos."
        var num = c.second.replace(Regex("[^0-9]"), "")
        if (num.length == 9) num = "56$num" // celular chileno sin código de país
        val ok = view(ctx, "https://wa.me/$num?text=" + enc(msg))
        return if (ok) "Abrí WhatsApp con el mensaje para ${c.first}. Toca enviar." else "No pude abrir WhatsApp."
    }

    // ---------- apps ----------

    private fun openApp(ctx: Context, name: String): String {
        val launch = AppIndex.launchIntent(ctx, name)
        if (launch == null) {
            google(ctx, name)
            return "No encontré la app $name. La busco en Google."
        }
        return if (open(ctx, launch)) "Abriendo $name." else "No pude abrir $name."
    }

    // ---------- respuestas habladas ----------

    private fun wiki(topic: String): String? {
        return try {
            val s = JSONObject(
                httpGet("https://es.wikipedia.org/w/api.php?action=query&list=search&srlimit=1&format=json&srsearch=" + enc(topic))
            )
            val title = s.getJSONObject("query").getJSONArray("search").optJSONObject(0)?.getString("title") ?: return null
            val sum = JSONObject(
                httpGet("https://es.wikipedia.org/api/rest_v1/page/summary/" + enc(title.replace(' ', '_')).replace("+", "%20"))
            )
            var ex = sum.optString("extract").replace(Regex("\\s*\\([^)]*\\)"), "").trim()
            if (ex.isEmpty()) return null
            if (ex.length > 330) {
                ex = ex.substring(0, 330)
                val cut = ex.lastIndexOf(". ")
                ex = if (cut > 80) ex.substring(0, cut + 1) else ex.trimEnd() + "…"
            }
            ex
        } catch (e: Exception) {
            null
        }
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i] == ' ') i++ }
        fun expr(): Double {
            var v = term()
            while (true) {
                ws()
                if (i < s.length && (s[i] == '+' || s[i] == '-')) {
                    val o = s[i++]
                    val r = term()
                    v = if (o == '+') v + r else v - r
                } else return v
            }
        }
        fun term(): Double {
            var v = factor()
            while (true) {
                ws()
                if (i < s.length && (s[i] == '*' || s[i] == '/')) {
                    val o = s[i++]
                    val r = factor()
                    v = if (o == '*') v * r else v / r
                } else return v
            }
        }
        fun factor(): Double {
            ws()
            if (i < s.length && s[i] == '-') { i++; return -factor() }
            if (i < s.length && s[i] == '(') {
                i++
                val v = expr()
                ws()
                if (i < s.length && s[i] == ')') i++
                return v
            }
            val st = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (st == i) throw IllegalArgumentException("número esperado")
            return s.substring(st, i).toDouble()
        }
    }

    private fun calc(expr: String): String? {
        var s = " " + Jarvis.norm(expr) + " "
        s = s.replace(" multiplicado por ", " * ").replace(" dividido por ", " / ")
            .replace(" mas ", " + ").replace(" menos ", " - ").replace(" por ", " * ")
            .replace(" x ", " * ").replace(" entre ", " / ").replace(" dividido ", " / ")
            .replace(",", ".")
        s = s.replace(Regex("[^0-9+\\-*/(). ]"), "").trim()
        return try {
            val v = P(s).expr()
            if (v.isNaN() || v.isInfinite()) null
            else if (v == Math.floor(v) && Math.abs(v) < 1e12) v.toLong().toString()
            else String.format(Locale("es", "CL"), "%.4f", v).trimEnd('0').trimEnd(',')
        } catch (e: Exception) {
            null
        }
    }
}
