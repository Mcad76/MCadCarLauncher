package com.mcad.carlauncher

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import java.util.Locale
import kotlin.math.*

/** Velocímetro analógico + digital dibujado con Canvas. */
class SpeedGaugeView(context: Context) : View(context) {
    var accent: Int = Color.CYAN
    var accentSoft: Int = Color.WHITE
    var muted: Int = Color.LTGRAY
    var textColor: Int = Color.WHITE
    var maxSpeed: Float = 240f

    private var speed: Float? = null
    private var satellites: Int = 0
    private var source: String = "GPS"

    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.StrokeCap.ROUND
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    fun update(speedKmh: Float?, satellitesUsed: Int, sourceLabel: String) {
        val changed = speed != speedKmh || satellites != satellitesUsed || source != sourceLabel
        speed = speedKmh
        satellites = satellitesUsed
        source = sourceLabel
        if (changed) invalidate()
    }

    fun setMaxSpeed(max: Float) {
        if (maxSpeed != max) { maxSpeed = max; invalidate() }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val radius = min(w * 0.44f, h * 0.36f)
        if (radius < 4f) return
        val cx = w / 2f
        val cy = h * 0.45f
        val rect = RectF(cx - radius, cy - radius, cx + radius, cy + radius)
        val startAngle = 140f
        val sweep = 260f
        val bold = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)

        // Arco de fondo
        arcPaint.color = Color.argb(48, 255, 255, 255)
        arcPaint.strokeWidth = radius * 0.10f
        arcPaint.strokeCap = Paint.StrokeCap.ROUND
        canvas.drawArc(rect, startAngle, sweep, false, arcPaint)

        // Escala
        val divisions = 12
        textPaint.typeface = Typeface.DEFAULT
        for (i in 0..divisions) {
            val deg = startAngle + sweep * i / divisions
            val rad = Math.toRadians(deg.toDouble())
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            paint.style = Paint.Style.STROKE
            paint.strokeCap = Paint.StrokeCap.ROUND
            paint.strokeWidth = radius * (if (i % 2 == 0) 0.032f else 0.018f)
            paint.color = Color.argb(if (i % 2 == 0) 230 else 120, Color.red(muted), Color.green(muted), Color.blue(muted))
            canvas.drawLine(cx + cosA * radius * 0.985f, cy + sinA * radius * 0.985f,
                cx + cosA * radius * 0.88f, cy + sinA * radius * 0.88f, paint)
            if (i % 2 == 0) {
                val label = (maxSpeed * i / divisions).toInt().toString()
                textPaint.textSize = radius * 0.105f
                textPaint.color = muted
                val tx = cx + cosA * radius * 0.735f
                val ty = cy + sinA * radius * 0.735f + textPaint.textSize * 0.35f
                canvas.drawText(label, tx, ty, textPaint)
            }
        }

        // Arco de progreso
        val current = speed
        val fraction = if (current == null) 0f else (current / maxSpeed).coerceIn(0f, 1f)
        if (current != null && fraction > 0f) {
            arcPaint.color = accent
            arcPaint.strokeWidth = radius * 0.10f
            arcPaint.strokeCap = Paint.StrokeCap.ROUND
            canvas.drawArc(rect, startAngle, sweep * fraction, false, arcPaint)
        }

        // Aguja
        val needleDeg = startAngle + sweep * fraction
        val needleRad = Math.toRadians(needleDeg.toDouble())
        val cosN = cos(needleRad).toFloat()
        val sinN = sin(needleRad).toFloat()
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.StrokeCap.ROUND
        paint.strokeWidth = radius * 0.045f
        paint.color = if (current == null) Color.argb(130, 255, 255, 255) else accentSoft
        canvas.drawLine(cx - cosN * radius * 0.14f, cy - sinN * radius * 0.14f,
            cx + cosN * radius * 0.80f, cy + sinN * radius * 0.80f, paint)

        // Cabina
        paint.style = Paint.Style.FILL
        paint.color = accent
        canvas.drawCircle(cx, cy, radius * 0.085f, paint)
        paint.color = Color.rgb(18, 21, 26)
        canvas.drawCircle(cx, cy, radius * 0.036f, paint)

        // Lectura digital
        textPaint.typeface = bold
        textPaint.textSize = radius * 0.46f
        textPaint.color = if (current == null) Color.argb(140, 255, 255, 255) else textColor
        val speedText = current?.let { String.format(Locale.getDefault(), "%.0f", it) } ?: "—"
        canvas.drawText(speedText, cx, cy + radius * 0.46f, textPaint)
        textPaint.typeface = Typeface.DEFAULT
        textPaint.textSize = radius * 0.125f
        textPaint.color = muted
        canvas.drawText("km/h", cx, cy + radius * 0.65f, textPaint)

        // Estado inferior
        textPaint.textSize = max(context.dpF(9f), min(radius * 0.105f, context.dpF(14f)))
        textPaint.color = if (current == null) muted else accentSoft
        val status = if (current == null) "$source · sin señal" else "$source · $satellites sat"
        canvas.drawText(status, cx, h - context.dpF(3f), textPaint)
    }
}
