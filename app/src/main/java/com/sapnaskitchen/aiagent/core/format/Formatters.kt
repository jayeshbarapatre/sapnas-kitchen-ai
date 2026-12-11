package com.sapnaskitchen.aiagent.core.format

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToLong

private val indiaLocale = Locale("en", "IN")

/** Formats an amount stored in paise as Indian Rupees, e.g. 123450 -> "₹1,234.50". */
fun formatRupees(paise: Long): String {
    val format = NumberFormat.getCurrencyInstance(indiaLocale)
    format.currency = java.util.Currency.getInstance("INR")
    val rupees = paise / 100.0
    format.maximumFractionDigits = if (paise % 100 == 0L) 0 else 2
    format.minimumFractionDigits = format.maximumFractionDigits
    return format.format(rupees)
}

/** Parses a rupee amount typed by the owner ("120", "120.5") into paise. Returns null if invalid. */
fun parseRupeesToPaise(input: String): Long? {
    val cleaned = input.trim().replace(",", "").removePrefix("₹").trim()
    if (cleaned.isEmpty()) return null
    val value = cleaned.toBigDecimalOrNull() ?: return null
    if (value.signum() < 0) return null
    return (value.toDouble() * 100).roundToLong()
}

fun paiseToInput(paise: Long): String =
    if (paise % 100 == 0L) (paise / 100).toString() else "%.2f".format(Locale.US, paise / 100.0)

fun formatDateTime(epochMillis: Long): String =
    SimpleDateFormat("d MMM yyyy, h:mm a", indiaLocale).format(Date(epochMillis))

fun formatTime(epochMillis: Long): String =
    SimpleDateFormat("h:mm a", indiaLocale).format(Date(epochMillis))

/** Short relative label: "Just now", "5 min ago", "Today 4:10 PM", "3 Dec, 4:10 PM". */
fun formatRelative(epochMillis: Long, now: Long = System.currentTimeMillis()): String {
    val diff = now - epochMillis
    if (diff in 0 until 60_000) return "Just now"
    if (diff in 60_000 until 3_600_000) return "${diff / 60_000} min ago"
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val then = Calendar.getInstance().apply { timeInMillis = epochMillis }
    val sameDay = cal.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        cal.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    return if (sameDay) "Today ${formatTime(epochMillis)}"
    else SimpleDateFormat("d MMM, h:mm a", indiaLocale).format(Date(epochMillis))
}

fun formatMinutes(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> "$m min"
        m == 0 -> if (h == 1) "1 hour" else "$h hours"
        else -> "${h}h ${m}m"
    }
}

/** Start of the local day containing [epochMillis]. */
fun startOfDay(epochMillis: Long): Long = Calendar.getInstance().apply {
    timeInMillis = epochMillis
    set(Calendar.HOUR_OF_DAY, 0)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis
