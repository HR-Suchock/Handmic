package com.suchock.handmic

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/**
 * The one bright element on the screen: a hold-to-talk button whose outer rings
 * follow the real input level while the mic is live.
 */
class MicButtonView(context: Context) : View(context) {

    enum class Mode { DISABLED, IDLE, LIVE }

    var mode: Mode = Mode.DISABLED
        set(value) {
            field = value
            invalidate()
        }

    var onHoldStart: (() -> Unit)? = null
    var onHoldEnd: (() -> Unit)? = null

    private var targetLevel = 0f
    private var level = 0f
    private var levelSlow = 0f
    private var scale = 1f
    private var pressedNow = false

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    fun setLevel(value: Float) {
        targetLevel = value
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        level += (targetLevel - level) * (if (targetLevel > level) 0.5f else 0.15f)
        levelSlow += (level - levelSlow) * 0.08f
        val scaleTarget = if (pressedNow) 0.96f else 1f
        scale += (scaleTarget - scale) * 0.3f

        val cx = width / 2f
        val cy = height / 2f
        val r = min(width, height) / 2f * 0.56f
        val ringBase = r + context.dpf(16f)

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        // Track ring, always there.
        stroke.strokeWidth = context.dpf(1f)
        stroke.color = Palette.HAIRLINE
        canvas.drawCircle(0f, 0f, ringBase, stroke)

        if (mode == Mode.LIVE) {
            stroke.strokeWidth = context.dpf(2f)
            stroke.color = Palette.ACCENT
            stroke.alpha = 70
            canvas.drawCircle(0f, 0f, ringBase + levelSlow * context.dpf(32f), stroke)
            stroke.color = Palette.ACCENT
            stroke.alpha = 150
            canvas.drawCircle(0f, 0f, ringBase + level * context.dpf(24f), stroke)
        }

        // Button face.
        fill.color = when (mode) {
            Mode.LIVE -> Palette.ACCENT
            Mode.IDLE -> Palette.RAISED
            Mode.DISABLED -> Palette.SURFACE
        }
        canvas.drawCircle(0f, 0f, r, fill)
        if (mode != Mode.LIVE) {
            stroke.strokeWidth = context.dpf(1f)
            stroke.color = Palette.HAIRLINE
            canvas.drawCircle(0f, 0f, r, stroke)
        }

        // Mic glyph, drawn in a 200-unit box scaled to the button.
        val k = r / 100f
        val ink = when (mode) {
            Mode.LIVE -> Palette.ON_ACCENT
            Mode.IDLE -> Palette.TEXT
            Mode.DISABLED -> Palette.MUTED
        }
        canvas.translate(0f, -5f * k)

        glyph.style = Paint.Style.FILL
        glyph.color = ink
        rect.set(-16f * k, -42f * k, 16f * k, 8f * k)
        canvas.drawRoundRect(rect, 16f * k, 16f * k, glyph)

        stroke.color = ink
        stroke.strokeWidth = 5f * k
        rect.set(-30f * k, -22f * k, 30f * k, 34f * k)
        canvas.drawArc(rect, 0f, 180f, false, stroke)
        canvas.drawLine(0f, 34f * k, 0f, 52f * k, stroke)
        canvas.drawLine(-14f * k, 52f * k, 14f * k, 52f * k, stroke)

        canvas.restore()

        val animating = mode == Mode.LIVE ||
            abs(targetLevel - level) > 0.002f ||
            abs(level - levelSlow) > 0.002f ||
            abs(scaleTarget - scale) > 0.002f
        if (animating) postInvalidateOnAnimation()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.DISABLED) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val r = min(width, height) / 2f * 0.56f
                val d = hypot(event.x - width / 2f, event.y - height / 2f)
                if (d > r * 1.35f) return false
                pressedNow = true
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                onHoldStart?.invoke()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (pressedNow) {
                    pressedNow = false
                    invalidate()
                    onHoldEnd?.invoke()
                    if (event.actionMasked == MotionEvent.ACTION_UP) performClick()
                }
                return true
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
