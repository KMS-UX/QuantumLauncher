package com.quantumos.optics.capture

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

/*
 * Where the unit is, from Android's own location service, for as long as CAM is in front. It uses the
 * access the Operator has given MAPS and SIGNAL. Without access, or without a fix, it reports nothing.
 */
class PositionSource(context: Context, private val onFix: (Fix) -> Unit) {
    private val app = context.applicationContext
    private val manager = app.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private val listener = object : LocationListener {
        override fun onLocationChanged(location: Location) = report(location)
        // Without these two, some Android versions crash when a provider is switched on or off.
        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
    }

    fun hasAccess(): Boolean = ACCESS.any {
        ContextCompat.checkSelfPermission(app, it) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    fun start() {
        stop()
        val lm = manager ?: return
        if (!hasAccess()) return
        val present = runCatching { lm.allProviders }.getOrDefault(emptyList())
        val chosen = if (LocationManager.FUSED_PROVIDER in present) listOf(LocationManager.FUSED_PROVIDER)
            else present.filter { it == LocationManager.GPS_PROVIDER || it == LocationManager.NETWORK_PROVIDER }
        for (provider in chosen) {
            runCatching {
                lm.getLastKnownLocation(provider)?.let { report(it) }
                lm.requestLocationUpdates(provider, 5_000L, 0f, listener, Looper.getMainLooper())
            }
        }
    }

    fun stop() {
        runCatching { manager?.removeUpdates(listener) }
    }

    private fun report(location: Location) {
        // A mock position is typed in, not measured, and without an accuracy it can't be judged.
        if (location.isMock || !location.hasAccuracy()) return
        val seaLevel = if (Build.VERSION.SDK_INT >= 34 && location.hasMslAltitude()) location.mslAltitudeMeters else null
        onFix(
            Fix(
                latitude = location.latitude,
                longitude = location.longitude,
                accuracyM = location.accuracy,
                altitudeM = seaLevel,
                measuredAtMs = location.elapsedRealtimeNanos / 1_000_000,
            )
        )
    }

    companion object {
        val ACCESS = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        fun nowMs(): Long = SystemClock.elapsedRealtime()
    }
}
