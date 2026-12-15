package com.sapnaskitchen.aiagent.features.settings.form

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SupportAgent
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Spacing

@Composable
fun BusinessSection(form: OwnerForm, errors: Map<String, String>, onChange: (OwnerForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SkTextField(form.businessName, { onChange(form.copy(businessName = it)) }, "Business name",
            error = errors[Field.BUSINESS_NAME], leadingIcon = Icons.Default.Business)
        SkTextField(form.businessAddress, { onChange(form.copy(businessAddress = it)) }, "Business address",
            error = errors[Field.BUSINESS_ADDRESS], singleLine = false, minLines = 3, leadingIcon = Icons.Default.Place,
            supporting = "Full address including area, city and PIN code")
        SkTextField(form.businessWhatsApp, { onChange(form.copy(businessWhatsApp = it)) }, "Business WhatsApp number",
            error = errors[Field.BUSINESS_WHATSAPP], keyboardType = KeyboardType.Phone, leadingIcon = Icons.Default.Phone)
        SkTextField(form.operatorNumber, { onChange(form.copy(operatorNumber = it)) }, "Authorized kitchen operator number",
            error = errors[Field.OPERATOR], keyboardType = KeyboardType.Phone, leadingIcon = Icons.Default.SupportAgent,
            supporting = "Optional. The only other number allowed to send kitchen commands.")
        SkTextField(form.porterContact, { onChange(form.copy(porterContact = it)) }, "Porter contact number",
            error = errors[Field.PORTER_CONTACT], keyboardType = KeyboardType.Phone, leadingIcon = Icons.Default.Phone,
            supporting = "Riders call this number at pickup. It is a phone number, not a Porter API key.")
        SkTextField(form.googleLocationId, { onChange(form.copy(googleLocationId = it)) }, "Google Business location ID",
            error = errors[Field.GOOGLE_LOCATION_ID], keyboardType = KeyboardType.Number, leadingIcon = Icons.Default.Place,
            supporting = "Used to open your Google listing in Maps for directions.")
        val ctx = androidx.compose.ui.platform.LocalContext.current
        val id = form.googleLocationId.trim()
        if (id.isNotEmpty() && id.all(Char::isDigit)) {
            androidx.compose.material3.TextButton(onClick = {
                com.sapnaskitchen.aiagent.integrations.ExternalApps.openUrl(ctx, "https://www.google.com/maps?cid=$id")
            }) { Text("Open listing in Google Maps") }
        }
    }
}

@Composable
fun PickupSection(
    form: OwnerForm,
    errors: Map<String, String>,
    onChange: (OwnerForm) -> Unit,
    locating: Boolean,
    onUseCurrentLocation: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        ToggleRow(
            title = "Pickup is the business address",
            subtitle = "Porter riders collect orders from the kitchen",
            checked = form.pickupSameAsBusiness,
            onCheckedChange = { onChange(form.copy(pickupSameAsBusiness = it)) },
        )
        if (!form.pickupSameAsBusiness) {
            SkTextField(form.pickupAddress, { onChange(form.copy(pickupAddress = it)) }, "Fixed Porter pickup address",
                error = errors[Field.PICKUP_ADDRESS], singleLine = false, minLines = 3, leadingIcon = Icons.Default.Place)
        }
        Text(
            "Pickup coordinates are needed for Porter quotes. Enter them, or stand at the kitchen and use your current location.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkTextField(form.pickupLat, { onChange(form.copy(pickupLat = it)) }, "Latitude",
                error = errors[Field.PICKUP_LAT], keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
            SkTextField(form.pickupLng, { onChange(form.copy(pickupLng = it)) }, "Longitude",
                error = errors[Field.PICKUP_LNG], keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
        }
        UseCurrentLocationButton(locating = locating, onLocate = onUseCurrentLocation)
    }
}

/** Explains why location is needed before the system prompt appears. */
@Composable
fun UseCurrentLocationButton(locating: Boolean, onLocate: () -> Unit) {
    var explain by rememberSaveable { mutableStateOf(false) }
    // Whether granted or denied, onLocate runs: the provider reports PermissionMissing on denial.
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onLocate() }
    SecondaryButton(
        text = if (locating) "Getting location…" else "Use current location",
        onClick = { explain = true },
        enabled = !locating,
        icon = Icons.Default.MyLocation,
        modifier = Modifier.fillMaxWidth(),
    )
    if (explain) {
        ConfirmDialog(
            title = "Use your location once?",
            message = "Your phone's location will be read one time to fill the pickup coordinates. It is stored only on this device and never tracked in the background.",
            confirmLabel = "Continue",
            onConfirm = {
                launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            onDismiss = { explain = false },
        )
    }
}

@Composable
fun DeliverySection(form: OwnerForm, errors: Map<String, String>, onChange: (OwnerForm) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        SkTextField(form.deliveryEstimateMinutes, { onChange(form.copy(deliveryEstimateMinutes = it.filter(Char::isDigit))) },
            "Default delivery estimate", error = errors[Field.ESTIMATE], keyboardType = KeyboardType.Number,
            suffix = "minutes", leadingIcon = Icons.Default.Schedule, supporting = "Shown to customers as the expected time")
        SkTextField(form.serviceRadiusKm, { onChange(form.copy(serviceRadiusKm = it)) }, "Delivery service radius",
            error = errors[Field.RADIUS], keyboardType = KeyboardType.Decimal, suffix = "km",
            supporting = "Optional. Distance from the pickup point.")
        SkTextField(form.serviceAreaNotes, { onChange(form.copy(serviceAreaNotes = it)) }, "Service areas / PIN codes",
            singleLine = false, minLines = 2, supporting = "Optional. e.g. 380015, 380054, Satellite, Bodakdev")
    }
}

@Composable
fun ApprovalsSection(form: OwnerForm, errors: Map<String, String>, onChange: (OwnerForm) -> Unit) {
    Column {
        ToggleRow("Approve every order", form.approveEveryOrder, { onChange(form.copy(approveEveryOrder = it)) },
            subtitle = "New orders wait for you before the kitchen starts", icon = Icons.Default.Verified)
        if (!form.approveEveryOrder) {
            SkTextField(form.approveAboveRupees, { onChange(form.copy(approveAboveRupees = it.filter(Char::isDigit))) },
                "Still approve orders above", error = errors[Field.APPROVE_ABOVE], keyboardType = KeyboardType.Number,
                prefix = "₹", supporting = "Leave empty to auto-confirm all orders")
            Spacer(Modifier.height(Spacing.sm))
        }
        ToggleRow("Approve Porter bookings", form.approvePorterBooking, { onChange(form.copy(approvePorterBooking = it)) },
            subtitle = "Confirm before a rider is booked", icon = Icons.Default.LocalShipping)
        ToggleRow("Approve AI replies", form.approveAiReplies, { onChange(form.copy(approveAiReplies = it)) },
            subtitle = "AI drafts wait for you before sending", icon = Icons.Default.SmartToy)
        ToggleRow("Approve cancellations", form.approveCancellations, { onChange(form.copy(approveCancellations = it)) },
            subtitle = "Cancellations need your confirmation", icon = Icons.Default.Cancel)
    }
}
