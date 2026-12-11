package com.sapnaskitchen.aiagent.features.settings.form

import com.sapnaskitchen.aiagent.core.location.CurrentLocationProvider
import java.util.Locale

/** Fills pickup coordinates from the device location; returns the updated form and a message. */
suspend fun fillPickupFromLocation(provider: CurrentLocationProvider, form: OwnerForm): Pair<OwnerForm, String> =
    when (val r = provider.current()) {
        is CurrentLocationProvider.Result.Found -> form.copy(
            pickupLat = String.format(Locale.US, "%.6f", r.latitude),
            pickupLng = String.format(Locale.US, "%.6f", r.longitude),
        ) to "Location filled (accuracy ±${r.accuracyMeters.toInt()} m). Save to keep it."
        CurrentLocationProvider.Result.PermissionMissing -> form to "Location permission was not granted. You can enter coordinates manually."
        CurrentLocationProvider.Result.LocationDisabled -> form to "Turn on device location (GPS) and try again."
        CurrentLocationProvider.Result.Unavailable -> form to "Could not get a location fix. Try again outdoors or enter coordinates manually."
    }
