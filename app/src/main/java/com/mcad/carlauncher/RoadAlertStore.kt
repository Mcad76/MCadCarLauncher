package com.mcad.carlauncher

import android.content.Context
import org.json.JSONObject
import java.io.File
import kotlin.math.*

data class RoadAlert(val name: String, val type: String, val latitude: Double, val longitude: Double)

/** Importa GeoJSON Point; no descarga ni inventa alertas. */
class RoadAlertStore(private val context: Context) {
    private val file = File(context.filesDir, "road-alerts.json")
    private var alerts: List<RoadAlert> = emptyList()

    fun importGeoJson(text: String): Int {
        val root = JSONObject(text)
        val features = root.optJSONArray("features") ?: error("GeoJSON sin features")
        val parsed = mutableListOf<RoadAlert>()
        for (i in 0 until features.length()) {
            val f = features.optJSONObject(i) ?: continue
            val geometry = f.optJSONObject("geometry") ?: continue
            if (geometry.optString("type") != "Point") continue
            val coords = geometry.optJSONArray("coordinates") ?: continue
            if (coords.length() < 2) continue
            val props = f.optJSONObject("properties") ?: JSONObject()
            val type = props.optString("type", props.optString("category", "aviso")).lowercase()
            val name = props.optString("name", props.optString("description", type))
            parsed.add(RoadAlert(name, type, coords.getDouble(1), coords.getDouble(0)))
        }
        require(parsed.isNotEmpty()) { "No se encontraron puntos GeoJSON" }
        alerts = parsed
        file.writeText(text)
        return parsed.size
    }

    fun load(): Int {
        if (file.exists()) runCatching { importGeoJson(file.readText()) }
        return alerts.size
    }

    fun nearest(lat: Double, lon: Double, maxMeters: Double = 500.0): Pair<RoadAlert, Double>? =
        alerts.map { it to distance(lat, lon, it.latitude, it.longitude) }
            .filter { it.second <= maxMeters }.minByOrNull { it.second }

    fun count() = alerts.size

    private fun distance(a: Double, b: Double, c: Double, d: Double): Double {
        val r = 6371000.0
        val p1 = Math.toRadians(a)
        val p2 = Math.toRadians(c)
        val dp = Math.toRadians(c - a)
        val dl = Math.toRadians(d - b)
        val h = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
        return 2 * r * asin(sqrt(h.coerceIn(0.0, 1.0)))
    }
}
