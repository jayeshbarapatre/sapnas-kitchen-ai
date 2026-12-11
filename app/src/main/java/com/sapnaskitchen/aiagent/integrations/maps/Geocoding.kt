package com.sapnaskitchen.aiagent.integrations.maps

import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.io.IOException
import javax.inject.Inject

/** Extracts coordinates from a shared location link or "lat,lng" text. Offline; no key needed. */
object LocationLinkParser {
    private val patterns = listOf(
        Regex("[?&](?:q|query|ll|destination|daddr)=(?:loc:)?(-?\\d{1,2}\\.\\d+)\\s*,\\s*(-?\\d{1,3}\\.\\d+)"),
        Regex("@(-?\\d{1,2}\\.\\d+),(-?\\d{1,3}\\.\\d+)"),
        Regex("!3d(-?\\d{1,2}\\.\\d+)!4d(-?\\d{1,3}\\.\\d+)"),
        Regex("geo:(-?\\d{1,2}\\.\\d+),(-?\\d{1,3}\\.\\d+)"),
        Regex("^\\s*(-?\\d{1,2}\\.\\d{3,})\\s*,\\s*(-?\\d{1,3}\\.\\d{3,})\\s*$"),
    )

    fun parse(text: String): Pair<Double, Double>? {
        val t = text.replace("%2C", ",", ignoreCase = true)
        for (p in patterns) {
            val m = p.find(t) ?: continue
            val lat = m.groupValues[1].toDoubleOrNull() ?: continue
            val lng = m.groupValues[2].toDoubleOrNull() ?: continue
            if (LocationRules.isValidCoordinate(lat, lng)) return lat to lng
        }
        return null
    }
}

sealed interface GeocodeResult {
    data class Found(val latitude: Double, val longitude: Double, val formattedAddress: String, val approximate: Boolean) : GeocodeResult
    data object NotFound : GeocodeResult
    data class Failed(val message: String) : GeocodeResult
}

/** Google Geocoding API lookup with the owner's key. The owner must still check the result with the customer. */
class GeocodingClient @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val endpoints: IntegrationEndpoints,
) {
    suspend fun geocode(address: String): GeocodeResult {
        val key = credentials.get(CredentialKey.MAPS_API_KEY) ?: return GeocodeResult.Failed("No Google Maps key saved. Enter coordinates or paste a location link instead.")
        val url = "${endpoints.googleMaps.trimEnd('/')}/maps/api/geocode/json".toHttpUrl().newBuilder()
            .addQueryParameter("address", address.take(300))
            .addQueryParameter("region", "in")
            .addQueryParameter("key", key)
            .build()
        val result = try {
            http.execute(Request.Builder().url(url).get().build())
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return GeocodeResult.Failed("No connection to Google Maps. Try again or enter coordinates.")
        }
        if (!result.isSuccessful) return GeocodeResult.Failed("Google Maps HTTP ${result.code}.")
        val json = parseJsonObject(result.body) ?: return GeocodeResult.Failed("Unreadable response from Google Maps.")
        return when (val status = json["status"]?.jsonPrimitive?.contentOrNull) {
            "OK" -> {
                val first = (json["results"] as? JsonArray)?.firstOrNull() as? JsonObject ?: return GeocodeResult.NotFound
                val geometry = first["geometry"] as? JsonObject
                val loc = geometry?.get("location") as? JsonObject ?: return GeocodeResult.NotFound
                val lat = loc["lat"]?.jsonPrimitive?.doubleOrNull ?: return GeocodeResult.NotFound
                val lng = loc["lng"]?.jsonPrimitive?.doubleOrNull ?: return GeocodeResult.NotFound
                val type = geometry["location_type"]?.jsonPrimitive?.contentOrNull
                val partial = first["partial_match"]?.jsonPrimitive?.booleanOrNull == true
                GeocodeResult.Found(lat, lng, first["formatted_address"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                    approximate = partial || type == "APPROXIMATE" || type == "GEOMETRIC_CENTER")
            }
            "ZERO_RESULTS" -> GeocodeResult.NotFound
            else -> GeocodeResult.Failed("Google Maps returned ${status ?: "no status"}. ${json["error_message"]?.jsonPrimitive?.contentOrNull.orEmpty()}".trim())
        }
    }
}
