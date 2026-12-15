package com.mcad.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.View
import kotlin.math.*

/** Brújula basada en el rumbo GPS (no usa magnetómetro: el rumbo proviene del GPS). */
class CompassView(context: Context) : View(context) {
    var accent: Int = Color.CYAN
    var muted: Int = Color.LTGRAY
    var textColor: Int = Color.WHITE
    private var heading: Float? = null
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun update(degrees: Float?) {
        val normalized = degrees?.let { ((it % 360f) + 360f) % 360f }
        val changed = heading != normalized
        heading = normalized
        if (changed) invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val size = min(w, h)
        val cx = w / 2f
        val cy = h / 2f
        val radius = size * 0.44f
        if (radius < 6f) return
        val hdg = heading ?: 0f

        paint.style = Paint.Style.FILL
        paint.color = Color.argb(36, 255, 255, 255)
        canvas.drawCircle(cx, cy, radius, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = context.dpF(2f)
        paint.color = Color.argb(150, Color.red(accent), Color.green(accent), Color.blue(accent))
        canvas.drawCircle(cx, cy, radius, paint)

        // Marcas
        paint.strokeWidth = max(1.5f, radius * 0.03f)
        for (i in 0 until 24) {
            val rad = Math.toRadians((i * 15f - 90f).toDouble())
            val major = i % 6 == 0
            val inner = radius * (if (major) 0.80f else 0.88f)
            paint.color = if (major) accent else Color.argb(130, Color.red(muted), Color.green(muted), Color.blue(muted))
            canvas.drawLine(cx + cos(rad).toFloat() * inner, cy + sin(rad).toFloat() * inner,
                cx + cos(rad).toFloat() * radius * 0.95f, cy + sin(rad).toFloat() * radius * 0.95f, paint)
        }

        // Aguja
        canvas.save()
        canvas.rotate(-hdg, cx, cy)
        val north = Path().apply { moveTo(cx, cy - radius * 0.55f); lineTo(cx - radius * 0.10f, cy); lineTo(cx + radius * 0.10f, cy); close() }
        paint.style = Paint.Style.FILL
        paint.color = accent
        canvas.drawPath(north, paint)
        val south = Path().apply { moveTo(cx, cy + radius * 0.55f); lineTo(cx - radius * 0.10f, cy); lineTo(cx + radius * 0.10f, cy); close() }
        paint.color = Color.argb(150, Color.red(muted), Color.green(muted), Color.blue(muted))
        canvas.drawPath(south, paint)
        canvas.restore()

        // Punto cardinal (N) y letras
        paint.style = Paint.Style.FILL
        paint.color = textColor
        canvas.drawCircle(cx, cy, radius * 0.06f, paint)

        val dirs = listOf("N" to 0f, "E" to 90f, "S" to 180f, "O" to 270f)
        textPaint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        for ((label, deg) in dirs) {
            val rad = Math.toRadians((deg - hdg - 90f).toDouble())
            val r = radius * 0.66f
            val tx = cx + cos(rad).toFloat() * r
            val ty = cy + sin(rad).toFloat() * r
            textPaint.textSize = radius * (if (label == "N") 0.26f else 0.20f)
            textPaint.color = if (label == "N") accent else textColor
            canvas.drawText(label, tx, ty + textPaint.textSize * 0.36f, textPaint)
        }
    }
}
