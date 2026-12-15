package com.mcad.carlauncher

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class WeatherData(
    val tempC: Double,
    val feelsC: Double,
    val humidity: Int,
    val windKmh: Double,
    val code: Int,
    val isDay: Boolean,
    val place: String,
    val updatedAt: Long
) {
    val description: String get() = WeatherCodes.describe(code)
    val icon: String get() = WeatherCodes.icon(code, isDay)
}

data class CityPreset(val name: String, val latitude: Double, val longitude: Double)

object WeatherCodes {
    fun describe(code: Int): String = when (code) {
        0 -> "Despejado"
        1 -> "Mayormente despejado"
        2 -> "Parcialmente nublado"
        3 -> "Nublado"
        45, 48 -> "Niebla"
        51, 53, 55 -> "Llovizna"
        56, 57 -> "Llovizna helada"
        61, 63 -> "Lluvia"
        65 -> "Lluvia fuerte"
        66, 67 -> "Lluvia helada"
        71, 73, 75, 77 -> "Nieve"
        80, 81 -> "Chubascos"
        82 -> "Chubascos fuertes"
        85, 86 -> "Chubascos de nieve"
        95 -> "Tormenta"
        96, 99 -> "Tormenta con granizo"
        else -> "Tiempo variable"
    }

    fun icon(code: Int, isDay: Boolean): String = when (code) {
        0 -> if (isDay) "☀" else "☾"
        1, 2 -> if (isDay) "⛅" else "☁"
        3 -> "☁"
        45, 48 -> "≡"
        51, 53, 55, 56, 57 -> "☂"
        61, 63, 65, 66, 67, 80, 81, 82 -> "☂"
        71, 73, 75, 77, 85, 86 -> "❄"
        95, 96, 99 -> "⚡"
        else -> if (isDay) "☀" else "☾"
    }
}

/**
 * Clima actual mediante Open-Meteo (sin clave API). Guarda el último dato en disco para mostrarlo sin conexión.
 */
class WeatherRepository(private val context: Context, private val onUpdate: () -> Unit) {
    private val prefs = context.getSharedPreferences("mcad_weather", Context.MODE_PRIVATE)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var data: WeatherData? = loadCache()
        private set
    @Volatile var fetching: Boolean = false
        private set
    @Volatile var lastError: String? = null
        private set

    val cities = listOf(
        CityPreset("Madrid", 40.4168, -3.7038),
        CityPreset("Barcelona", 41.3874, 2.1686),
        CityPreset("Valencia", 39.4699, -0.3763),
        CityPreset("Sevilla", 37.3891, -5.9845),
        CityPreset("Málaga", 36.7213, -4.4214),
        CityPreset("Bilbao", 43.2630, -2.9350),
        CityPreset("Zaragoza", 41.6488, -0.8891),
        CityPreset("Murcia", 37.9922, -1.1307),
        CityPreset("Alicante", 38.3452, -0.4815),
        CityPreset("Vigo", 42.2406, -8.7207),
        CityPreset("Granada", 37.1773, -3.5986),
        CityPreset("Valladolid", 41.6523, -4.7245),
        CityPreset("A Coruña", 43.3623, -8.4115),
        CityPreset("Palma", 39.5696, 2.6502),
        CityPreset("Las Palmas", 28.1235, -15.4363),
        CityPreset("Santa Cruz de Tenerife", 28.4636, -16.2518),
        CityPreset("Santander", 43.4623, -3.8100),
        CityPreset("Salamanca", 40.9701, -5.6635)
    )

    fun useGps(): Boolean = prefs.getBoolean("use_gps", false)
    fun placeName(): String = prefs.getString("city", "Madrid") ?: "Madrid"
    fun latitude(): Double = prefs.getString("lat", null)?.toDoubleOrNull() ?: 40.4168
    fun longitude(): Double = prefs.getString("lon", null)?.toDoubleOrNull() ?: -3.7038

    fun configure(useGps: Boolean, city: String, lat: Double, lon: Double) {
        prefs.edit().putBoolean("use_gps", useGps).putString("city", city).putString("lat", lat.toString()).putString("lon", lon.toString())
            .remove("cache").apply()
        data = null
        lastError = null
        refreshIfNeeded(null, null, force = true)
    }

    /** Lanza una actualización si los datos tienen más de 10 minutos o si force=true. */
    fun refreshIfNeeded(gpsLat: Double?, gpsLon: Double?, force: Boolean = false) {
        val cached = data
        val age = if (cached == null) Long.MAX_VALUE else System.currentTimeMillis() - cached.updatedAt
        if (!force && fetching) return
        if (!force && cached != null && age < 10 * 60 * 1000L && !useGps()) return
        val useGpsNow = useGps()
        val lat: Double
        val lon: Double
        val place: String
        if (useGpsNow) {
            if (gpsLat == null || gpsLon == null) {
                if (cached == null) lastError = "Esperando señal GPS para el clima"
                return
            }
            lat = gpsLat; lon = gpsLon; place = "Mi ubicación"
        } else {
            lat = latitude(); lon = longitude(); place = placeName()
        }
        if (fetching) return
        fetching = true
        lastError = null
        Thread {
            var result: WeatherData? = null
            var error: String? = null
            try {
                val url = URL(String.format(Locale.US,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,relative_humidity_2m,apparent_temperature,is_day,weather_code,wind_speed_10m&timezone=auto",
                    lat, lon))
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 7000
                    readTimeout = 7000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "MCadCarLauncher/1.0")
                }
                try {
                    if (connection.responseCode !in 200..299) error("HTTP ${connection.responseCode}")
                    val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val current = JSONObject(body).getJSONObject("current")
                    result = WeatherData(
                        tempC = current.getDouble("temperature_2m"),
                        feelsC = current.optDouble("apparent_temperature", current.getDouble("temperature_2m")),
                        humidity = current.optInt("relative_humidity_2m", 0),
                        windKmh = current.optDouble("wind_speed_10m", 0.0),
                        code = current.optInt("weather_code", 0),
                        isDay = current.optInt("is_day", 1) == 1,
                        place = place,
                        updatedAt = System.currentTimeMillis()
                    )
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                error = e.localizedMessage ?: "Sin conexión"
            }
            if (result != null) {
                data = result
                prefs.edit().putString("cache", toJson(result!!)).apply()
            }
            lastError = error
            fetching = false
            mainHandler.post { onUpdate() }
        }.start()
    }

    private fun toJson(w: WeatherData): String = JSONObject().apply {
        put("tempC", w.tempC); put("feelsC", w.feelsC); put("humidity", w.humidity); put("windKmh", w.windKmh)
        put("code", w.code); put("isDay", w.isDay); put("place", w.place); put("updatedAt", w.updatedAt)
    }.toString()

    private fun loadCache(): WeatherData? = try {
        val raw = prefs.getString("cache", null) ?: return null
        val o = JSONObject(raw)
        WeatherData(
            tempC = o.getDouble("tempC"), feelsC = o.optDouble("feelsC", o.getDouble("tempC")),
            humidity = o.optInt("humidity", 0), windKmh = o.optDouble("windKmh", 0.0),
            code = o.optInt("code", 0), isDay = o.optBoolean("isDay", true),
            place = o.optString("place", "Madrid"), updatedAt = o.optLong("updatedAt", 0L)
        )
    } catch (_: Exception) { null }
}
