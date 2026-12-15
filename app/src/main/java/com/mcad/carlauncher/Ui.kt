package com.mcad.carlauncher

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.widget.TextView

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

fun Context.dpF(value: Float): Float = value * resources.displayMetrics.density

/** Fondo redondeado con relleno y borde opcionales. */
fun roundedDrawable(fill: Int, radiusPx: Float, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        setColor(fill)
        cornerRadius = radiusPx
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

/** Tarjeta del tema con opacidad configurable (0-100). */
fun Context.cardBackground(theme: LauncherTheme, opacityPercent: Int = 100, edit: Boolean = false, cornerDp: Int = theme.cornerDp): GradientDrawable {
    val alpha = (theme.panelAlpha * opacityPercent.coerceIn(20, 100) / 100).coerceIn(0, 255)
    val radius = dpF(cornerDp.toFloat())
    val stroke = dp(if (edit) 2 else theme.strokeDp)
    return roundedDrawable(Color.argb(alpha, Color.red(theme.panel), Color.green(theme.panel), Color.blue(theme.panel)), radius, stroke,
        if (edit) theme.accent else Color.argb(150, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent)))
}

fun TextView.setTextSizePx(px: Float) {
    setTextSize(TypedValue.COMPLEX_UNIT_PX, px.coerceAtLeast(1f))
}

/** Texto de tamaño proporcional al alto del widget, con límites. */
fun Context.scaledText(basePx: Float, minDp: Float, maxDp: Float): Float =
    basePx.coerceIn(dpF(minDp), dpF(maxDp))
