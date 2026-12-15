package com.mcad.carlauncher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.*
import kotlin.random.Random

/**
 * Fondos artísticos originales dibujados con Canvas para cada interfaz.
 * Si el tema tiene una fotografía propia asignada, se dibuja la foto con recorte centrado y un degradado de contraste.
 * No se incluyen personajes, logotipos ni imágenes con derechos de terceros.
 */
class ThemeArtView(context: Context) : View(context) {
    var theme: LauncherTheme = LauncherThemes.all().first()
        set(value) { field = value; invalidate() }
    var photo: Bitmap? = null
        set(value) { field = value; invalidate() }

    private val stars = List(90) { Triple(Random.nextFloat(), Random.nextFloat() * 0.58f, Random.nextFloat()) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val bitmap = photo
        if (bitmap != null && !bitmap.isRecycled) {
            drawPhoto(canvas, bitmap, w, h)
            return
        }
        canvas.save()
        canvas.scale(w / 1000f, h / 600f)
        when (theme.id) {
            "simpsons" -> drawSimpsons(canvas)
            "mountain" -> drawMountain(canvas)
            "city" -> drawCity(canvas)
            "parts" -> drawParts(canvas)
            "femine" -> drawFeminine(canvas)
            else -> drawCustom(canvas)
        }
        canvas.restore()
    }

    // ------------------------------------------------------------------ foto propia

