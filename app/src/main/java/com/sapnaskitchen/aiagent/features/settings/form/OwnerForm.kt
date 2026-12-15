package com.sapnaskitchen.aiagent.features.settings.form

import com.sapnaskitchen.aiagent.core.validation.CoordinateValidator
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.TextValidator
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings

/** Editable string-based copy of [OwnerSettings] used by forms. */
data class OwnerForm(
    val businessName: String = OwnerSettings.DEFAULT_BUSINESS_NAME,
    val businessAddress: String = OwnerSettings.OFFICIAL_ADDRESS,
    val pickupSameAsBusiness: Boolean = true,
    val pickupAddress: String = "",
    val pickupLat: String = "",
    val pickupLng: String = "",
    val businessWhatsApp: String = PhoneValidator.display(OwnerSettings.DEFAULT_BUSINESS_WHATSAPP),
    val operatorNumber: String = PhoneValidator.display(OwnerSettings.DEFAULT_OPERATOR_NUMBER),
    val porterContact: String = PhoneValidator.display(OwnerSettings.DEFAULT_PORTER_CONTACT),
    val googleLocationId: String = OwnerSettings.DEFAULT_GOOGLE_LOCATION_ID,
    val deliveryEstimateMinutes: String = OwnerSettings.DEFAULT_DELIVERY_ESTIMATE_MINUTES.toString(),
    val serviceRadiusKm: String = "",
    val serviceAreaNotes: String = "",
    val approveEveryOrder: Boolean = true,
    val approveAboveRupees: String = "",
    val approvePorterBooking: Boolean = true,
    val approveAiReplies: Boolean = true,
    val approveCancellations: Boolean = true,
)

enum class FormSection { BUSINESS, PICKUP, DELIVERY, APPROVALS }

object Field {
    const val BUSINESS_NAME = "businessName"
    const val BUSINESS_ADDRESS = "businessAddress"
    const val BUSINESS_WHATSAPP = "businessWhatsApp"
    const val OPERATOR = "operator"
    const val PORTER_CONTACT = "porterContact"
    const val GOOGLE_LOCATION_ID = "googleLocationId"
    const val PICKUP_ADDRESS = "pickupAddress"
    const val PICKUP_LAT = "pickupLat"
    const val PICKUP_LNG = "pickupLng"
    const val ESTIMATE = "estimate"
    const val RADIUS = "radius"
    const val APPROVE_ABOVE = "approveAbove"
}

object OwnerFormValidator {
    /** Returns field-key → error message. Validates only [sections] (all by default). */
    fun validate(form: OwnerForm, sections: Set<FormSection> = FormSection.entries.toSet()): Map<String, String> {
        val errors = mutableMapOf<String, String>()
        fun put(key: String, error: String?) { if (error != null) errors[key] = error }
        if (FormSection.BUSINESS in sections) {
            put(Field.BUSINESS_NAME, TextValidator.required(form.businessName, "Business name").error)
            put(Field.BUSINESS_ADDRESS, TextValidator.address(form.businessAddress).error)
            put(Field.BUSINESS_WHATSAPP, PhoneValidator.validate(form.businessWhatsApp, required = true).error)
            put(Field.OPERATOR, PhoneValidator.validate(form.operatorNumber, required = false).error)
            put(Field.PORTER_CONTACT, PhoneValidator.validate(form.porterContact, required = false).error)
            if (form.googleLocationId.isNotBlank() && !form.googleLocationId.trim().all(Char::isDigit)) {
                put(Field.GOOGLE_LOCATION_ID, "Location ID contains only digits")
            }
        }
        if (FormSection.PICKUP in sections) {
            if (!form.pickupSameAsBusiness) put(Field.PICKUP_ADDRESS, TextValidator.address(form.pickupAddress).error)
            put(Field.PICKUP_LAT, CoordinateValidator.latitude(form.pickupLat).error ?: CoordinateValidator.pair(form.pickupLat, form.pickupLng).error)
            put(Field.PICKUP_LNG, CoordinateValidator.longitude(form.pickupLng).error)
        }
        if (FormSection.DELIVERY in sections) {
            put(Field.ESTIMATE, TextValidator.intInRange(form.deliveryEstimateMinutes, 15, 720, "Delivery estimate").error)
            put(Field.RADIUS, TextValidator.optionalDoubleInRange(form.serviceRadiusKm, 0.5, 100.0, "Service radius").error)
        }
        if (FormSection.APPROVALS in sections && !form.approveEveryOrder && form.approveAboveRupees.isNotBlank()) {
            put(Field.APPROVE_ABOVE, TextValidator.intInRange(form.approveAboveRupees, 1, 1_000_000, "Amount").error)
        }
        return errors
    }
}

