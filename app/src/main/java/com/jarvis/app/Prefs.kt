package com.jarvis.app

import android.content.Context

/** Configuración del usuario, guardada solo en el celular. */
class Prefs(ctx: Context) {
    private val p = ctx.getSharedPreferences("jarvis", Context.MODE_PRIVATE)

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) { p.edit().putString("name", v).apply() }

    var hook: String
        get() = p.getString("hook", "") ?: ""
        set(v) { p.edit().putString("hook", v).apply() }

    var remMin: Int
        get() = p.getInt("remMin", 10)
        set(v) { p.edit().putInt("remMin", v).apply() }

    var remDiscord: Boolean
        get() = p.getBoolean("remDiscord", false)
        set(v) { p.edit().putBoolean("remDiscord", v).apply() }

    var briefOn: Boolean
        get() = p.getBoolean("briefOn", false)
        set(v) { p.edit().putBoolean("briefOn", v).apply() }

    var briefHour: Int
        get() = p.getInt("briefHour", 8)
        set(v) { p.edit().putInt("briefHour", v).apply() }

    var briefMin: Int
        get() = p.getInt("briefMin", 0)
        set(v) { p.edit().putInt("briefMin", v).apply() }

    var voice: Boolean
        get() = p.getBoolean("voice", true)
        set(v) { p.edit().putBoolean("voice", v).apply() }

    var speed: Float
        get() = p.getFloat("speed", 1.05f)
        set(v) { p.edit().putFloat("speed", v).apply() }

    var wakeOn: Boolean
        get() = p.getBoolean("wakeOn", false)
        set(v) { p.edit().putBoolean("wakeOn", v).apply() }

    var serviceOn: Boolean
        get() = p.getBoolean("serviceOn", true)
        set(v) { p.edit().putBoolean("serviceOn", v).apply() }

    var lastBrief: String
        get() = p.getString("lastBrief", "") ?: ""
        set(v) { p.edit().putString("lastBrief", v).apply() }

    fun fired(key: String): Boolean =
        (p.getStringSet("fired", emptySet()) ?: emptySet()).contains(key)

    fun markFired(key: String) {
        val s = HashSet(p.getStringSet("fired", emptySet()) ?: emptySet())
        if (s.size > 200) s.clear()
        s.add(key)
        p.edit().putStringSet("fired", s).apply()
    }
}
