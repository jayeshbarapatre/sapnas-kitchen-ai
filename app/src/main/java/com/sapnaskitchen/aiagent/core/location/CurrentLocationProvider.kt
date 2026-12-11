package com.sapnaskitchen.aiagent.core.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/** One-shot device location, used only when the owner taps "Use current location". */
@Singleton
class CurrentLocationProvider @Inject constructor(@ApplicationContext private val context: Context) {

    sealed interface Result {
        data class Found(val latitude: Double, val longitude: Double, val accuracyMeters: Float) : Result
        data object PermissionMissing : Result
        data object LocationDisabled : Result
        data object Unavailable : Result
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun current(): Result {
        if (!hasPermission()) return Result.PermissionMissing
        val lm = context.getSystemService(LocationManager::class.java) ?: return Result.Unavailable
        if (!LocationManagerCompat.isLocationEnabled(lm)) return Result.LocationDisabled
        val provider = when {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) -> LocationManager.GPS_PROVIDER
            lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER) -> LocationManager.NETWORK_PROVIDER
            else -> return Result.LocationDisabled
        }
        val location: Location? = withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                LocationManagerCompat.getCurrentLocation(lm, provider, signal, Executors.newSingleThreadExecutor()) { loc ->
                    if (cont.isActive) cont.resume(loc)
                }
            }
        }
        return location?.let { Result.Found(it.latitude, it.longitude, it.accuracy) } ?: Result.Unavailable
    }
}
