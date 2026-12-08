package com.jarvis.app

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Servicio de Accesibilidad: es lo único que Android permite para tocar botones del sistema
 * (apagar, bloquear, capturas, interruptores de Wi-Fi o Bluetooth). Solo actúa cuando tú das una orden.
 */
class JarvisAccess : AccessibilityService() {

    companion object {
        @Volatile
        var instance: JarvisAccess? = null

        fun enabled(): Boolean = instance != null
    }

    private val h = Handler(Looper.getMainLooper())
    private var kind = 0 // 0 nada, 1 interruptor, 2 apagado
    private var keywords: List<String> = emptyList()
    private var want = true
    private var closeAfter = false
    private var restart = false
    private var deadline = 0L
    private var clicks = 0
    private var label = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    fun global(action: Int): Boolean = try {
        performGlobalAction(action)
    } catch (e: Exception) {
        false
    }

    /** Busca un interruptor cuyo nombre contenga alguna palabra y lo deja en el estado pedido. */
    fun startToggle(words: List<String>, wantOn: Boolean, close: Boolean, name: String) {
        stopTask()
        kind = 1
        keywords = words.map { Jarvis.norm(it) }
        want = wantOn
        closeAfter = close
        label = name
        clicks = 0
        deadline = System.currentTimeMillis() + 7000
        h.postDelayed(step, 900)
    }

    /** Abre el menú de encendido y toca "Apagar" (o "Reiniciar"). */
    fun startPower(restartPhone: Boolean) {
        stopTask()
        kind = 2
        restart = restartPhone
        clicks = 0
        deadline = System.currentTimeMillis() + 7000
        global(GLOBAL_ACTION_POWER_DIALOG)
        h.postDelayed(step, 900)
    }

    private fun stopTask() {
        kind = 0
        h.removeCallbacks(step)
    }

    private val step = object : Runnable {
        override fun run() {
            if (kind == 0) return
            val done = try {
                if (kind == 1) stepToggle() else stepPower()
            } catch (e: Exception) {
                false
            }
            if (done) {
                kind = 0
            } else if (System.currentTimeMillis() > deadline) {
                val k = kind
                kind = 0
                if (k == 1) toast("No encontré el interruptor de $label. Hazlo con un toque.")
                else if (clicks == 0) toast("No encontré el botón de apagado. Tócalo tú en el menú.")
            } else {
                h.postDelayed(this, 350)
            }
        }
    }

    private fun toast(t: String) {
        Toast.makeText(applicationContext, t, Toast.LENGTH_LONG).show()
    }

    private fun roots(): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        try {
            for (w in windows) w.root?.let { out.add(it) }
        } catch (e: Exception) {
        }
        rootInActiveWindow?.let { out.add(it) }
        return out
    }

    private fun collect(n: AccessibilityNodeInfo?, out: MutableList<AccessibilityNodeInfo>, depth: Int) {
        if (n == null || depth > 28 || out.size > 600) return
        out.add(n)
        for (i in 0 until n.childCount) collect(n.getChild(i), out, depth + 1)
    }

    private fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var x: AccessibilityNodeInfo? = n
        var d = 0
        while (x != null && d < 6) {
            if (x.isClickable) return x.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            x = x.parent
            d++
        }
        return false
    }

    private fun textOf(n: AccessibilityNodeInfo): String =
        "${n.text ?: ""} ${n.contentDescription ?: ""}".trim()

    /** Nombre del interruptor: su propio texto o el de la fila donde está. */
    private fun labelOf(n: AccessibilityNodeInfo): String {
        val own = textOf(n)
        if (own.isNotEmpty()) return own
        var p = n.parent
        var d = 0
        while (p != null && d < 3) {
            val nodes = ArrayList<AccessibilityNodeInfo>()
            collect(p, nodes, 0)
            if (nodes.size <= 12 && nodes.count { it.isCheckable } <= 1) {
                val t = nodes.joinToString(" ") { textOf(it) }.trim()
                if (t.isNotEmpty()) return t
            }
            p = p.parent
            d++
        }
        return ""
    }

    private fun stepToggle(): Boolean {
        for (root in roots()) {
            val all = ArrayList<AccessibilityNodeInfo>()
            collect(root, all, 0)
            for (c in all) {
                if (!c.isCheckable) continue
                val lab = Jarvis.norm(labelOf(c))
                if (lab.isEmpty() || keywords.none { lab.contains(it) }) continue
                if (c.isChecked == want) {
                    if (closeAfter) h.postDelayed({ global(GLOBAL_ACTION_BACK) }, 500)
                    return true
                }
                if (clickNode(c)) {
                    clicks++
                    if (closeAfter) h.postDelayed({ global(GLOBAL_ACTION_BACK) }, 1100)
                    return true
                }
            }
        }
        return false
    }

    private fun stepPower(): Boolean {
        val words = if (restart) listOf("reiniciar", "reinicia", "restart") else listOf("apagar", "apaga", "power off", "apagado")
        for (root in roots()) {
            val all = ArrayList<AccessibilityNodeInfo>()
            collect(root, all, 0)
            for (c in all) {
                val t = Jarvis.norm(textOf(c))
                if (t.isEmpty() || t.length > 22) continue
                if (words.any { t == it || t.startsWith("$it ") } && clickNode(c)) {
                    clicks++
                    // En algunos celulares aparece una segunda confirmación: se deja un margen corto.
                    deadline = minOf(deadline, System.currentTimeMillis() + 3500)
                    if (clicks >= 2) return true
                    return false
                }
            }
        }
        if (clicks > 0 && System.currentTimeMillis() > deadline) return true
        return false
    }
}
