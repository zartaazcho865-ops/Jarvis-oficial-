package com.jarvis.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private var tts: TextToSpeech? = null
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private var logView: TextView? = null
    private var logScroll: ScrollView? = null
    private var statusView: TextView? = null
    private var nextView: TextView? = null
    private var orb: TextView? = null
    private val logBuf = StringBuilder()

    private val BG = Color.parseColor("#050B14")
    private val PANEL = Color.parseColor("#0B1626")
    private val LINE = Color.parseColor("#17304D")
    private val FG = Color.parseColor("#D6ECFF")
    private val DIM = Color.parseColor("#6F8AA6")
    private val ACC = Color.parseColor("#27D3FF")
    private val ACC2 = Color.parseColor("#FF9F1C")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        window.statusBarColor = BG
        window.navigationBarColor = BG
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) tts?.language = Locale("es", "CL")
        }
        askPermissions()
        showHome()
        if (prefs.serviceOn) startSvc()

        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val sal = if (h < 6) "Buenas noches" else if (h < 13) "Buenos días" else if (h < 20) "Buenas tardes" else "Buenas noches"
        val nombre = if (prefs.name.isBlank()) "" else ", ${prefs.name}"
        add("Jarvis: $sal$nombre. Toca el círculo para hablar o escribe una orden.")
    }

    override fun onResume() {
        super.onResume()
        refreshNext()
    }

    override fun onDestroy() {
        tts?.shutdown()
        recognizer?.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        refreshNext()
    }

    // ---------- permisos y servicio ----------

    private fun askPermissions() {
        val need = mutableListOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.READ_CALENDAR)
        if (Build.VERSION.SDK_INT >= 33) need.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    private fun startSvc() {
        try {
            startForegroundService(Intent(this, JarvisService::class.java))
        } catch (e: Exception) {
        }
    }

    // ---------- helpers de interfaz ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun round(color: Int, r: Int, stroke: Int = 0): GradientDrawable {
        val g = GradientDrawable()
        g.setColor(color)
        g.cornerRadius = dp(r).toFloat()
        if (stroke != 0) g.setStroke(dp(1), stroke)
        return g
    }

    private fun tv(text: String, size: Float = 16f, color: Int = FG, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = text
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun btn(text: String, ghost: Boolean = false, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        if (ghost) {
            b.setTextColor(FG)
            b.background = round(PANEL, 10, LINE)
        } else {
            b.setTextColor(Color.parseColor("#03212B"))
            b.background = round(ACC, 10)
        }
        b.setOnClickListener { onClick() }
        return b
    }

    private fun input(hint: String, value: String): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setText(value)
        e.setTextColor(FG)
        e.setHintTextColor(DIM)
        e.setSingleLine(true)
        e.background = round(PANEL, 8, LINE)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        return e
    }

    private fun lp(w: Int, h: Int, weight: Float = 0f, top: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h, weight)
        p.topMargin = dp(top)
        return p
    }

    // ---------- pantalla principal ----------

    private fun showHome() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(18), dp(36), dp(18), dp(12))

        val title = tv("J.A.R.V.I.S", 15f, ACC, true)
        title.letterSpacing = 0.35f
        root.addView(title)

        val o = TextView(this)
        o.text = "◉"
        o.textSize = 64f
        o.setTextColor(ACC)
        o.gravity = Gravity.CENTER
        val oval = GradientDrawable()
        oval.shape = GradientDrawable.OVAL
        oval.setColor(PANEL)
        oval.setStroke(dp(3), ACC)
        o.background = oval
        o.setOnClickListener { listen() }
        val olp = LinearLayout.LayoutParams(dp(170), dp(170))
        olp.gravity = Gravity.CENTER_HORIZONTAL
        olp.topMargin = dp(14)
        root.addView(o, olp)
        orb = o

        val st = tv("Toca el círculo para hablar", 14f, DIM)
        st.gravity = Gravity.CENTER
        root.addView(st, lp(MATCH, WRAP, 0f, 8))
        statusView = st

        val nx = tv("Próximo evento: …", 16f, FG, true)
        nx.setPadding(dp(12), dp(10), dp(12), dp(10))
        nx.background = round(PANEL, 8, LINE)
        root.addView(nx, lp(MATCH, WRAP, 0f, 12))
        nextView = nx

        val lv = tv("", 16f, FG)
        lv.text = logBuf.toString()
        lv.setPadding(0, dp(8), 0, dp(8))
        val sc = ScrollView(this)
        sc.addView(lv)
        root.addView(sc, lp(MATCH, 0, 1f, 8))
        logView = lv
        logScroll = sc

        val quick = LinearLayout(this)
        quick.orientation = LinearLayout.HORIZONTAL
        val b1 = btn("Agenda", true) { run("qué tengo hoy") }
        val b2 = btn("Resumen", true) { run("resumen del día") }
        val b3 = btn("Ajustes", true) { showSettings() }
        quick.addView(b1, lp(0, WRAP, 1f))
        quick.addView(b2, lp(0, WRAP, 1f))
        quick.addView(b3, lp(0, WRAP, 1f))
        root.addView(quick, lp(MATCH, WRAP, 0f, 4))

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val et = input("Escribe una orden…", "")
        et.imeOptions = EditorInfo.IME_ACTION_SEND
        val submit = {
            val t = et.text.toString().trim()
            et.setText("")
            if (t.isNotEmpty()) run(t)
        }
        et.setOnEditorActionListener { _, id, _ ->
            if (id == EditorInfo.IME_ACTION_SEND) {
                submit()
                true
            } else false
        }
        row.addView(et, lp(0, WRAP, 1f))
        row.addView(btn("OK") { submit() }, lp(WRAP, WRAP))
        root.addView(row, lp(MATCH, WRAP, 0f, 6))

        setContentView(root)
        refreshNext()
    }

    private fun add(line: String) {
        logBuf.append(line).append("\n\n")
        logView?.text = logBuf.toString()
        logScroll?.post { logScroll?.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun say(text: String) {
        add("Jarvis: $text")
        if (prefs.voice) {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
        }
    }

    private fun refreshNext() {
        Thread {
            val now = System.currentTimeMillis()
            val e = Jarvis.events(this, now, now + 30L * 86400000L)
                .firstOrNull { it.allDay || it.start >= now - 60000L }
            val txt = when {
                !Jarvis.hasCalendar(this) -> "Sin permiso de calendario"
                e == null -> "Nada agendado"
                else -> "Próximo: " + Jarvis.evLine(e)
            }
            runOnUiThread { nextView?.text = txt }
        }.start()
    }

    // ---------- voz ----------

    private fun listen() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            say("Este celular no tiene reconocimiento de voz disponible. Escribe la orden.")
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 2)
            return
        }
        if (listening) {
            recognizer?.stopListening()
            return
        }
        tts?.stop()
        if (recognizer == null) {
            val r = SpeechRecognizer.createSpeechRecognizer(this)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    statusView?.text = "Escuchando…"
                    orb?.setTextColor(ACC2)
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    listening = false
                    statusView?.text = "Toca el círculo para hablar"
                    orb?.setTextColor(ACC)
                }
                override fun onResults(results: Bundle?) {
                    listening = false
                    statusView?.text = "Toca el círculo para hablar"
                    orb?.setTextColor(ACC)
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!list.isNullOrEmpty()) run(list[0])
                }
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            recognizer = r
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
        recognizer?.startListening(i)
    }

    // ---------- órdenes ----------

    private fun run(raw: String) {
        add("Tú: $raw")
        val n = Jarvis.norm(raw).replace(Regex("^(oye |hey |ok )?(jarvis|asistente)[, ]*"), "")

        val dis = Regex(
            "^(?:oye |hey )?(?:jarvis[, ]*)?(?:manda|m[aá]ndale|env[ií]a|env[ií]ale|publica|escribe|dile)\\s+(?:un mensaje\\s+)?(?:a |en |por )?discord\\s*(?:que|:)?\\s*(.+)$",
            RegexOption.IGNORE_CASE
        ).find(raw.trim())
        if (dis != null) {
            sendDiscord(dis.groupValues[1])
            return
        }

        when {
            Regex("hora (es|son)|dime la hora").containsMatchIn(n) ->
                say("Son las ${Jarvis.hm(System.currentTimeMillis())}.")

            Regex("(dia|fecha) (es|estamos)|fecha de hoy").containsMatchIn(n) ->
                say("Hoy es " + Jarvis.dayText(System.currentTimeMillis()).let {
                    java.text.SimpleDateFormat("EEEE d 'de' MMMM", Locale("es", "CL")).format(java.util.Date())
                } + ".")

            Regex("resumen|briefing|como viene (el|mi) dia|buenos dias").containsMatchIn(n) -> {
                Thread {
                    val b = Jarvis.briefing(this, prefs.name)
                    runOnUiThread { say(b) }
                }.start()
            }

            Regex("^(agrega|agregar|anota|crea|crear|agenda|agendame|recuerdame|programa)\\b").containsMatchIn(n) ->
                addEvent(raw)

            Regex("(que|cual).*(tengo|agenda|sigue|proximo)|mi agenda|proximos eventos|mis eventos|que hay (hoy|manana)").containsMatchIn(n) ->
                agenda(n)

            Regex("ajustes|configuracion|configurar").containsMatchIn(n) -> {
                say("Aquí están tus ajustes.")
                showSettings()
            }

            Regex("^(ayuda|que puedes hacer|comandos)").containsMatchIn(n) ->
                say("Puedes decirme: qué hora es, qué tengo hoy, agrega reunión mañana a las 5, manda a Discord hola, o resumen del día.")

            n.contains("gracias") -> say("Para eso estoy.")

            else -> say("No entendí esa orden. Di ayuda para ver lo que sé hacer.")
        }
    }

    private fun sendDiscord(text: String) {
        Thread {
            val err = Jarvis.discord(prefs.hook, text)
            runOnUiThread { say(err ?: "Listo, enviado a Discord.") }
        }.start()
    }

    private fun agenda(n: String) {
        if (!Jarvis.hasCalendar(this)) {
            say("Necesito permiso para leer tu calendario. Actívalo en los permisos de la app.")
            return
        }
        Thread {
            val now = System.currentTimeMillis()
            val nd = n.replace("de la manana", "")
            val sod = Jarvis.startOfDay(now)
            val list: List<Ev> = when {
                nd.contains("manana") -> Jarvis.events(this, sod + 86400000L, sod + 2 * 86400000L - 1)
                nd.contains("hoy") -> Jarvis.events(this, now, sod + 86400000L - 1)
                else -> Jarvis.events(this, now, now + 30L * 86400000L).take(3)
            }
            val txt = if (list.isEmpty()) "No tienes eventos en ese periodo."
            else list.joinToString(". ") { Jarvis.evLine(it) } + "."
            runOnUiThread { say(txt) }
        }.start()
    }

    private fun addEvent(raw: String) {
        val ms = Jarvis.parseWhen(raw)
        if (ms == null) {
            say("Dime también cuándo, por ejemplo: agrega reunión mañana a las 5 de la tarde.")
            return
        }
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
        try {
            startActivity(i)
            say("Abrí tu calendario con $title, ${Jarvis.dayText(ms)} a las ${Jarvis.hm(ms)}. Solo toca guardar.")
        } catch (e: Exception) {
            say("No encontré una app de calendario en el celular.")
        }
    }

    // ---------- ajustes ----------

    private fun showSettings() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(18), dp(36), dp(18), dp(24))

        root.addView(tv("AJUSTES", 15f, ACC, true))

        fun label(t: String) = root.addView(tv(t, 13f, DIM), lp(MATCH, WRAP, 0f, 14))

        label("Tu nombre")
        val fName = input("Cómo te llama Jarvis", prefs.name)
        root.addView(fName, lp(MATCH, WRAP, 0f, 4))

        label("Webhook de Discord (Canal → Editar → Integraciones → Webhooks)")
        val fHook = input("https://discord.com/api/webhooks/…", prefs.hook)
        fHook.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        root.addView(fHook, lp(MATCH, WRAP, 0f, 4))

        label("Avisar antes de cada evento (minutos)")
        val fRem = input("10", prefs.remMin.toString())
        fRem.inputType = InputType.TYPE_CLASS_NUMBER
        root.addView(fRem, lp(MATCH, WRAP, 0f, 4))

        label("Hora del resumen diario (HH:MM)")
        val fBrief = input("08:00", "%02d:%02d".format(prefs.briefHour, prefs.briefMin))
        root.addView(fBrief, lp(MATCH, WRAP, 0f, 4))

        fun sw(text: String, on: Boolean): Switch {
            val s = Switch(this)
            s.text = text
            s.isChecked = on
            s.setTextColor(FG)
            root.addView(s, lp(MATCH, WRAP, 0f, 10))
            return s
        }
        val sVoice = sw("Jarvis habla en voz alta", prefs.voice)
        val sRemD = sw("Copiar avisos a Discord", prefs.remDiscord)
        val sBrief = sw("Resumen diario activado", prefs.briefOn)
        val sSvc = sw("Activo en segundo plano y al prender el celular", prefs.serviceOn)

        val save = btn("Guardar") {
            prefs.name = fName.text.toString().trim()
            prefs.hook = fHook.text.toString().trim()
            prefs.remMin = fRem.text.toString().toIntOrNull()?.coerceIn(0, 240) ?: 10
            val parts = fBrief.text.toString().trim().split(":")
            prefs.briefHour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
            prefs.briefMin = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            prefs.voice = sVoice.isChecked
            prefs.remDiscord = sRemD.isChecked
            prefs.briefOn = sBrief.isChecked
            prefs.serviceOn = sSvc.isChecked
            if (prefs.serviceOn) startSvc() else stopService(Intent(this, JarvisService::class.java))
            Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show()
            showHome()
        }
        root.addView(save, lp(MATCH, WRAP, 0f, 18))

        val test = btn("Probar Discord", true) {
            val hook = fHook.text.toString().trim()
            Thread {
                val err = Jarvis.discord(hook, "Prueba de conexión de Jarvis ✔")
                runOnUiThread {
                    Toast.makeText(this, err ?: "Enviado, revisa tu canal", Toast.LENGTH_LONG).show()
                }
            }.start()
        }
        root.addView(test, lp(MATCH, WRAP, 0f, 8))

        val battery = btn("Quitar límite de batería (recomendado)", true) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (e: Exception) {
            }
        }
        root.addView(battery, lp(MATCH, WRAP, 0f, 8))

        root.addView(btn("Volver", true) { showHome() }, lp(MATCH, WRAP, 0f, 8))

        root.addView(
            tv("Todo se guarda solo en este celular. El webhook de Discord es como una contraseña: no lo compartas.", 13f, DIM),
            lp(MATCH, WRAP, 0f, 16)
        )

        val sc = ScrollView(this)
        sc.setBackgroundColor(BG)
        sc.addView(root)
        setContentView(sc)
    }
}
