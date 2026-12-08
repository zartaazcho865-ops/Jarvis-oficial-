package com.jarvis.app

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {

    private lateinit var prefs: Prefs
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    private val chat = ArrayList<Pair<Boolean, String>>() // (es del usuario, texto)

    private var screen = 0 // 0 inicio, 1 ajustes
    private var orb: OrbView? = null
    private var statusView: TextView? = null
    private var nextView: TextView? = null
    private var pill: TextView? = null
    private var chatBox: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var input: EditText? = null
    private var permBox: LinearLayout? = null

    private val BG = Color.parseColor("#050B14")
    private val PANEL = Color.parseColor("#0B1626")
    private val PANEL2 = Color.parseColor("#0F1F35")
    private val LINE = Color.parseColor("#17304D")
    private val FG = Color.parseColor("#D6ECFF")
    private val DIM = Color.parseColor("#7C93AB")
    private val ACC = Color.parseColor("#27D3FF")
    private val ACC2 = Color.parseColor("#FF9F1C")
    private val OK = Color.parseColor("#3DDC97")
    private val BAD = Color.parseColor("#FF5D6C")
    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        showHome()
        // Lo pesado se hace después de dibujar la pantalla, para que abra al instante.
        window.decorView.post {
            tts = TextToSpeech(this) { st ->
                if (st == TextToSpeech.SUCCESS) {
                    tts?.let { VoiceUtil.setup(it, prefs.speed) }
                    tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) { runOnUiThread { orb?.state = 2 } }
                        override fun onDone(utteranceId: String?) { runOnUiThread { orb?.state = 0 } }
                        override fun onError(utteranceId: String?) { runOnUiThread { orb?.state = 0 } }
                    })
                    ttsReady = true
                }
            }
            askPermissions()
            AppIndex.warm(this)
            if (prefs.serviceOn) startSvc()
            if (prefs.wakeOn) startWake()
            if (chat.isEmpty()) greet()
        }
    }

    override fun onResume() {
        super.onResume()
        if (screen == 0) {
            refreshNext()
            refreshPill()
        } else {
            fillPerms()
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        recognizer?.destroy()
        super.onDestroy()
    }

    override fun onBackPressed() {
        if (screen == 1) showHome() else super.onBackPressed()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (screen == 0) refreshNext() else fillPerms()
    }

    // ---------- permisos y servicios ----------

    private fun askPermissions() {
        val need = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_CALENDAR,
            Manifest.permission.READ_CONTACTS
        )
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

    private fun startWake() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            askPermissions()
            return
        }
        prefs.wakeOn = true
        try {
            startForegroundService(Intent(this, WakeService::class.java))
        } catch (e: Exception) {
        }
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Falta el permiso \"Mostrar sobre otras apps\" (en Ajustes)", Toast.LENGTH_LONG).show()
        }
    }

    private fun stopWake() {
        prefs.wakeOn = false
        stopService(Intent(this, WakeService::class.java))
    }

    private fun toggleWake() {
        if (prefs.wakeOn) stopWake() else startWake()
        refreshPill()
    }

    private fun wakeCmd(action: String) {
        if (!prefs.wakeOn) return
        try {
            startService(Intent(this, WakeService::class.java).setAction(action))
        } catch (e: Exception) {
        }
    }

    // ---------- ayudas de interfaz ----------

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

    private fun lp(w: Int, h: Int, weight: Float = 0f, top: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h, weight)
        p.topMargin = dp(top)
        return p
    }

    private fun primary(text: String, onClick: () -> Unit): TextView {
        val b = tv(text, 15f, Color.parseColor("#03212B"), true)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(18), dp(12), dp(18), dp(12))
        b.background = round(ACC, 12)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun ghost(text: String, onClick: () -> Unit): TextView {
        val b = tv(text, 15f, FG)
        b.gravity = Gravity.CENTER
        b.setPadding(dp(18), dp(12), dp(18), dp(12))
        b.background = round(PANEL, 12, LINE)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun field(hint: String, value: String): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setText(value)
        e.setTextColor(FG)
        e.setHintTextColor(DIM)
        e.setSingleLine(true)
        e.textSize = 16f
        e.background = round(PANEL, 10, LINE)
        e.setPadding(dp(14), dp(12), dp(14), dp(12))
        return e
    }

    // ---------- pantalla principal ----------

    private fun showHome() {
        screen = 0
        permBox = null
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(16), dp(30), dp(16), dp(10))

        // barra superior
        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        val brand = tv("JARVIS", 17f, ACC, true)
        brand.letterSpacing = 0.3f
        top.addView(brand, lp(0, WRAP, 1f))
        val pl = tv("", 12f, DIM)
        pl.setPadding(dp(12), dp(6), dp(12), dp(6))
        pl.background = round(PANEL, 99, LINE)
        pl.setOnClickListener { toggleWake() }
        top.addView(pl)
        pill = pl
        val gear = tv("Ajustes", 13f, FG)
        gear.setPadding(dp(12), dp(6), dp(12), dp(6))
        gear.background = round(PANEL, 99, LINE)
        gear.setOnClickListener { showSettings() }
        val gl = lp(WRAP, WRAP)
        gl.leftMargin = dp(8)
        top.addView(gear, gl)
        root.addView(top, lp(MATCH, WRAP))

        // círculo
        val o = OrbView(this)
        o.setOnClickListener { listen() }
        val ol = LinearLayout.LayoutParams(dp(180), dp(180))
        ol.gravity = Gravity.CENTER_HORIZONTAL
        ol.topMargin = dp(6)
        root.addView(o, ol)
        orb = o

        val st = tv("Di «Jarvis» o toca el círculo", 14f, DIM)
        st.gravity = Gravity.CENTER
        root.addView(st, lp(MATCH, WRAP, 0f, 2))
        statusView = st

        // próximo evento
        val nx = tv("", 15f, FG)
        nx.setPadding(dp(14), dp(10), dp(14), dp(10))
        nx.background = round(PANEL, 12, LINE)
        root.addView(nx, lp(MATCH, WRAP, 0f, 10))
        nextView = nx

        // sugerencias
        val hs = HorizontalScrollView(this)
        hs.isHorizontalScrollBarEnabled = false
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val chips = listOf(
            Triple("¿Qué tengo hoy?", "qué tengo hoy", true),
            Triple("Busca en Google…", "busca en Google ", false),
            Triple("Abre WhatsApp", "abre WhatsApp", true),
            Triple("Linterna", "enciende la linterna", true),
            Triple("Apaga el Wi-Fi", "apaga el wifi", true),
            Triple("Resumen del día", "resumen del día", true)
        )
        for ((label, text, send) in chips) {
            val c = tv(label, 13f, FG)
            c.setPadding(dp(14), dp(8), dp(14), dp(8))
            c.background = round(PANEL2, 99, LINE)
            c.setOnClickListener {
                if (send) run(text) else {
                    input?.setText(text)
                    input?.setSelection(text.length)
                    input?.requestFocus()
                }
            }
            val cl = lp(WRAP, WRAP)
            cl.rightMargin = dp(8)
            row.addView(c, cl)
        }
        hs.addView(row)
        root.addView(hs, lp(MATCH, WRAP, 0f, 10))

        // conversación
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        val sc = ScrollView(this)
        sc.isVerticalScrollBarEnabled = false
        sc.addView(box)
        root.addView(sc, lp(MATCH, 0, 1f, 4))
        chatBox = box
        chatScroll = sc

        // entrada
        val bar = LinearLayout(this)
        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        val et = field("Escribe una orden…", "")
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
        bar.addView(et, lp(0, WRAP, 1f))
        val send = primary("Enviar") { submit() }
        val sl = lp(WRAP, WRAP)
        sl.leftMargin = dp(8)
        bar.addView(send, sl)
        root.addView(bar, lp(MATCH, WRAP, 0f, 8))
        input = et

        setContentView(root)
        for ((u, t) in chat) addBubble(u, t, false)
        refreshPill()
        refreshNext()
    }

    private fun refreshPill() {
        val p = pill ?: return
        if (prefs.wakeOn) {
            p.text = "● Escuchando «Jarvis»"
            p.setTextColor(OK)
        } else {
            p.text = "● En pausa"
            p.setTextColor(DIM)
        }
    }

    private fun greet() {
        val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val sal = if (h < 6) "Buenas noches" else if (h < 13) "Buenos días" else if (h < 20) "Buenas tardes" else "Buenas noches"
        val nombre = if (prefs.name.isBlank()) "" else ", ${prefs.name}"
        addBubble(false, "$sal$nombre. Dime qué necesitas o toca el círculo para hablar.", true)
    }

    private fun addBubble(user: Boolean, text: String, store: Boolean) {
        if (store) chat.add(user to text)
        val box = chatBox ?: return
        val t = tv(text, 16f, FG)
        t.setPadding(dp(14), dp(10), dp(14), dp(10))
        t.background = round(
            if (user) PANEL2 else Color.parseColor("#0F2A3D"), 16,
            if (user) LINE else Color.parseColor("#1D5A73")
        )
        t.maxWidth = (resources.displayMetrics.widthPixels * 0.82).toInt()
        val p = LinearLayout.LayoutParams(WRAP, WRAP)
        p.gravity = if (user) Gravity.END else Gravity.START
        p.topMargin = dp(8)
        box.addView(t, p)
        if (chat.size > 40 && box.childCount > 40) box.removeViewAt(0)
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun say(text: String) {
        addBubble(false, text, true)
        if (prefs.voice && ttsReady) tts?.speak(text, TextToSpeech.QUEUE_FLUSH, Bundle(), "jarvis")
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
        wakeCmd(WakeService.ACTION_PAUSE)
        if (recognizer == null) {
            val r = SpeechRecognizer.createSpeechRecognizer(this)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    listening = true
                    statusView?.text = "Te escucho…"
                    orb?.state = 1
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onError(error: Int) {
                    done()
                }
                override fun onResults(results: Bundle?) {
                    done()
                    val list = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!list.isNullOrEmpty()) run(list[0])
                }
                override fun onPartialResults(partialResults: Bundle?) {
                    val l = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (!l.isNullOrEmpty()) statusView?.text = l[0]
                }
                override fun onEvent(eventType: Int, params: Bundle?) {}

                private fun done() {
                    listening = false
                    statusView?.text = "Di «Jarvis» o toca el círculo"
                    orb?.state = 0
                    wakeCmd(WakeService.ACTION_RESUME)
                }
            })
            recognizer = r
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        recognizer?.startListening(i)
    }

    // ---------- órdenes ----------

    private fun run(raw: String) {
        addBubble(true, raw, true)
        val n = Jarvis.norm(raw)
        if (Regex("\\b(ajustes|configuracion|configurar)\\b").containsMatchIn(n)) {
            say("Aquí están tus ajustes.")
            showSettings()
            return
        }
        Thread {
            val r = try {
                Commands.handle(this, raw, prefs)
            } catch (e: Exception) {
                "Algo falló con esa orden."
            }
            runOnUiThread { say(r) }
        }.start()
    }

    // ---------- ajustes ----------

    private fun showSettings() {
        screen = 1
        orb = null
        statusView = null
        nextView = null
        pill = null
        chatBox = null
        chatScroll = null
        input = null

        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(BG)
        root.setPadding(dp(16), dp(30), dp(16), dp(24))

        val head = LinearLayout(this)
        head.orientation = LinearLayout.HORIZONTAL
        head.gravity = Gravity.CENTER_VERTICAL
        val t = tv("AJUSTES", 17f, ACC, true)
        t.letterSpacing = 0.3f
        head.addView(t, lp(0, WRAP, 1f))
        head.addView(ghost("Volver") { showHome() })
        root.addView(head, lp(MATCH, WRAP))

        fun section(title: String) {
            val s = tv(title.uppercase(), 12f, DIM, true)
            s.letterSpacing = 0.15f
            root.addView(s, lp(MATCH, WRAP, 0f, 22))
        }

        fun label(text: String) = root.addView(tv(text, 13f, DIM), lp(MATCH, WRAP, 0f, 12))

        fun sw(text: String, on: Boolean): Switch {
            val s = Switch(this)
            s.text = text
            s.isChecked = on
            s.setTextColor(FG)
            s.textSize = 15f
            root.addView(s, lp(MATCH, WRAP, 0f, 12))
            return s
        }

        // permisos
        section("Permisos y control del celular")
        val pb = LinearLayout(this)
        pb.orientation = LinearLayout.VERTICAL
        pb.background = round(PANEL, 14, LINE)
        pb.setPadding(dp(14), dp(6), dp(14), dp(6))
        root.addView(pb, lp(MATCH, WRAP, 0f, 8))
        permBox = pb
        fillPerms()

        // asistente
        section("Asistente")
        label("Tu nombre")
        val fName = field("Cómo te llama Jarvis", prefs.name)
        root.addView(fName, lp(MATCH, WRAP, 0f, 4))
        label("Velocidad de la voz (0,6 lenta · 1,0 normal · 1,6 rápida)")
        val fSpeed = field("1,05", prefs.speed.toString().replace('.', ','))
        fSpeed.inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        root.addView(fSpeed, lp(MATCH, WRAP, 0f, 4))
        val sVoice = sw("Jarvis habla en voz alta", prefs.voice)
        val sWake = sw("Escuchar «Jarvis» siempre (como Siri)", prefs.wakeOn)
        val sSvc = sw("Avisos de agenda en segundo plano", prefs.serviceOn)

        // discord y avisos
        section("Discord y avisos")
        label("Webhook de Discord (Canal → Editar → Integraciones → Webhooks)")
        val fHook = field("https://discord.com/api/webhooks/…", prefs.hook)
        fHook.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        root.addView(fHook, lp(MATCH, WRAP, 0f, 4))
        label("Avisar antes de cada evento (minutos)")
        val fRem = field("10", prefs.remMin.toString())
        fRem.inputType = InputType.TYPE_CLASS_NUMBER
        root.addView(fRem, lp(MATCH, WRAP, 0f, 4))
        label("Hora del resumen diario (HH:MM)")
        val fBrief = field("08:00", "%02d:%02d".format(prefs.briefHour, prefs.briefMin))
        root.addView(fBrief, lp(MATCH, WRAP, 0f, 4))
        val sRemD = sw("Copiar avisos a Discord", prefs.remDiscord)
        val sBrief = sw("Resumen diario activado", prefs.briefOn)

        val save = primary("Guardar") {
            prefs.name = fName.text.toString().trim()
            prefs.speed = fSpeed.text.toString().replace(',', '.').toFloatOrNull()?.coerceIn(0.6f, 1.6f) ?: 1.05f
            prefs.hook = fHook.text.toString().trim()
            prefs.remMin = fRem.text.toString().toIntOrNull()?.coerceIn(0, 240) ?: 10
            val parts = fBrief.text.toString().trim().split(":")
            prefs.briefHour = parts.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 8
            prefs.briefMin = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
            prefs.voice = sVoice.isChecked
            prefs.remDiscord = sRemD.isChecked
            prefs.briefOn = sBrief.isChecked
            prefs.serviceOn = sSvc.isChecked
            tts?.let { VoiceUtil.setup(it, prefs.speed) }
            if (prefs.serviceOn) startSvc() else stopService(Intent(this, JarvisService::class.java))
            if (sWake.isChecked) startWake() else stopWake()
            Toast.makeText(this, "Guardado", Toast.LENGTH_SHORT).show()
            showHome()
        }
        root.addView(save, lp(MATCH, WRAP, 0f, 24))
        root.addView(ghost("Probar Discord") {
            val hook = fHook.text.toString().trim()
            Thread {
                val err = Jarvis.discord(hook, "Prueba de conexión de Jarvis ✔")
                runOnUiThread { Toast.makeText(this, err ?: "Enviado, revisa tu canal", Toast.LENGTH_LONG).show() }
            }.start()
        }, lp(MATCH, WRAP, 0f, 8))

        root.addView(
            tv("Todo se guarda solo en este celular. El webhook de Discord es como una contraseña: no lo compartas.", 12f, DIM),
            lp(MATCH, WRAP, 0f, 16)
        )

        val sc = ScrollView(this)
        sc.setBackgroundColor(BG)
        sc.addView(root)
        setContentView(sc)
    }

    /** Lista de permisos con su estado y un botón para activar cada uno. */
    private fun fillPerms() {
        val box = permBox ?: return
        box.removeAllViews()
        val nm = getSystemService(NotificationManager::class.java)
        fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

        data class Perm(val name: String, val why: String, val ok: Boolean, val act: () -> Unit)

        val list = mutableListOf(
            Perm("Micrófono", "Para oír tus órdenes", granted(Manifest.permission.RECORD_AUDIO)) {
                requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 3)
            },
            Perm("Calendario", "Para leer tu agenda", granted(Manifest.permission.READ_CALENDAR)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 3)
            },
            Perm("Contactos", "Para llamar y mandar WhatsApp por nombre", granted(Manifest.permission.READ_CONTACTS)) {
                requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 3)
            }
        )
        if (Build.VERSION.SDK_INT >= 33) {
            list.add(Perm("Notificaciones", "Para los avisos", granted(Manifest.permission.POST_NOTIFICATIONS)) {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 3)
            })
        }
        list.add(Perm("Mostrar sobre otras apps", "Para que Jarvis aparezca al decir su nombre", Settings.canDrawOverlays(this)) {
            open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        })
        list.add(Perm("Accesibilidad", "Para apagar el celular, bloquear, capturas, Wi-Fi y Bluetooth", JarvisAccess.enabled()) {
            open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        list.add(Perm("Cambiar el brillo", "Para subir o bajar el brillo por voz", Settings.System.canWrite(this)) {
            open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        })
        list.add(Perm("No molestar", "Para activarlo o desactivarlo por voz", nm.isNotificationPolicyAccessGranted) {
            open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        })
        list.add(Perm("Sin límite de batería", "Para que Android no apague a Jarvis", false) {
            open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        for ((i, p) in list.withIndex()) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(0, dp(10), 0, dp(10))
            val col = LinearLayout(this)
            col.orientation = LinearLayout.VERTICAL
            val title = tv((if (p.ok) "✔  " else "") + p.name, 15f, if (p.ok) OK else FG, true)
            col.addView(title)
            col.addView(tv(p.why, 12f, DIM))
            row.addView(col, lp(0, WRAP, 1f))
            if (!p.ok) {
                val b = tv("Activar", 13f, Color.parseColor("#03212B"), true)
                b.setPadding(dp(14), dp(8), dp(14), dp(8))
                b.background = round(ACC, 99)
                b.setOnClickListener { p.act() }
                row.addView(b)
            }
            box.addView(row, lp(MATCH, WRAP))
            if (i < list.size - 1) {
                val d = View(this)
                d.setBackgroundColor(LINE)
                box.addView(d, lp(MATCH, 1))
            }
        }
    }

    private fun open(i: Intent) {
        try {
            startActivity(i)
        } catch (e: Exception) {
        }
    }
}
