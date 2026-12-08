package com.jarvis.app

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/** Panel que aparece sobre cualquier app cuando dices «Jarvis». */
class Overlay(private val ctx: Context) {

    private val wm = ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val h = Handler(Looper.getMainLooper())
    private var root: LinearLayout? = null
    private var titleView: TextView? = null
    private var bodyView: TextView? = null
    private var anim: ObjectAnimator? = null
    private val hideRun = Runnable { hide() }

    fun canShow(): Boolean = Settings.canDrawOverlays(ctx)

    private fun dp(v: Int): Int = (v * ctx.resources.displayMetrics.density).toInt()

    fun show(title: String, body: String) {
        if (!canShow()) return
        h.removeCallbacks(hideRun)
        if (root == null) build()
        titleView?.text = title
        bodyView?.text = body
    }

    fun hideLater(ms: Long) {
        h.removeCallbacks(hideRun)
        h.postDelayed(hideRun, ms)
    }

    fun hide() {
        h.removeCallbacks(hideRun)
        anim?.cancel()
        anim = null
        root?.let {
            try {
                wm.removeView(it)
            } catch (e: Exception) {
            }
        }
        root = null
        titleView = null
        bodyView = null
    }

    private fun build() {
        val panel = LinearLayout(ctx)
        panel.orientation = LinearLayout.HORIZONTAL
        panel.gravity = Gravity.CENTER_VERTICAL
        panel.setPadding(dp(16), dp(14), dp(16), dp(14))
        val bg = GradientDrawable()
        bg.setColor(Color.parseColor("#F00B1626"))
        bg.cornerRadius = dp(18).toFloat()
        bg.setStroke(dp(1), Color.parseColor("#27D3FF"))
        panel.background = bg
        panel.elevation = dp(8).toFloat()

        val orb = View(ctx)
        val oval = GradientDrawable()
        oval.shape = GradientDrawable.OVAL
        oval.setColor(Color.parseColor("#27D3FF"))
        orb.background = oval
        panel.addView(orb, LinearLayout.LayoutParams(dp(40), dp(40)))

        val col = LinearLayout(ctx)
        col.orientation = LinearLayout.VERTICAL
        val t = TextView(ctx)
        t.setTextColor(Color.parseColor("#27D3FF"))
        t.textSize = 12f
        t.letterSpacing = 0.15f
        t.typeface = Typeface.DEFAULT_BOLD
        val b = TextView(ctx)
        b.setTextColor(Color.parseColor("#D6ECFF"))
        b.textSize = 17f
        b.maxLines = 6
        col.addView(t)
        col.addView(b)
        val cl = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        cl.leftMargin = dp(14)
        panel.addView(col, cl)

        panel.setOnClickListener { hide() }

        val dm = ctx.resources.displayMetrics
        val lp = WindowManager.LayoutParams(
            dm.widthPixels - dp(32),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        lp.y = dp(90)

        try {
            wm.addView(panel, lp)
        } catch (e: Exception) {
            return
        }
        root = panel
        titleView = t
        bodyView = b

        anim = ObjectAnimator.ofPropertyValuesHolder(
            orb,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.25f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.25f)
        ).apply {
            duration = 650
            repeatCount = ObjectAnimator.INFINITE
            repeatMode = ObjectAnimator.REVERSE
            start()
        }
    }
}