fun OwnerSettings.toForm() = OwnerForm(
    businessName = businessName,
    businessAddress = businessAddress,
    pickupSameAsBusiness = pickupSameAsBusiness,
    pickupAddress = pickupAddress,
    pickupLat = pickupLatitude?.toString().orEmpty(),
    pickupLng = pickupLongitude?.toString().orEmpty(),
    businessWhatsApp = PhoneValidator.display(businessWhatsAppNumber),
    operatorNumber = if (operatorNumber.isBlank()) "" else PhoneValidator.display(operatorNumber),
    porterContact = if (porterContactNumber.isBlank()) "" else PhoneValidator.display(porterContactNumber),
    googleLocationId = googleBusinessLocationId,
    deliveryEstimateMinutes = defaultDeliveryEstimateMinutes.toString(),
    serviceRadiusKm = serviceRadiusKm?.let { if (it % 1.0 == 0.0) it.toInt().toString() else it.toString() }.orEmpty(),
    serviceAreaNotes = serviceAreaNotes,
    approveEveryOrder = approvals.approveEveryOrder,
    approveAboveRupees = approvals.approveOrdersAboveRupees?.toString().orEmpty(),
    approvePorterBooking = approvals.approvePorterBooking,
    approveAiReplies = approvals.approveAiReplies,
    approveCancellations = approvals.approveCancellations,
)

/** Applies a *validated* form onto [base]; status fields of [base] are preserved. */
fun OwnerForm.applyTo(base: OwnerSettings) = base.copy(
    businessName = businessName.trim(),
    businessAddress = businessAddress.trim(),
    pickupSameAsBusiness = pickupSameAsBusiness,
    pickupAddress = if (pickupSameAsBusiness) "" else pickupAddress.trim(),
    pickupLatitude = pickupLat.trim().toDoubleOrNull(),
    pickupLongitude = pickupLng.trim().toDoubleOrNull(),
    businessWhatsAppNumber = PhoneValidator.normalizeIndianMobile(businessWhatsApp) ?: businessWhatsApp.trim(),
    operatorNumber = PhoneValidator.normalizeIndianMobile(operatorNumber).orEmpty(),
    porterContactNumber = PhoneValidator.normalizeIndianMobile(porterContact).orEmpty(),
    googleBusinessLocationId = googleLocationId.trim(),
    defaultDeliveryEstimateMinutes = deliveryEstimateMinutes.trim().toIntOrNull() ?: OwnerSettings.DEFAULT_DELIVERY_ESTIMATE_MINUTES,
    serviceRadiusKm = serviceRadiusKm.trim().toDoubleOrNull(),
    serviceAreaNotes = serviceAreaNotes.trim(),
    approvals = ApprovalPreferences(
        approveEveryOrder = approveEveryOrder,
        approveOrdersAboveRupees = if (approveEveryOrder) null else approveAboveRupees.trim().toIntOrNull(),
        approvePorterBooking = approvePorterBooking,
        approveAiReplies = approveAiReplies,
        approveCancellations = approveCancellations,
    ),
)
