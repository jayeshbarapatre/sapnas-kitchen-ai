package com.sapnaskitchen.aiagent.integrations.porter

import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.LocationRules
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.httpFailure
import com.sapnaskitchen.aiagent.integrations.common.networkFailure
import com.sapnaskitchen.aiagent.integrations.common.parseJsonObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject

sealed interface PorterBookResult {
    data class Booked(
        val reference: String,
        val trackingUrl: String?,
        val farePaise: Long?,
        val driverName: String?,
        val driverPhone: String?,
    ) : PorterBookResult

    data class Failed(val reason: String, val networkError: Boolean = false) : PorterBookResult
}

/**
 * Books a Porter rider via Porter's Partner API (`/v1/orders/create`) using the owner's saved API key
 * and verified pickup/drop coordinates. Never fabricates a booking when credentials or coordinates are missing.
 */
class PorterBookingClient @Inject constructor(
    private val http: HttpExecutor,
    private val credentials: CredentialRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun createOrder(order: Order, settings: OwnerSettings, attempt: Int): PorterBookResult {
        val key = credentials.get(CredentialKey.PORTER_API_KEY)
            ?: return PorterBookResult.Failed("Porter API key is not saved.")
        val pickupLat = settings.pickupLatitude
        val pickupLng = settings.pickupLongitude
        if (!LocationRules.isValidCoordinate(pickupLat, pickupLng)) {
            return PorterBookResult.Failed("Pickup coordinates are missing in Business profile.")
        }
        val dropLat = order.dropLatitude
        val dropLng = order.dropLongitude
        if (!LocationRules.isValidCoordinate(dropLat, dropLng)) {
            return PorterBookResult.Failed("Drop coordinates are missing for ${order.orderNumber}.")
        }
        val pickupMobile = PhoneValidator.normalizeIndianMobile(settings.effectivePorterContact)?.removePrefix("+91")
            ?: return PorterBookResult.Failed("Porter contact number is invalid.")
        val dropMobile = PhoneValidator.normalizeIndianMobile(order.customerPhone)?.removePrefix("+91")
            ?: return PorterBookResult.Failed("Customer mobile number is invalid.")

        val config = settingsRepository.integrationConfig.first()
        val baseUrl = config.porterBaseUrl.trim().trimEnd('/')
        val body = buildJsonObject {
            put("request_id", "SK-${order.id}-$attempt")
            putJsonObject("delivery_instructions") {
                put("instructions_list", kotlinx.serialization.json.JsonArray(emptyList()))
            }
            putJsonObject("pickup_details") {
                putJsonObject("address") {
                    put("apartment_address", settings.businessName)
                    put("street_address1", settings.effectivePickupAddress.ifBlank { settings.businessAddress })
                    put("lat", pickupLat!!)
                    put("lng", pickupLng!!)
                    putJsonObject("contact_details") {
                        put("name", settings.businessName)
                        put("phone_number", "+91$pickupMobile")
                    }
                }
            }
            putJsonObject("drop_details") {
                putJsonObject("address") {
                    put("street_address1", order.deliveryAddress)
                    put("lat", dropLat!!)
                    put("lng", dropLng!!)
                    putJsonObject("contact_details") {
                        put("name", order.customerName)
                        put("phone_number", "+91$dropMobile")
                    }
                }
            }
        }.toString()

        val request = Request.Builder()
            .url("$baseUrl/v1/orders/create")
            .header("x-api-key", key)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()

        val res = try {
            http.execute(request)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IllegalArgumentException) {
            return PorterBookResult.Failed("Porter base URL is not valid.")
        } catch (e: Exception) {
            val nf = networkFailure(e)
            return PorterBookResult.Failed(nf.message, nf.networkError)
        }

        if (!res.isSuccessful) {
            val hf = httpFailure("Porter", res)
            return PorterBookResult.Failed(hf.message)
        }

        val json = parseJsonObject(res.body)
            ?: return PorterBookResult.Failed("Porter returned an unreadable response.")
        val ref = json["order_id"]?.jsonPrimitive?.contentOrNull
            ?: json["crn"]?.jsonPrimitive?.contentOrNull
            // Never invent a booking reference: without Porter's own ID the booking is not confirmed.
            ?: return PorterBookResult.Failed("Porter replied without a booking ID; check the Porter app before retrying.")
        val tracking = json["tracking_url"]?.jsonPrimitive?.contentOrNull
        val fareMinor = (json["estimated_fare_details"] as? JsonObject)
            ?.get("minor_amount")?.jsonPrimitive?.longOrNull
        return PorterBookResult.Booked(
            reference = ref,
            trackingUrl = tracking,
            farePaise = fareMinor,
            driverName = null,
            driverPhone = null,
        )
    }
}
