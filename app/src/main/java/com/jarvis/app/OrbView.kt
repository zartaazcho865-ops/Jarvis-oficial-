package com.jarvis.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.animation.LinearInterpolator

/** El círculo animado de Jarvis. Estados: 0 en espera, 1 escuchando, 2 hablando. */
class OrbView(ctx: Context) : View(ctx) {

    var state = 0
        set(v) {
            field = v
            invalidate()
        }

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()
    private var t = 0f

    private val anim = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 3000
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        anim.start()
    }

    override fun onDetachedFromWindow() {
        anim.cancel()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = minOf(cx, cy)
        val col = if (state == 1) Color.parseColor("#FF9F1C") else Color.parseColor("#27D3FF")
        val speed = when (state) { 1 -> 2.2f; 2 -> 3.0f; else -> 1f }
        val pulse = 1f + (if (state == 0) 0.05f else 0.14f) * Math.sin(2.0 * Math.PI * t * speed).toFloat()

        // brillo de fondo
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(cx, cy, r, intArrayOf(withAlpha(col, 70), withAlpha(col, 0)), null, Shader.TileMode.CLAMP)
        c.drawCircle(cx, cy, r, p)
        p.shader = null

        // anillo fino exterior
        p.style = Paint.Style.STROKE
        p.strokeWidth = r * 0.012f
        p.color = withAlpha(col, 90)
        c.drawCircle(cx, cy, r * 0.92f, p)

        // arcos que giran
        p.strokeWidth = r * 0.035f
        p.strokeCap = Paint.Cap.ROUND
        p.color = col
        rect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
        val a = t * 360f * speed
        c.drawArc(rect, a, 70f, false, p)
        c.drawArc(rect, a + 180f, 70f, false, p)

        p.strokeWidth = r * 0.02f
        p.color = withAlpha(col, 170)
        rect.set(cx - r * 0.62f, cy - r * 0.62f, cx + r * 0.62f, cy + r * 0.62f)
        c.drawArc(rect, -a * 1.3f, 110f, false, p)
        c.drawArc(rect, -a * 1.3f + 180f, 40f, false, p)

        // núcleo
        p.style = Paint.Style.FILL
        p.shader = RadialGradient(
            cx, cy, r * 0.42f * pulse,
            intArrayOf(Color.WHITE, col, withAlpha(col, 0)), floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP
        )
        c.drawCircle(cx, cy, r * 0.42f * pulse, p)
        p.shader = null
    }

    private fun withAlpha(color: Int, a: Int): Int = Color.argb(a, Color.red(color), Color.green(color), Color.blue(color))
}
