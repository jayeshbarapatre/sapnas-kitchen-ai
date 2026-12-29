package com.sapnaskitchen.aiagent.integrations

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppNotificationListener

/** Opens other apps for manual fallbacks. Every call reports whether something actually opened. */
object ExternalApps {
    data class DeviceContact(val name: String, val phone10: String)

    fun normalizePhone10(raw: String): String {
        val d = raw.filter { it.isDigit() }
        return if (d.length > 10) d.takeLast(10) else d
    }

    /** Reads name + 10-digit phone from a contact URI returned by Intent(ACTION_PICK, Phone.CONTENT_URI). No READ_CONTACTS permission needed. */
    fun readPickedPhoneContact(context: Context, uri: Uri): DeviceContact? = runCatching {
        val proj = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        context.contentResolver.query(uri, proj, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return null
            val name = c.getString(0).orEmpty().trim()
            val phone = normalizePhone10(c.getString(1).orEmpty())
            if (name.isBlank() && phone.isBlank()) null else DeviceContact(name, phone)
        }
    }.getOrNull()

    const val WHATSAPP = "com.whatsapp"
    const val WHATSAPP_BUSINESS = "com.whatsapp.w4b"
    const val PORTER = "com.theporter.android.customerapp"

    fun isInstalled(context: Context, pkg: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(pkg) != null

    /** Copies a delivery address to the clipboard and shows a short confirmation toast. */
    fun copyAddress(context: Context, addressText: String) {
        val clean = addressText.trim()
        if (clean.isBlank()) return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Customer Address", clean))
        android.widget.Toast.makeText(context, "Address copied!", android.widget.Toast.LENGTH_SHORT).show()
    }

    /** Copies Pickup (Sapna's Kitchen) + Customer Drop Details to clipboard and opens the Porter app. */
    fun openPorterWithDetails(context: Context, customerName: String, phone: String, area: String, address: String): Boolean {
        val dropLoc = listOf(address, area).map { it.trim() }.filter { it.isNotBlank() }.joinToString(", ")
        val summary = buildString {
            appendLine("Pickup: Sapna's Kitchen")
            if (dropLoc.isNotBlank()) appendLine("Drop: $dropLoc")
            append("Customer: $customerName ($phone)")
        }
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("Porter Drop Details", summary))
        android.widget.Toast.makeText(context, "Drop details copied! Paste in Porter", android.widget.Toast.LENGTH_LONG).show()
        return openPorter(context)
    }

    /** Opens the Porter app, or its Play Store page, or the Porter website as a last resort. */
    fun openPorter(context: Context): Boolean {
        context.packageManager.getLaunchIntentForPackage(PORTER)?.let { return start(context, it) }
        if (start(context, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$PORTER")))) return true
        return start(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://porter.in")))
    }

    /** Opens a WhatsApp chat with [phoneE164] (owner sends manually). Prefers WhatsApp Business. */
    fun openWhatsAppChat(context: Context, phoneE164: String, text: String? = null): Boolean {
        val digits = phoneE164.filter { it.isDigit() }
        val uri = Uri.parse("https://wa.me/$digits" + (text?.let { "?text=" + Uri.encode(it) } ?: ""))
        for (pkg in listOf(WHATSAPP_BUSINESS, WHATSAPP)) {
            if (isInstalled(context, pkg) && start(context, Intent(Intent.ACTION_VIEW, uri).setPackage(pkg))) return true
        }
        return start(context, Intent(Intent.ACTION_VIEW, uri))
    }

    fun dial(context: Context, phone: String): Boolean =
        start(context, Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))

    fun openMaps(context: Context, address: String): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(address))))

    fun openMapsAt(context: Context, latitude: Double, longitude: Double, label: String): Boolean =
        start(context, Intent(Intent.ACTION_VIEW, Uri.parse("geo:$latitude,$longitude?q=$latitude,$longitude(" + Uri.encode(label) + ")")))

    fun openUrl(context: Context, url: String): Boolean = start(context, Intent(Intent.ACTION_VIEW, Uri.parse(url)))

    fun isNotificationAccessGranted(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun openNotificationAccessSettings(context: Context): Boolean {
        val component = ComponentName(context, WhatsAppNotificationListener::class.java)
        val detail = Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS")
            .putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME", component.flattenToString())
        return start(context, detail) || start(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openAppNotificationSettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))

    fun openAppDetails(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))

    fun openBatteryOptimizationSettings(context: Context): Boolean =
        start(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))

    private fun start(context: Context, intent: Intent): Boolean = try {
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    } catch (e: SecurityException) {
        false
    }
}