    private fun drawPhoto(canvas: Canvas, bitmap: Bitmap, w: Float, h: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val iw = bitmap.width.toFloat()
        val ih = bitmap.height.toFloat()
        val scale = max(w / iw, h / ih)
        val sw = w / scale
        val sh = h / scale
        val src = RectF((iw - sw) / 2f, (ih - sh) / 2f, (iw + sw) / 2f, (ih + sh) / 2f)
        canvas.drawBitmap(bitmap, src, RectF(0f, 0f, w, h), p)
        // Degradado para mantener legibles los widgets sobre cualquier fotografía.
        p.shader = LinearGradient(0f, 0f, 0f, h, intArrayOf(0x8A000000.toInt(), 0x26000000, 0x8F000000.toInt()), floatArrayOf(0f, 0.42f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w, h, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        p.strokeWidth = 2f * resources.displayMetrics.density
        p.color = Color.argb(110, Color.red(theme.accent), Color.green(theme.accent), Color.blue(theme.accent))
        canvas.drawRect(0f, 0f, w, h, p)
    }

    // ------------------------------------------------------------------ utilidades

    private fun fill(p: Paint, color: Int) { p.style = Paint.Style.FILL; p.color = color; p.shader = null }
    private fun line(p: Paint, color: Int, width: Float) {
        p.style = Paint.Style.STROKE; p.color = color; p.strokeWidth = width; p.shader = null
        p.strokeCap = Paint.StrokeCap.ROUND; p.strokeJoin = Paint.StrokeJoin.ROUND
    }

    // ------------------------------------------------------------------ 1. Simpsons (cartoon original)

    private fun drawSimpsons(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 470f,
            intArrayOf(Color.rgb(255, 214, 48), Color.rgb(255, 228, 96), Color.rgb(255, 196, 52)),
            floatArrayOf(0f, 0.6f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 600f, p)
        p.shader = null

        // Sol
        fill(p, Color.argb(70, 255, 246, 180)); canvas.drawCircle(835f, 105f, 92f, p)
        fill(p, Color.rgb(255, 242, 146)); canvas.drawCircle(835f, 105f, 62f, p)

        // Nubes
        cloud(canvas, 170f, 120f, 1.15f)
        cloud(canvas, 560f, 82f, 0.8f)
        cloud(canvas, 910f, 235f, 0.7f)

        // Colinas
        val hill = Path().apply {
            moveTo(0f, 445f); cubicTo(160f, 340f, 300f, 365f, 460f, 432f)
            cubicTo(620f, 355f, 800f, 335f, 1000f, 425f)
            lineTo(1000f, 600f); lineTo(0f, 600f); close()
        }
        fill(p, Color.rgb(98, 192, 80)); canvas.drawPath(hill, p)
        val hill2 = Path().apply {
            moveTo(0f, 485f); cubicTo(220f, 425f, 380f, 465f, 560f, 505f)
            cubicTo(740f, 445f, 880f, 435f, 1000f, 475f)
            lineTo(1000f, 600f); lineTo(0f, 600f); close()
        }
        fill(p, Color.rgb(65, 160, 60)); canvas.drawPath(hill2, p)

        // Carretera
        val road = Path().apply {
            moveTo(590f, 452f); lineTo(662f, 452f)
            quadraticBezierTo(720f, 520f, 980f, 600f)
            lineTo(390f, 600f)
            quadraticBezierTo(565f, 530f, 590f, 452f); close()
        }
        fill(p, Color.rgb(108, 112, 118)); canvas.drawPath(road, p)
        line(p, Color.rgb(246, 244, 232), 6f)
        canvas.drawPath(Path().apply { moveTo(590f, 452f); quadraticBezierTo(565f, 530f, 390f, 600f) }, p)
        canvas.drawPath(Path().apply { moveTo(662f, 452f); quadraticBezierTo(720f, 520f, 980f, 600f) }, p)
        line(p, Color.rgb(255, 207, 48), 8f)
        for (t in listOf(0.18f, 0.38f, 0.60f, 0.84f)) {
            val q = quadPoint(626f, 452f, 655f, 548f, 700f, 600f, t)
            canvas.drawCircle(q.first, q.second, 5f + t * 5f, p)
        }

        // Arbustos
        fill(p, Color.rgb(47, 125, 50))
        canvas.drawCircle(45f, 585f, 52f, p); canvas.drawCircle(120f, 596f, 46f, p); canvas.drawCircle(2f, 600f, 44f, p)
        fill(p, Color.rgb(72, 158, 66))
        canvas.drawCircle(52f, 572f, 25f, p); canvas.drawCircle(118f, 584f, 20f, p)

        // Donut
        fill(p, Color.rgb(226, 160, 88)); canvas.drawCircle(470f, 148f, 44f, p)
        fill(p, Color.rgb(242, 111, 168)); canvas.drawCircle(470f, 148f, 36f, p)
        fill(p, Color.rgb(255, 214, 48)); canvas.drawCircle(470f, 148f, 13f, p)
        val sprinkleColors = listOf(Color.WHITE, Color.rgb(90, 200, 250), Color.rgb(120, 220, 120), Color.rgb(255, 240, 160))
        line(p, Color.WHITE, 5f)
        for (i in 0 until 10) {
            val a = i * 36f + 10f
            line(p, sprinkleColors[i % sprinkleColors.size], 4.5f)
            val r1 = 24f; val r2 = 24f
            val a1 = Math.toRadians(a.toDouble()); val a2 = Math.toRadians((a + 14).toDouble())
            canvas.drawLine(470f + cos(a1).toFloat() * r1, 148f + sin(a1).toFloat() * r1,
                470f + cos(a2).toFloat() * r2, 148f + sin(a2).toFloat() * r2, p)
        }

        // Coche cartoon original
        drawCartoonCar(canvas, 690f, 470f, 1.05f)
    }

    private fun cloud(canvas: Canvas, cx: Float, cy: Float, s: Float) {
        val body = Paint(Paint.ANTI_ALIAS_FLAG)
        fill(body, Color.rgb(255, 252, 236))
        canvas.drawCircle(cx, cy, 28f * s, body)
        canvas.drawCircle(cx - 30f * s, cy + 8f * s, 20f * s, body)
        canvas.drawCircle(cx + 32f * s, cy + 6f * s, 22f * s, body)
        canvas.drawCircle(cx + 10f * s, cy - 14f * s, 20f * s, body)
        canvas.drawRoundRect(RectF(cx - 46f * s, cy + 2f * s, cx + 52f * s, cy + 30f * s), 14f * s, 14f * s, body)
        val out = Paint(Paint.ANTI_ALIAS_FLAG)
        line(out, Color.rgb(158, 206, 236), 3.2f)
        canvas.drawArc(RectF(cx - 28f * s, cy - 28f * s, cx + 28f * s, cy + 28f * s), 185f, 250f, false, out)
        canvas.drawArc(RectF(cx - 50f * s, cy - 12f * s, cx - 10f * s, cy + 28f * s), 120f, 210f, false, out)
        canvas.drawArc(RectF(cx + 10f * s, cy - 10f * s, cx + 54f * s, cy + 22f * s), 300f, 180f, false, out)
        canvas.drawArc(RectF(cx - 10f * s, cy - 34f * s, cx + 30f * s, cy + 6f * s), 200f, 170f, false, out)
    }

    private fun drawCartoonCar(canvas: Canvas, x: Float, y: Float, s: Float) {
        canvas.save()
        canvas.translate(x, y)
        canvas.scale(s, s)
        val fillP = Paint(Paint.ANTI_ALIAS_FLAG)
        val outP = Paint(Paint.ANTI_ALIAS_FLAG)
        line(outP, Color.rgb(28, 24, 12), 6f)
        // Sombra
        fill(fillP, Color.argb(60, 0, 0, 0)); canvas.drawOval(RectF(-8f, 56f, 150f, 76f), fillP)
        // Carrocería
        val body = Path().apply {
            moveTo(6f, 38f); quadraticBezierTo(6f, 18f, 28f, 16f); lineTo(56f, 16f)
            lineTo(74f, -12f); quadraticBezierTo(80f, -20f, 92f, -20f); lineTo(114f, -20f)
            quadraticBezierTo(124f, -20f, 130f, -10f); lineTo(142f, 16f)
            quadraticBezierTo(154f, 20f, 152f, 38f); quadraticBezierTo(150f, 48f, 138f, 48f)
            lineTo(16f, 48f); quadraticBezierTo(6f, 48f, 6f, 38f); close()
        }
        fill(fillP, Color.rgb(255, 210, 31)); canvas.drawPath(body, fillP); canvas.drawPath(body, outP)
        // Ventanillas
        val win = Path().apply {
            moveTo(64f, 14f); lineTo(79f, -10f); lineTo(96f, -10f); lineTo(96f, 14f); close()
        }
        fill(fillP, Color.rgb(160, 220, 245)); canvas.drawPath(win, fillP); canvas.drawPath(win, outP)
        val win2 = Path().apply {
            moveTo(102f, 14f); lineTo(102f, -10f); lineTo(116f, -10f); lineTo(130f, 14f); close()
        }
        fill(fillP, Color.rgb(160, 220, 245)); canvas.drawPath(win2, fillP); canvas.drawPath(win2, outP)
        // Faros y parachoques
        fill(fillP, Color.rgb(255, 90, 70)); canvas.drawRoundRect(RectF(8f, 24f, 20f, 34f), 4f, 4f, fillP)
        fill(fillP, Color.rgb(255, 250, 210)); canvas.drawCircle(144f, 28f, 7f, fillP)
        line(outP, Color.rgb(28, 24, 12), 4f); canvas.drawLine(14f, 43f, 146f, 43f, outP)
        // Ruedas
        for (wx in listOf(38f, 118f)) {
            fill(fillP, Color.rgb(30, 30, 34)); canvas.drawCircle(wx, 48f, 19f, fillP)
            fill(fillP, Color.rgb(170, 178, 186)); canvas.drawCircle(wx, 48f, 8f, fillP)
            fill(fillP, Color.rgb(60, 64, 70)); canvas.drawCircle(wx, 48f, 3f, fillP)
        }
        canvas.restore()
    }

    private fun quadPoint(x0: Float, y0: Float, cx: Float, cy: Float, x1: Float, y1: Float, t: Float): Pair<Float, Float> {
        val u = 1f - t
        return Pair(u * u * x0 + 2f * u * t * cx + t * t * x1, u * u * y0 + 2f * u * t * cy + t * t * y1)
    }

    // ------------------------------------------------------------------ 2. Montaña

    private fun drawMountain(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 440f,
            intArrayOf(Color.rgb(7, 20, 42), Color.rgb(18, 53, 84), Color.rgb(46, 96, 128), Color.rgb(232, 154, 99)),
            floatArrayOf(0f, 0.38f, 0.74f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 445f, p)
        p.shader = LinearGradient(0f, 445f, 0f, 600f, intArrayOf(Color.rgb(14, 42, 60), Color.rgb(7, 20, 32)), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 444f, 1000f, 600f, p)
        p.shader = null

        // Estrellas
        for ((sx, sy, sa) in stars) {
            if (sy > 0.5f) continue
            p.color = Color.argb((60 + sa * 150).toInt(), 255, 255, 255)
            canvas.drawCircle(sx * 1000f, sy * 600f, 1.2f + sa * 1.8f, p)
        }

        // Sol naciente
        fill(p, Color.argb(28, 255, 196, 120)); canvas.drawCircle(765f, 400f, 175f, p)
        fill(p, Color.argb(48, 255, 204, 130)); canvas.drawCircle(765f, 400f, 118f, p)
        fill(p, Color.rgb(255, 210, 150)); canvas.drawCircle(765f, 400f, 58f, p)

        // Cordillera lejana
        val far = Path().apply {
            moveTo(-20f, 445f); lineTo(80f, 330f); lineTo(160f, 372f); lineTo(270f, 250f); lineTo(350f, 342f)
            lineTo(450f, 292f); lineTo(560f, 378f); lineTo(680f, 282f); lineTo(760f, 352f); lineTo(860f, 304f)
            lineTo(960f, 368f); lineTo(1020f, 445f); close()
        }
        fill(p, Color.rgb(43, 82, 116)); canvas.drawPath(far, p)
        snowCap(canvas, 270f, 250f, 42f)
        snowCap(canvas, 680f, 282f, 34f)
        snowCap(canvas, 450f, 292f, 28f)
        snowCap(canvas, 860f, 304f, 26f)

        // Cordillera media
        val mid = Path().apply {
            moveTo(-20f, 475f); lineTo(110f, 382f); lineTo(220f, 438f); lineTo(345f, 348f); lineTo(470f, 458f)
            lineTo(600f, 388f); lineTo(725f, 468f); lineTo(870f, 398f); lineTo(1020f, 472f); lineTo(1020f, 600f)
            lineTo(-20f, 600f); close()
        }
        fill(p, Color.rgb(28, 62, 90)); canvas.drawPath(mid, p)
        snowCap(canvas, 345f, 348f, 34f)
        snowCap(canvas, 600f, 388f, 26f)

        // Colina en primer plano
        val near = Path().apply {
            moveTo(-20f, 545f); cubicTo(180f, 495f, 330f, 535f, 470f, 540f)
            cubicTo(640f, 500f, 820f, 545f, 1020f, 520f); lineTo(1020f, 600f); lineTo(-20f, 600f); close()
        }
        fill(p, Color.rgb(13, 37, 54)); canvas.drawPath(near, p)

        // Pinos
        pine(canvas, 62f, 566f, 150f)
        pine(canvas, 136f, 548f, 104f)
        pine(canvas, 292f, 552f, 88f)
        pine(canvas, 868f, 544f, 100f)
        pine(canvas, 936f, 562f, 150f)
        pine(canvas, 812f, 534f, 70f)
    }

    private fun snowCap(canvas: Canvas, peakX: Float, peakY: Float, spread: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path().apply {
            moveTo(peakX, peakY)
            lineTo(peakX + spread, peakY + spread * 0.72f)
            lineTo(peakX + spread * 0.42f, peakY + spread * 0.50f)
            lineTo(peakX + spread * 0.08f, peakY + spread * 0.78f)
            lineTo(peakX - spread * 0.24f, peakY + spread * 0.52f)
            lineTo(peakX - spread * 0.58f, peakY + spread * 0.72f)
            close()
        }
        fill(p, Color.argb(225, 226, 239, 247)); canvas.drawPath(path, p)
    }

    private fun pine(canvas: Canvas, x: Float, baseY: Float, height: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fill(p, Color.rgb(6, 18, 28))
        canvas.drawRect(x - height * 0.035f, baseY - height * 0.10f, x + height * 0.035f, baseY, p)
        val w = height * 0.34f
        for (level in 0..2) {
            val top = baseY - height + level * height * 0.20f
            val bottom = top + height * 0.42f
            val half = w * (0.55f + level * 0.22f)
            val tri = Path().apply { moveTo(x, top); lineTo(x + half, bottom); lineTo(x - half, bottom); close() }
            canvas.drawPath(tri, p)
        }
        // Nieve en la copa
        fill(p, Color.argb(150, 200, 228, 240))
        val triSnow = Path().apply {
            moveTo(x, baseY - height)
            lineTo(x + w * 0.20f, baseY - height + height * 0.13f)
            lineTo(x - w * 0.20f, baseY - height + height * 0.13f)
            close()
        }
        canvas.drawPath(triSnow, p)
    }

    // ------------------------------------------------------------------ 3. Ciudad

    private fun drawCity(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 480f,
            intArrayOf(Color.rgb(5, 8, 23), Color.rgb(16, 19, 58), Color.rgb(43, 26, 82), Color.rgb(94, 34, 99)),
            floatArrayOf(0f, 0.45f, 0.8f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 482f, p)
        p.shader = LinearGradient(0f, 482f, 0f, 600f, intArrayOf(Color.rgb(11, 13, 30), Color.rgb(3, 4, 10)), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 482f, 1000f, 600f, p)
        p.shader = null

        // Estrellas
        for ((sx, sy, sa) in stars) {
            p.color = Color.argb((50 + sa * 170).toInt(), 230, 238, 255)
            canvas.drawCircle(sx * 1000f, sy * 600f * 0.55f, 1.0f + sa * 1.6f, p)
        }
        // Luna
        fill(p, Color.rgb(246, 233, 207)); canvas.drawCircle(838f, 86f, 36f, p)
        fill(p, Color.rgb(17, 20, 56)); canvas.drawCircle(852f, 78f, 32f, p)

        // Skyline lejano
        val rnd = Random(42)
        var x = -10f
        while (x < 1010f) {
            val bw = 26f + rnd.nextFloat() * 44f
            val bh = 90f + rnd.nextFloat() * 150f
            fill(p, Color.rgb(20, 26, 63))
            canvas.drawRect(x, 478f - bh, x + bw, 482f, p)
            x += bw + 2f
        }
        // Skyline cercano con ventanas
        x = -16f
        val windowColors = intArrayOf(Color.rgb(255, 217, 122), Color.rgb(111, 230, 255), Color.rgb(255, 111, 181), Color.rgb(255, 243, 207))
        while (x < 1020f) {
            val bw = 52f + rnd.nextFloat() * 46f
            val bh = 120f + rnd.nextFloat() * 230f
            val top = 486f - bh
            fill(p, if (rnd.nextFloat() > 0.5f) Color.rgb(10, 15, 36) else Color.rgb(13, 19, 44))
            canvas.drawRect(x, top, x + bw, 486f, p)
            // Antena
            if (bh > 280f && rnd.nextFloat() > 0.4f) {
                line(p, Color.rgb(30, 40, 80), 2.5f)
                canvas.drawLine(x + bw / 2f, top, x + bw / 2f, top - 34f, p)
                fill(p, Color.rgb(255, 80, 110)); canvas.drawCircle(x + bw / 2f, top - 36f, 3f, p)
            }
            // Ventanas
            val cols = (bw / 13f).toInt()
            val rows = (bh / 17f).toInt()
            for (r in 0 until rows) for (c in 0 until cols) {
                if (rnd.nextFloat() < 0.36f) {
                    val wx = x + 6f + c * 11.5f
                    val wy = top + 9f + r * 15f
                    if (wx + 6f < x + bw - 3f && wy + 8f < 478f) {
                        fill(p, windowColors[(rnd.nextFloat() * windowColors.size).toInt()])
                        p.alpha = 120 + (rnd.nextFloat() * 130).toInt()
                        canvas.drawRect(wx, wy, wx + 6.5f, wy + 8.5f, p)
                        p.alpha = 255
                    }
                }
            }
            x += bw + 4f + rnd.nextFloat() * 12f
        }

        // Resplandor neón del horizonte
        p.shader = LinearGradient(0f, 0f, 1000f, 0f, intArrayOf(0x00FF4FA3, 0xCCFF4FA3.toInt(), 0xCC3DE0FF.toInt(), 0x003DE0FF), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 468f, 1000f, 478f, p)
        p.shader = null
        fill(p, Color.argb(28, 255, 79, 163)); canvas.drawRect(0f, 446f, 500f, 470f, p)
        fill(p, Color.argb(28, 61, 224, 255)); canvas.drawRect(500f, 446f, 1000f, 470f, p)

        // Calle en perspectiva
        for (i in -8..8) {
            val bx = 500f + i * 95f
            line(p, Color.argb(70, 80, 110, 190), 2f)
            canvas.drawLine(500f, 486f, bx, 600f, p)
        }
        // Reflejos verticales de neón
        for ((rx, color) in listOf(150f to Color.rgb(255, 79, 163), 420f to Color.rgb(61, 224, 255), 700f to Color.rgb(255, 79, 163), 880f to Color.rgb(61, 224, 255))) {
            p.shader = LinearGradient(0f, 486f, 0f, 600f, intArrayOf(Color.argb(90, Color.red(color), Color.green(color), Color.blue(color)), Color.argb(0, 0, 0, 0)), null, Shader.TileMode.CLAMP)
            canvas.drawRect(rx - 14f, 486f, rx + 14f, 600f, p)
            p.shader = null
        }
    }

    // ------------------------------------------------------------------ 4. Piezas de coche

    private fun drawParts(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 1000f, 600f, intArrayOf(Color.rgb(46, 51, 57), Color.rgb(25, 28, 33), Color.rgb(12, 14, 17)), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 600f, p)
        p.shader = null

        // Franjas de peligro muy suaves
        line(p, Color.argb(14, 255, 138, 42), 44f)
        canvas.drawLine(-40f, 610f, 420f, -20f, p)
        canvas.drawLine(70f, 640f, 530f, 10f, p)
        // Líneas técnicas
        line(p, Color.argb(22, 255, 255, 255), 1.5f)
        for (gx in 0..1000 step 100) canvas.drawLine(gx.toFloat(), 0f, gx.toFloat(), 600f, p)
        for (gy in 0..600 step 100) canvas.drawLine(0f, gy.toFloat(), 1000f, gy.toFloat(), p)

        // Engranaje grande
        val gear1 = gearPath(148f, 138f, 108f, 82f, 12)
        fill(p, Color.rgb(64, 71, 78)); canvas.drawPath(gear1, p)
        line(p, Color.rgb(98, 108, 118), 4f); canvas.drawPath(gear1, p)
        fill(p, Color.rgb(26, 30, 34)); canvas.drawCircle(148f, 138f, 42f, p)
        line(p, Color.rgb(255, 138, 42), 6f); canvas.drawCircle(148f, 138f, 56f, p)
        // Engranaje pequeño
        val gear2 = gearPath(280f, 246f, 54f, 40f, 9)
        fill(p, Color.rgb(48, 54, 60)); canvas.drawPath(gear2, p)
        line(p, Color.rgb(255, 138, 42), 3f); canvas.drawPath(gear2, p)
        fill(p, Color.rgb(18, 21, 24)); canvas.drawCircle(280f, 246f, 18f, p)

        // Disco de freno
        val dcx = 792f; val dcy = 300f
        fill(p, Color.rgb(56, 62, 68)); canvas.drawCircle(dcx, dcy, 184f, p)
        line(p, Color.rgb(20, 23, 27), 12f); canvas.drawCircle(dcx, dcy, 180f, p)
        p.shader = RadialGradient(dcx - 40f, dcy - 50f, 230f, intArrayOf(Color.rgb(88, 98, 108), Color.rgb(54, 60, 67), Color.rgb(36, 41, 47)), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
        canvas.drawCircle(dcx, dcy, 152f, p)
        p.shader = null
        line(p, Color.argb(120, 160, 172, 184), 2.5f); canvas.drawCircle(dcx, dcy, 150f, p)
        // Taladros y ranuras
        fill(p, Color.rgb(20, 23, 27))
        for (i in 0 until 20) {
            val a = Math.toRadians(i * 18.0)
            canvas.drawCircle(dcx + cos(a).toFloat() * 104f, dcy + sin(a).toFloat() * 104f, 8f, p)
        }
        line(p, Color.rgb(24, 27, 31), 5f)
        for (i in 0 until 8) {
            val a = (i * 45 + 20).toDouble()
            canvas.drawArc(RectF(dcx - 134f, dcy - 134f, dcx + 134f, dcy + 134f), a.toFloat(), 24f, false, p)
        }
        // Buje
        fill(p, Color.rgb(43, 48, 54)); canvas.drawCircle(dcx, dcy, 64f, p)
        line(p, Color.rgb(100, 112, 124), 4f); canvas.drawCircle(dcx, dcy, 62f, p)
        fill(p, Color.rgb(16, 18, 22)); canvas.drawCircle(dcx, dcy, 26f, p)
        fill(p, Color.rgb(122, 134, 146))
        for (i in 0 until 5) {
            val a = Math.toRadians(i * 72.0 - 90.0)
            canvas.drawCircle(dcx + cos(a).toFloat() * 44f, dcy + sin(a).toFloat() * 44f, 8f, p)
        }

        // Pistón y biela
        canvas.save()
        canvas.translate(420f, 468f)
        canvas.rotate(-24f)
        line(p, Color.rgb(60, 67, 74), 30f)
        canvas.drawLine(0f, -60f, 0f, 70f, p)
        line(p, Color.rgb(150, 162, 174), 7f)
        canvas.drawLine(-6f, -56f, -6f, 66f, p)
        fill(p, Color.rgb(52, 58, 64)); canvas.drawCircle(0f, 82f, 38f, p)
        line(p, Color.rgb(140, 152, 164), 4f); canvas.drawCircle(0f, 82f, 36f, p)
        fill(p, Color.rgb(20, 23, 27)); canvas.drawCircle(0f, 82f, 16f, p)
        p.shader = LinearGradient(-50f, 0f, 50f, 0f, intArrayOf(Color.rgb(96, 106, 116), Color.rgb(170, 180, 190), Color.rgb(76, 85, 94)), null, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(RectF(-50f, -146f, 50f, -62f), 12f, 12f, p)
        p.shader = null
        line(p, Color.rgb(30, 34, 39), 4f)
        canvas.drawLine(-48f, -128f, 48f, -128f, p)
        canvas.drawLine(-48f, -114f, 48f, -114f, p)
        canvas.drawLine(-48f, -100f, 48f, -100f, p)
        fill(p, Color.rgb(25, 29, 33)); canvas.drawCircle(0f, -86f, 14f, p)
        canvas.restore()

        // Tuercas hexagonales
        hexNut(canvas, 486f, 96f, 42f)
        hexNut(canvas, 918f, 520f, 46f)

        // Línea de acento
        line(p, Color.argb(110, 255, 138, 42), 6f)
        canvas.drawLine(560f, 590f, 1000f, 420f, p)
    }

    private fun gearPath(cx: Float, cy: Float, rOut: Float, rIn: Float, teeth: Int): Path {
        val path = Path()
        val step = (2.0 * PI / teeth).toFloat()
        for (i in 0 until teeth) {
            val a = i * step
            val pts = listOf(
                polar(cx, cy, rIn, a - step * 0.30f), polar(cx, cy, rIn, a - step * 0.17f),
                polar(cx, cy, rOut, a - step * 0.11f), polar(cx, cy, rOut, a + step * 0.11f),
                polar(cx, cy, rIn, a + step * 0.17f), polar(cx, cy, rIn, a + step * 0.30f)
            )
            if (i == 0) path.moveTo(pts[0].first, pts[0].second) else path.lineTo(pts[0].first, pts[0].second)
            for (k in 1 until pts.size) path.lineTo(pts[k].first, pts[k].second)
        }
        path.close()
        return path
    }

    private fun polar(cx: Float, cy: Float, r: Float, angle: Float): Pair<Float, Float> =
        Pair(cx + cos(angle) * r, cy + sin(angle) * r)

    private fun hexNut(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = Path()
        for (i in 0 until 6) {
            val a = Math.toRadians(i * 60.0 + 15.0)
            val px = cx + cos(a).toFloat() * r
            val py = cy + sin(a).toFloat() * r
            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
        }
        path.close()
        fill(p, Color.rgb(58, 65, 71)); canvas.drawPath(path, p)
        line(p, Color.rgb(110, 122, 134), 4f); canvas.drawPath(path, p)
        fill(p, Color.rgb(18, 21, 24)); canvas.drawCircle(cx, cy, r * 0.42f, p)
        line(p, Color.rgb(100, 112, 124), 3f); canvas.drawCircle(cx, cy, r * 0.42f, p)
    }

    // ------------------------------------------------------------------ 5. Femenino

    private fun drawFeminine(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 1000f, 600f,
            intArrayOf(Color.rgb(250, 221, 234), Color.rgb(243, 189, 214), Color.rgb(221, 149, 188), Color.rgb(196, 119, 163)),
            floatArrayOf(0f, 0.4f, 0.8f, 1f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 600f, p)
        p.shader = null

        // Bokeh suave
        val rnd = Random(9)
        repeat(18) {
            val cx = rnd.nextFloat() * 1000f; val cy = rnd.nextFloat() * 600f; val r = 30f + rnd.nextFloat() * 90f
            p.color = if (rnd.nextFloat() > 0.5f) Color.argb(26, 255, 255, 255) else Color.argb(24, 255, 220, 238)
            canvas.drawCircle(cx, cy, r, p)
        }
        // Ondas suaves
        line(p, Color.argb(80, 255, 255, 255), 4f)
        canvas.drawPath(Path().apply { moveTo(-20f, 520f); cubicTo(200f, 440f, 360f, 600f, 600f, 520f); cubicTo(760f, 470f, 900f, 540f, 1020f, 480f) }, p)
        line(p, Color.argb(55, 255, 255, 255), 3f)
        canvas.drawPath(Path().apply { moveTo(-20f, 560f); cubicTo(240f, 500f, 420f, 620f, 660f, 555f); cubicTo(820f, 520f, 920f, 570f, 1020f, 530f) }, p)

        // Flores
        flower(canvas, 86f, 505f, 96f, Color.argb(210, 255, 255, 255), Color.rgb(255, 224, 130), 6)
        flower(canvas, 906f, 104f, 80f, Color.argb(220, 255, 240, 246), Color.rgb(255, 213, 79), 7)
        flower(canvas, 858f, 522f, 56f, Color.argb(225, 255, 156, 196), Color.rgb(255, 243, 196), 6)
        flower(canvas, 150f, 112f, 48f, Color.argb(205, 255, 255, 255), Color.rgb(255, 170, 200), 5)
        flower(canvas, 700f, 78f, 34f, Color.argb(190, 255, 214, 232), Color.rgb(255, 240, 170), 5)
        flower(canvas, 528f, 566f, 40f, Color.argb(170, 255, 255, 255), Color.rgb(255, 205, 225), 6)

        // Corazones
        heart(canvas, 330f, 86f, 30f, Color.argb(120, 255, 255, 255))
        heart(canvas, 722f, 470f, 38f, Color.argb(160, 255, 120, 176))
        heart(canvas, 628f, 138f, 22f, Color.argb(125, 255, 255, 255))
        heart(canvas, 250f, 520f, 28f, Color.argb(135, 255, 120, 176))
        heart(canvas, 416f, 420f, 18f, Color.argb(110, 255, 255, 255))

        // Destellos
        sparkle(canvas, 250f, 180f, 16f, Color.argb(200, 255, 255, 255))
        sparkle(canvas, 760f, 200f, 12f, Color.argb(190, 255, 255, 255))
        sparkle(canvas, 950f, 330f, 14f, Color.argb(170, 255, 255, 255))
        sparkle(canvas, 60f, 300f, 12f, Color.argb(180, 255, 255, 255))
        sparkle(canvas, 580f, 300f, 10f, Color.argb(150, 255, 255, 255))
    }

    private fun flower(canvas: Canvas, cx: Float, cy: Float, r: Float, petal: Int, center: Int, petals: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fill(p, petal)
        for (k in 0 until petals) {
            val a = k * 2.0 * PI / petals
            canvas.drawCircle(cx + cos(a).toFloat() * r * 0.55f, cy + sin(a).toFloat() * r * 0.55f, r * 0.48f, p)
        }
        val c = Paint(Paint.ANTI_ALIAS_FLAG)
        fill(c, center); canvas.drawCircle(cx, cy, r * 0.30f, c)
        c.color = Color.argb(90, 255, 255, 255); c.style = Paint.Style.STROKE; c.strokeWidth = r * 0.04f
        canvas.drawCircle(cx, cy, r * 0.20f, c)
    }

    private fun heart(canvas: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fill(p, color)
        val path = Path().apply {
            moveTo(cx, cy + s * 0.9f)
            cubicTo(cx - s * 1.7f, cy - s * 0.1f, cx - s * 0.85f, cy - s * 1.05f, cx, cy - s * 0.32f)
            cubicTo(cx + s * 0.85f, cy - s * 1.05f, cx + s * 1.7f, cy - s * 0.1f, cx, cy + s * 0.9f)
            close()
        }
        canvas.drawPath(path, p)
    }

    private fun sparkle(canvas: Canvas, cx: Float, cy: Float, len: Float, color: Int) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        line(p, color, 3.5f)
        canvas.drawLine(cx - len, cy, cx + len, cy, p)
        canvas.drawLine(cx, cy - len, cx, cy + len, p)
        line(p, color, 2f)
        val d = len * 0.45f
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, p)
        canvas.drawLine(cx - d, cy + d, cx + d, cy - d, p)
    }

    // ------------------------------------------------------------------ 6. Personalizable (fondo por defecto)

    private fun drawCustom(canvas: Canvas) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 1000f, 600f, intArrayOf(Color.rgb(11, 37, 43), Color.rgb(19, 67, 73), Color.rgb(10, 30, 36)), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, 1000f, 600f, p)
        p.shader = null
        // Haces de luz
        line(p, Color.argb(16, 255, 255, 255), 90f)
        canvas.drawLine(120f, 640f, 620f, -40f, p)
        line(p, Color.argb(12, 255, 255, 255), 36f)
        canvas.drawLine(260f, 640f, 760f, -40f, p)

        // Aros decorativos con el color de acento
        val accent = theme.accent
        line(p, Color.argb(36, Color.red(accent), Color.green(accent), Color.blue(accent)), 28f)
        canvas.drawCircle(830f, 290f, 230f, p)
        line(p, Color.argb(26, Color.red(accent), Color.green(accent), Color.blue(accent)), 16f)
        canvas.drawCircle(830f, 290f, 160f, p)
        canvas.drawCircle(80f, 540f, 170f, p)

        // Malla de puntos
        fill(p, Color.argb(22, 255, 255, 255))
        for (gx in 40..960 step 80) for (gy in 40..560 step 80) canvas.drawCircle(gx.toFloat(), gy.toFloat(), 2.4f, p)
    }
}
