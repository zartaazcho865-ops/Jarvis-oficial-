package com.jarvis.app

import android.content.Context
import android.content.Intent

/** Lista de apps instalada en memoria, para abrir cualquiera al instante. */
object AppIndex {

    @Volatile
    private var apps: List<Pair<String, String>> = emptyList() // nombre normalizado -> paquete

    @Volatile
    private var building = false

    /** Paquetes conocidos: abren sin buscar en la lista. */
    private val KNOWN = mapOf(
        "whatsapp" to "com.whatsapp",
        "wasap" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "instagram" to "com.instagram.android",
        "insta" to "com.instagram.android",
        "tiktok" to "com.zhiliaoapp.musically",
        "spotify" to "com.spotify.music",
        "chrome" to "com.android.chrome",
        "telegram" to "org.telegram.messenger",
        "netflix" to "com.netflix.mediaclient",
        "facebook" to "com.facebook.katana",
        "messenger" to "com.facebook.orca",
        "gmail" to "com.google.android.gm",
        "correo" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "mapas" to "com.google.android.apps.maps",
        "google maps" to "com.google.android.apps.maps",
        "discord" to "com.discord",
        "twitter" to "com.twitter.android",
        "snapchat" to "com.snapchat.android",
        "roblox" to "com.roblox.client",
        "play store" to "com.android.vending",
        "tienda de aplicaciones" to "com.android.vending",
        "fotos" to "com.google.android.apps.photos",
        "drive" to "com.google.android.apps.docs",
        "meet" to "com.google.android.apps.meetings",
        "zoom" to "us.zoom.videomeetings",
        "uber" to "com.ubercab",
        "calendario" to "com.google.android.calendar",
        "google" to "com.google.android.googlequicksearchbox"
    )

    fun warm(ctx: Context) {
        if (building) return
        building = true
        val app = ctx.applicationContext
        Thread {
            try {
                apps = build(app)
            } catch (e: Exception) {
            } finally {
                building = false
            }
        }.start()
    }

    private fun build(ctx: Context): List<Pair<String, String>> {
        val pm = ctx.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(i, 0).map {
            Jarvis.norm(it.loadLabel(pm).toString()) to it.activityInfo.packageName
        }
    }

    /** Devuelve el intent para abrir la app pedida, o null si no existe. */
    fun launchIntent(ctx: Context, name: String): Intent? {
        val pm = ctx.packageManager
        val target = Jarvis.norm(name).trim()
        if (target.length < 2) return null

        KNOWN[target]?.let { pkg ->
            pm.getLaunchIntentForPackage(pkg)?.let { return it }
        }

        var list = apps
        if (list.isEmpty()) {
            list = try { build(ctx) } catch (e: Exception) { emptyList() }
            apps = list
        }
        fun pick(l: List<Pair<String, String>>): String? {
            l.firstOrNull { it.first == target }?.let { return it.second }
            l.filter { it.first.startsWith(target) }.minByOrNull { it.first.length }?.let { return it.second }
            l.filter { it.first.length >= 3 && it.first.contains(target) }.minByOrNull { it.first.length }?.let { return it.second }
            l.filter { it.first.length >= 3 && target.contains(it.first) }.maxByOrNull { it.first.length }?.let { return it.second }
            return null
        }
        var pkg = pick(list)
        if (pkg == null) {
            // Puede ser una app recién instalada: se refresca la lista una vez.
            list = try { build(ctx) } catch (e: Exception) { emptyList() }
            apps = list
            pkg = pick(list)
        }
        return pkg?.let { pm.getLaunchIntentForPackage(it) }
    }
}
