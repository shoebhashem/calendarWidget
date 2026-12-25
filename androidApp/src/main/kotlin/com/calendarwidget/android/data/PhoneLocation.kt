package com.calendarwidget.android.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.calendarwidget.shared.sky.Place
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.round
import kotlin.time.Duration.Companion.seconds

/** The phone's approximate location, only read while the app is open. */
class PhoneLocation(private val context: Context) {
    private val manager = context.getSystemService(LocationManager::class.java)

    private fun allowed() =
        ContextCompat.checkSelfPermission(context, PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Null when it isn't allowed, or when location is turned off on the phone. */
    @SuppressLint("MissingPermission")
    suspend fun current(): Place? {
        if (!allowed() || !LocationManagerCompat.isLocationEnabled(manager)) return null
        val providers = manager.getProviders(true)
        val last = providers.mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        if (last != null && System.currentTimeMillis() - last.time < FRESH_MS) return last.toPlace()
        // GPS needs the exact location permission, which this app doesn't ask for.
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER).firstOrNull { it in providers }
        val found = provider?.let { withTimeoutOrNull(15.seconds) { request(it) } }
        return (found ?: last)?.toPlace()
    }

    @SuppressLint("MissingPermission")
    private suspend fun request(provider: String): Location? = suspendCancellableCoroutine { waiting ->
        val signal = CancellationSignal()
        waiting.invokeOnCancellation { signal.cancel() }
        LocationManagerCompat.getCurrentLocation(manager, provider, signal, ContextCompat.getMainExecutor(context)) {
            if (waiting.isActive) waiting.resume(it)
        }
    }

    /** Rounded to about ten kilometres, so moving around town doesn't fetch the weather again. */
    private fun Location.toPlace() = Place("", round(latitude * 10) / 10, round(longitude * 10) / 10)

    companion object {
        const val PERMISSION = Manifest.permission.ACCESS_COARSE_LOCATION
        private const val FRESH_MS = 60 * 60 * 1000L
    }
}
