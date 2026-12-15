package com.mcad.carlauncher

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

/** Lector raster offline de MBTiles. Las tiles deben estar previamente descargadas e importadas por el usuario. */
class OfflineMapView(context: Context) : View(context) {
    private var db: SQLiteDatabase? = null
    private var lat = 0.0
    private var lon = 0.0
    private var zoom = 13
    private var panX = 0f
    private var panY = 0f
    private var dragX = 0f
    private var dragY = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val marker = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(235, 45, 55); style = Paint.Style.FILL }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 32f; setShadowLayer(5f, 1f, 1f, Color.BLACK) }

    fun openMbTiles(path: String): Boolean {
        return runCatching {
            db?.close()
            val candidate = SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READONLY)
            val hasTiles = candidate.rawQuery("SELECT name FROM sqlite_master WHERE type='table' AND name='tiles'", null).use { it.moveToFirst() }
            require(hasTiles) { "El archivo no contiene la tabla MBTiles 'tiles'" }
            val format = runCatching {
                candidate.rawQuery("SELECT value FROM metadata WHERE name='format'", null).use { c -> if (c.moveToFirst()) c.getString(0).lowercase() else "" }
            }.getOrDefault("")
            require(format.isBlank() || format in setOf("png", "jpg", "jpeg", "webp")) { "El archivo parece contener teselas vectoriales; se necesita MBTiles raster PNG/JPEG/WebP" }
            db = candidate
            invalidate()
            true
        }.getOrElse { db?.close(); db = null; false }
    }
    fun hasMap() = db?.isOpen == true
    fun setLocation(latitude: Double, longitude: Double) { lat = latitude.coerceIn(-85.0,85.0); lon = longitude; invalidate() }
    fun setZoom(value: Int) { zoom = value.coerceIn(1,19); invalidate() }
    fun zoomBy(delta: Int) { setZoom(zoom + delta) }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawColor(Color.rgb(28, 38, 42))
        val database = db
        if (database == null || !database.isOpen) {
            canvas.drawText("IMPORTA UN ARCHIVO .MBTILES", 30f, height / 2f, label)
            canvas.drawText("Mapa raster offline · sin conexión", 30f, height / 2f + 48f, label)
            return
        }
        val n = 1 shl zoom
        val centerX = (lon + 180.0) / 360.0 * n
        val latRad = Math.toRadians(lat)
        val centerY = (1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / Math.PI) / 2.0 * n
        val tileSize = 256f * resources.displayMetrics.density
        val cols = ceil(width / tileSize).toInt() + 2
        val rows = ceil(height / tileSize).toInt() + 2
        val baseX = floor(centerX).toInt()
        val baseY = floor(centerY).toInt()
        val originX = width / 2f - ((centerX - baseX) * tileSize).toFloat() + panX
        val originY = height / 2f - ((centerY - baseY) * tileSize).toFloat() + panY
        for (dy in -rows..rows) for (dx in -cols..cols) {
            val x = baseX + dx
            val y = baseY + dy
            if (x !in 0 until n || y !in 0 until n) continue
            val tmsY = n - 1 - y
            val bitmap = runCatching {
                database.rawQuery("SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=?", arrayOf(zoom.toString(), x.toString(), tmsY.toString())).use { c ->
                    if (c.moveToFirst()) BitmapFactory.decodeByteArray(c.getBlob(0), 0, c.getBlob(0).size) else null
                }
            }.getOrNull()
            if (bitmap != null) {
                val left = originX + dx * tileSize
                val top = originY + dy * tileSize
                canvas.drawBitmap(bitmap, null, RectF(left, top, left + tileSize + 1, top + tileSize + 1), paint)
                bitmap.recycle()
            }
        }
        val cx = width / 2f + panX
        val cy = height / 2f + panY
        canvas.drawCircle(cx, cy, 13f, marker)
        canvas.drawCircle(cx, cy, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { dragX = event.x; dragY = event.y; return true }
            MotionEvent.ACTION_MOVE -> { panX += event.x - dragX; panY += event.y - dragY; dragX = event.x; dragY = event.y; invalidate(); return true }
            MotionEvent.ACTION_UP -> return true
        }
        return true
    }
}
