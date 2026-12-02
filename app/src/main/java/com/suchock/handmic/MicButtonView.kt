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
 *
 * Hold to talk. While holding, slide up into the lock track to keep the mic open
 * hands-free. When locked, tap the button once to stop.
 */
class MicButtonView(context: Context) : View(context) {

    enum class Mode { DISABLED, IDLE, LIVE, LOCKED }

    var mode: Mode = Mode.DISABLED
        set(value) {
            field = value
            invalidate()
        }

    var onHoldStart: (() -> Unit)? = null
    var onHoldEnd: (() -> Unit)? = null
    var onLock: (() -> Unit)? = null
    var onLockedTap: (() -> Unit)? = null

    private var targetLevel = 0f
    private var level = 0f
    private var levelSlow = 0f
    private var scale = 1f
    private var pressedNow = false
    private var downY = 0f
    private var lockProgress = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rect = RectF()

    private val lockDistance get() = context.dpf(88f)

    /** The button sits in the bottom square of this view; the lock track lives above it. */
    private fun buttonCx() = width / 2f
    private fun buttonCy() = height - width / 2f
    private fun buttonR() = width / 2f * 0.56f

    fun setLevel(value: Float) {
        targetLevel = value
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        level += (targetLevel - level) * (if (targetLevel > level) 0.5f else 0.15f)
        levelSlow += (level - levelSlow) * 0.08f
        val scaleTarget = if (pressedNow && mode != Mode.LOCKED) 0.96f else 1f
        scale += (scaleTarget - scale) * 0.3f

        val cx = buttonCx()
        val cy = buttonCy()
        val r = buttonR()
        val ringBase = r + context.dpf(16f)
        val live = mode == Mode.LIVE || mode == Mode.LOCKED

        // Lock track, shown only while holding and not yet locked.
        if (mode == Mode.LIVE && pressedNow) {
            drawLockTrack(canvas, cx, cy - ringBase - context.dpf(12f))
        }

        canvas.save()
        canvas.translate(cx, cy)
        canvas.scale(scale, scale)

        // Track ring, always there.
        stroke.strokeWidth = context.dpf(1f)
        stroke.color = Palette.HAIRLINE
        canvas.drawCircle(0f, 0f, ringBase, stroke)

        if (live) {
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
            Mode.LIVE, Mode.LOCKED -> Palette.ACCENT
            Mode.IDLE -> Palette.RAISED
            Mode.DISABLED -> Palette.SURFACE
        }
        canvas.drawCircle(0f, 0f, r, fill)
        if (!live) {
            stroke.strokeWidth = context.dpf(1f)
            stroke.color = Palette.HAIRLINE
            canvas.drawCircle(0f, 0f, r, stroke)
        }

        val k = r / 100f
        if (mode == Mode.LOCKED) {
            // Stop square: tap to end the locked session.
            glyph.style = Paint.Style.FILL
            glyph.color = Palette.ON_ACCENT
            rect.set(-30f * k, -30f * k, 30f * k, 30f * k)
            canvas.drawRoundRect(rect, 10f * k, 10f * k, glyph)
        } else {
            drawMicGlyph(canvas, k)
        }

        canvas.restore()

        val animating = live ||
            (pressedNow && mode == Mode.LIVE) ||
            abs(targetLevel - level) > 0.002f ||
            abs(level - levelSlow) > 0.002f ||
            abs(scaleTarget - scale) > 0.002f
        if (animating) postInvalidateOnAnimation()
    }

    private fun drawMicGlyph(canvas: Canvas, k: Float) {
        val ink = when (mode) {
            Mode.LIVE, Mode.LOCKED -> Palette.ON_ACCENT
            Mode.IDLE -> Palette.TEXT
            Mode.DISABLED -> Palette.MUTED
        }
        canvas.save()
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
    }

    /** A vertical pill with a padlock. It fills with the accent as the finger slides up. */
    private fun drawLockTrack(canvas: Canvas, cx: Float, bottom: Float) {
        val w = context.dpf(48f)
        val h = context.dpf(80f)
        val top = bottom - h
        rect.set(cx - w / 2f, top, cx + w / 2f, bottom)

        fill.color = Palette.SURFACE
        canvas.drawRoundRect(rect, w / 2f, w / 2f, fill)

        val p = lockProgress
        if (p > 0f) {
            fill.color = Palette.ACCENT
            fill.alpha = (40 + 215 * p).toInt().coerceIn(0, 255)
            canvas.drawRoundRect(rect, w / 2f, w / 2f, fill)
            fill.alpha = 255
        }
        stroke.strokeWidth = context.dpf(1f)
        stroke.color = Palette.HAIRLINE
        canvas.drawRoundRect(rect, w / 2f, w / 2f, stroke)

        // Padlock glyph.
        val ink = if (p > 0.6f) Palette.ON_ACCENT else Palette.TEXT_2
        val gx = cx
        val gy = top + h / 2f
        val u = context.dpf(1f)
        glyph.style = Paint.Style.FILL
        glyph.color = ink
        rect.set(gx - 8f * u, gy - 2f * u, gx + 8f * u, gy + 11f * u)
        canvas.drawRoundRect(rect, 3f * u, 3f * u, glyph)

        stroke.color = ink
        stroke.strokeWidth = 2f * u
        rect.set(gx - 5f * u, gy - 11f * u, gx + 5f * u, gy + 1f * u)
        canvas.drawArc(rect, 180f, 180f, false, stroke)
        canvas.drawLine(gx - 5f * u, gy - 5f * u, gx - 5f * u, gy - 2f * u, stroke)
        canvas.drawLine(gx + 5f * u, gy - 5f * u, gx + 5f * u, gy - 2f * u, stroke)
    }

    private enum class Gesture { NONE, HOLDING, LOCKED_NOW, TAP_ON_LOCKED }

    private var gesture = Gesture.NONE

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (mode == Mode.DISABLED) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val d = hypot(event.x - buttonCx(), event.y - buttonCy())
                if (d > buttonR() * 1.35f) return false
                pressedNow = true
                downY = event.y
                lockProgress = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
                if (mode == Mode.LOCKED) {
                    gesture = Gesture.TAP_ON_LOCKED
                } else {
                    gesture = Gesture.HOLDING
                    onHoldStart?.invoke()
                }
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture == Gesture.HOLDING && mode == Mode.LIVE) {
                    lockProgress = ((downY - event.y) / lockDistance).coerceIn(0f, 1f)
                    if (lockProgress >= 1f) {
                        gesture = Gesture.LOCKED_NOW
                        lockProgress = 0f
                        onLock?.invoke()
                    }
                    invalidate()
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val g = gesture
                gesture = Gesture.NONE
                pressedNow = false
                lockProgress = 0f
                invalidate()
                val up = event.actionMasked == MotionEvent.ACTION_UP
                when (g) {
                    Gesture.HOLDING -> onHoldEnd?.invoke()
                    Gesture.TAP_ON_LOCKED -> if (up) onLockedTap?.invoke()
                    else -> Unit // locked by this gesture: stay live
                }
                if (up && g != Gesture.NONE) performClick()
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
