package com.suchock.handmic

import android.content.Context
import android.graphics.drawable.GradientDrawable
import kotlin.math.roundToInt

/**
 * One neutral graphite ramp, three text roles, one accent.
 * The accent (amber, like an on-air light) only appears when the mic is live.
 */
object Palette {
    val BG = 0xFF141414.toInt()
    val SURFACE = 0xFF1C1C1C.toInt()
    val RAISED = 0xFF242424.toInt()
    val SELECTED = 0xFF2E2E2E.toInt()
    val HAIRLINE = 0x14FFFFFF

    val TEXT = 0xFFF2F2F2.toInt()
    val TEXT_2 = 0xFFA3A3A3.toInt()
    val MUTED = 0xFF7A7A7A.toInt()

    val ACCENT = 0xFFFFB020.toInt()
    val ON_ACCENT = 0xFF1A1200.toInt()

    val OK = 0xFF5FBF8A.toInt()
    val ERROR = 0xFFE5736B.toInt()
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density

fun Context.rounded(
    fill: Int,
    radiusDp: Int,
    strokeColor: Int = 0,
    strokeDp: Int = 0,
): GradientDrawable = GradientDrawable().apply {
    shape = GradientDrawable.RECTANGLE
    setColor(fill)
    cornerRadius = dpf(radiusDp.toFloat())
    if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
}
