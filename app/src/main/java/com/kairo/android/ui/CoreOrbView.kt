package com.kairo.android.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

enum class OrbMode(val speed: Float) {
    IDLE(0.8f),
    LISTENING(2.4f),
    THINKING(3.4f),
    SPEAKING(1.7f),
    OFFLINE(0.35f)
}

/**
 * Small cosmic core: luminous centre, tilted orbits and orbiting points.
 * Fast, lightweight and decorative; state is also written as text in the UI.
 */
class CoreOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {
    private val strokeOrbit = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 93, 140, 255)
        strokeWidth = 2.2f
    }
    private val strokeOrbitViolet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 162, 108, 255)
        strokeWidth = 1.8f
    }
    private val planetCyan = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(92, 244, 255)
    }
    private val planetViolet = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(173, 130, 255)
    }
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var angle = 0f
    private var animator: ValueAnimator? = null
    private var mode: OrbMode = OrbMode.IDLE

    fun setMode(newMode: OrbMode) {
        if (mode == newMode) return
        mode = newMode
        invalidate()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, 360f).apply {
                duration = 6000L
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener {
                    angle = (angle + 1.1f) % 360f
                    invalidate()
                }
                start()
            }
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val cx = w / 2f
        val cy = h / 2f
        val coreRadius = minOf(w, h) * 0.17f
        glowPaint.shader = RadialGradient(
            cx, cy, coreRadius * 2.5f,
            intArrayOf(
                Color.argb(170, 92, 244, 255),
                Color.argb(70, 138, 92, 255),
                Color.TRANSPARENT
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
        corePaint.shader = RadialGradient(
            cx - coreRadius * 0.25f, cy - coreRadius * 0.25f, coreRadius * 1.8f,
            intArrayOf(Color.WHITE, Color.rgb(115, 245, 255), Color.rgb(88, 70, 235)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP
        )
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = minOf(width, height) * 0.40f
        val motion = angle * mode.speed
        val breathing = 1f + 0.06f * sin(Math.toRadians(motion.toDouble())).toFloat()

        drawOrbit(canvas, cx, cy, radius, -26f, 0.60f, strokeOrbit, motion, planetCyan)
        drawOrbit(canvas, cx, cy, radius, 28f, 0.56f, strokeOrbitViolet, motion + 120f, planetViolet)
        drawOrbit(canvas, cx, cy, radius, 0f, 0.36f, strokeOrbit, motion + 240f, planetCyan)

        canvas.drawCircle(cx, cy, radius * 0.72f * breathing, glowPaint)
        canvas.drawCircle(cx, cy, radius * 0.36f * breathing, corePaint)
        canvas.drawCircle(cx, cy, radius * 0.45f, strokeOrbitViolet)
    }

    private fun drawOrbit(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        tiltDegrees: Float,
        flatten: Float,
        stroke: Paint,
        motion: Float,
        planetPaint: Paint
    ) {
        val rx = radius
        val ry = radius * flatten
        canvas.save()
        canvas.rotate(tiltDegrees, cx, cy)
        canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, stroke)
        val radians = Math.toRadians(motion.toDouble())
        val px = cx + rx * cos(radians).toFloat()
        val py = cy + ry * sin(radians).toFloat()
        canvas.drawCircle(px, py, radius * 0.065f, planetPaint)
        val opposite = Math.toRadians((motion + 180f).toDouble())
        canvas.drawCircle(
            cx + rx * cos(opposite).toFloat(),
            cy + ry * sin(opposite).toFloat(),
            radius * 0.038f,
            planetPaint
        )
        canvas.restore()
    }
}
