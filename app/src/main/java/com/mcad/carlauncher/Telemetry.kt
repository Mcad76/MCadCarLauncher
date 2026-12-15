package com.mcad.carlauncher

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/**
 * Centro de telemetría del launcher: posición, velocidad GPS, rumbo y satélites GNSS.
 * No simula datos: si no hay permiso, señal o proveedor, los campos quedan vacíos.
 */
class TelemetryRepository(private val context: Context, private val onChange: () -> Unit) : LocationListener {
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile var speedKmh: Float? = null
        private set
    @Volatile var latitude: Double? = null
        private set
    @Volatile var longitude: Double? = null
        private set
    @Volatile var accuracyM: Float? = null
        private set
    @Volatile var headingDeg: Float? = null
        private set
    @Volatile var lastFixMs: Long = 0L
        private set
    @Volatile var satellitesUsed: Int = 0
        private set
    @Volatile var satellitesInView: Int = 0
        private set
    @Volatile var gpsEnabled: Boolean = false
        private set
    @Volatile var started: Boolean = false
        private set
    @Volatile private var gnssRegistered = false

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private val gnssCallback = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            for (i in 0 until status.satelliteCount) if (status.usedInFix(i)) used++
            satellitesUsed = used
            satellitesInView = status.satelliteCount
            notifyChange()
        }

        override fun onFirstFix(ttffMillis: Int) { notifyChange() }

        override fun onStopped() {
            satellitesUsed = 0
            notifyChange()
        }
    }

    private fun notifyChange() {
        if (Looper.myLooper() == Looper.getMainLooper()) onChange() else mainHandler.post { onChange() }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (!hasPermission()) return
        gpsEnabled = runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)
        if (started) return
        started = true
        runCatching {
            if (!gnssRegistered) {
                if (Build.VERSION.SDK_INT >= 30) locationManager.registerGnssStatusCallback(gnssCallback, mainHandler)
                else {
                    @Suppress("DEPRECATION")
                    locationManager.registerGnssStatusCallback(gnssCallback)
                }
                gnssRegistered = true
            }
        }
        runCatching {
            locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, this, Looper.getMainLooper())
            if (locationManager.allProviders.contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10000L, 0f, this, Looper.getMainLooper())
            }
        }
        runCatching {
            locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: locationManager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }.getOrNull()?.let { last ->
            // Solo se usa como referencia inicial de posición; la velocidad y el fix se esperan del GPS real.
            if (latitude == null) {
                latitude = last.latitude
                longitude = last.longitude
                accuracyM = if (last.hasAccuracy()) last.accuracy else null
            }
        }
    }

    fun stop() {
        if (started) runCatching { locationManager.removeUpdates(this) }
        if (gnssRegistered) runCatching {
            if (Build.VERSION.SDK_INT >= 30) locationManager.unregisterGnssStatusCallback(gnssCallback)
            else {
                @Suppress("DEPRECATION")
                locationManager.unregisterGnssStatusCallback(gnssCallback)
            }
        }
        gnssRegistered = false
        started = false
        satellitesUsed = 0
        speedKmh = null
        notifyChange()
    }

    override fun onLocationChanged(location: Location) {
        val now = System.currentTimeMillis()
        latitude = location.latitude
        longitude = location.longitude
        accuracyM = if (location.hasAccuracy()) location.accuracy else accuracyM
        val isGps = location.provider == LocationManager.GPS_PROVIDER
        if (isGps) {
            lastFixMs = now
            speedKmh = if (location.hasSpeed()) location.speed * 3.6f else null
            if (location.hasBearing() && (!location.hasSpeed() || location.speed > 0.5f)) headingDeg = location.bearing
        }
        gpsEnabled = runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(gpsEnabled)
        notifyChange()
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

    override fun onProviderEnabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) { gpsEnabled = true; notifyChange() }
    }

    override fun onProviderDisabled(provider: String) {
        if (provider == LocationManager.GPS_PROVIDER) { gpsEnabled = false; notifyChange() }
    }

    val hasRecentFix: Boolean
        get() = lastFixMs > 0L && System.currentTimeMillis() - lastFixMs < 15000L

    fun fixAgeSeconds(): Long = if (lastFixMs <= 0L) -1L else (System.currentTimeMillis() - lastFixMs) / 1000L
}
