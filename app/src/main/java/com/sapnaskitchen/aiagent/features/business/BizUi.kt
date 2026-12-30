package com.sapnaskitchen.aiagent.features.business

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DateRangePicker
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberDateRangePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.SpaceGrotesk
import com.sapnaskitchen.aiagent.domain.business.BizPaymentStatus
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import kotlinx.coroutines.flow.Flow
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

// =====================================================================================================================
// Compact business design kit: dense, readable, one accent colour, no gradients. 8-dp radius surfaces, 48-dp targets.
// =====================================================================================================================

object Biz {
    val pad = 12.dp
    val gap = 8.dp
    val radius = 12.dp
    val shape = RoundedCornerShape(radius)
    val small = RoundedCornerShape(8.dp)
    val num = TextStyle(fontFamily = SpaceGrotesk, fontFeatureSettings = "tnum")
    val india: Locale = Locale("en", "IN")
    val zone: ZoneId get() = ZoneId.of("Asia/Kolkata")
}

// ---------------------------------------------------------------------------------------------------------- format
/** ₹1,24,500 (paise shown only when present). */
fun rupees(paise: Long): String {
    val f = NumberFormat.getNumberInstance(Biz.india)
    val whole = paise % 100 == 0L
    f.maximumFractionDigits = if (whole) 0 else 2
    f.minimumFractionDigits = if (whole) 0 else 2
    return (if (paise < 0) "−₹" else "₹") + f.format(abs(paise) / 100.0)
}

/** Short form for tight tiles: ₹950, ₹12.4K, ₹1.25L. */
fun rupeesShort(paise: Long): String {
    val r = abs(paise) / 100.0
    val sign = if (paise < 0) "−" else ""
    return sign + when {
        r >= 1_00_000 -> "₹" + trim(r / 1_00_000) + "L"
        r >= 10_000 -> "₹" + trim(r / 1_000) + "K"
        else -> rupees(abs(paise)).removePrefix("−")
    }
}

private fun trim(v: Double): String = String.format(Locale.US, if (v >= 100) "%.0f" else "%.1f", v).removeSuffix(".0")

fun pct(v: Double): String = String.format(Locale.US, "%.1f%%", v).replace(".0%", "%")

private val dateFmt = DateTimeFormatter.ofPattern("d MMM yyyy", Biz.india)
private val dayFmt = DateTimeFormatter.ofPattern("EEE, d MMM", Biz.india)
private val timeFmt = DateTimeFormatter.ofPattern("h:mm a", Biz.india)
private val dateTimeFmt = DateTimeFormatter.ofPattern("d MMM, h:mm a", Biz.india)

fun Long.toLocalDateTime(): LocalDateTime = Instant.ofEpochMilli(this).atZone(Biz.zone).toLocalDateTime()
fun Long.toLocalDate(): LocalDate = Instant.ofEpochMilli(this).atZone(Biz.zone).toLocalDate()
fun LocalDate.startMillis(): Long = atStartOfDay(Biz.zone).toInstant().toEpochMilli()
fun LocalDateTime.millis(): Long = atZone(Biz.zone).toInstant().toEpochMilli()
fun fmtDate(t: Long): String = t.toLocalDate().format(dateFmt)
fun fmtDay(d: LocalDate): String = d.format(dayFmt)
fun fmtTime(t: Long): String = t.toLocalDateTime().format(timeFmt).uppercase().replace("AM", "am").replace("PM", "pm")
fun fmtDateTime(t: Long): String = t.toLocalDateTime().format(dateTimeFmt).replace("AM", "am").replace("PM", "pm")
fun fmtDayDate(d: LocalDate): String = d.format(dateFmt)

/** "Today 4:10 pm", "Yesterday 9:05 pm", "21 Dec, 1:00 pm". */
fun fmtWhen(t: Long, today: LocalDate = LocalDate.now(Biz.zone)): String {
    val d = t.toLocalDate()
    return when (d) {
        today -> "Today ${fmtTime(t)}"
        today.minusDays(1) -> "Yesterday ${fmtTime(t)}"
        else -> fmtDateTime(t)
    }
}

/** Parses "120", "120.50", "₹1,200" into paise. Blank → 0 when [blankIsZero]. */
fun parsePaise(s: String, blankIsZero: Boolean = true): Long? {
    val c = s.trim().replace(",", "").removePrefix("₹").trim()
    if (c.isEmpty()) return if (blankIsZero) 0 else null
    val v = c.toBigDecimalOrNull() ?: return null
    if (v.signum() < 0) return null
    return v.movePointRight(2).setScale(0, java.math.RoundingMode.HALF_UP).toLong()
}

fun paiseInput(p: Long): String = if (p == 0L) "" else if (p % 100 == 0L) (p / 100).toString() else String.format(Locale.US, "%.2f", p / 100.0)

// ---------------------------------------------------------------------------------------------------------- tones
enum class Tone { Neutral, Info, Success, Warning, Danger, Accent }

@Composable
fun toneColors(t: Tone): Pair<Color, Color> {
    val s = SkBrand.status
    val cs = MaterialTheme.colorScheme
    return when (t) {
        Tone.Neutral -> s.neutralContainer to s.onNeutralContainer
        Tone.Info -> s.infoContainer to s.onInfoContainer
        Tone.Success -> s.successContainer to s.onSuccessContainer
        Tone.Warning -> s.warningContainer to s.onWarningContainer
        Tone.Danger -> s.dangerContainer to s.onDangerContainer
        Tone.Accent -> cs.primaryContainer to cs.onPrimaryContainer
    }
}

fun BizStatus.tone(): Tone = when (this) {
    BizStatus.RECEIVED -> Tone.Info
    BizStatus.CONFIRMED -> Tone.Accent
    BizStatus.PREPARING -> Tone.Warning
    BizStatus.READY -> Tone.Warning
    BizStatus.DELIVERED -> Tone.Success
    BizStatus.CANCELLED -> Tone.Neutral
}

fun BizPaymentStatus.tone(): Tone = when (this) {
    BizPaymentStatus.PAID -> Tone.Success
    BizPaymentStatus.PARTIALLY_PAID -> Tone.Warning
    BizPaymentStatus.PENDING -> Tone.Danger
    BizPaymentStatus.REFUNDED -> Tone.Neutral
}

@Composable
fun Pill(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val (bg, fg) = toneColors(tone)
    Text(
        text, modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 6.dp, vertical = 2.dp),
        color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 14.sp,
    )
}

// ---------------------------------------------------------------------------------------------------------- scaffold
@Composable
fun BizScaffold(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    messages: Flow<String>? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floating: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    if (messages != null) LaunchedEffect(messages) { messages.collect { snackbar.showSnackbar(it) } }
    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()
                    .heightIn(min = 52.dp).padding(start = if (onBack != null) 4.dp else Biz.pad, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
                }
                Column(Modifier.weight(1f)) {
                    Text(title, fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 24.sp)
                    if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
                actions()
            }
        },
        snackbarHost = { SnackbarHost(snackbar) { Snackbar(it, shape = Biz.small) } },
        floatingActionButton = floating,
        bottomBar = bottomBar,
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
    ) { pad ->
        // Compact text: line height follows the font size instead of the theme's roomy body line height.
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(lineHeight = 1.3.em),
        ) { content(pad) }
    }
}

// ---------------------------------------------------------------------------------------------------------- surfaces
@Composable
fun Panel(
    modifier: Modifier = Modifier,
    title: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    contentPadding: Dp = Biz.pad,
    content: @Composable ColumnScope.() -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.fillMaxWidth().clip(Biz.shape).background(cs.surfaceContainerLowest)
            .border(1.dp, SkBrand.tokens.cardBorder, Biz.shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(contentPadding).animateContentSize(),
    ) {
        if (title != null || trailing != null) {
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                if (title != null) Text(title, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    color = cs.onSurfaceVariant, letterSpacing = 0.2.sp)
                trailing?.invoke()
            }
        }
        content()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text.uppercase(), Modifier.weight(1f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.8.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        trailing?.invoke()
    }
}

/** Label above a value; [delta] optionally shows a change line. */
@Composable
fun Stat(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    sub: String? = null,
    valueColor: Color = Color.Unspecified,
    big: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    Column(modifier.then(if (onClick != null) Modifier.clip(Biz.small).clickable(onClick = onClick) else Modifier).padding(vertical = 2.dp)
        .semantics(mergeDescendants = true) {}) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = Biz.num, fontSize = if (big) 22.sp else 16.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1,
            lineHeight = if (big) 26.sp else 20.sp)
        if (sub != null) Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Grid of stats laid out [columns] per row with hairline separators. */
@Composable
fun StatGrid(items: List<@Composable (Modifier) -> Unit>, columns: Int = 3) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items.chunked(columns).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { it(Modifier.weight(1f)) }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
fun profitColor(paise: Long): Color = if (paise < 0) SkBrand.status.danger else SkBrand.status.success

@Composable
fun KV(key: String, value: String, modifier: Modifier = Modifier, strong: Boolean = false, valueColor: Color = Color.Unspecified, hint: String? = null) {
    Row(modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(key, fontSize = 14.5.sp, lineHeight = 20.sp, color = if (strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (strong) FontWeight.SemiBold else FontWeight.Normal)
            if (hint != null) Text(hint, fontSize = 12.5.sp, lineHeight = 16.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // Same line height as the label so label and amount share a baseline.
        Text(value, style = Biz.num.copy(lineHeight = 20.sp), fontSize = 14.5.sp, fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium,
            color = valueColor, textAlign = TextAlign.End)
    }
}

@Composable
fun HDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
}

@Composable
fun Progress(fraction: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, height: Dp = 8.dp) {
    val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(600), label = "progress")
    Box(modifier.fillMaxWidth().height(height).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
        Box(Modifier.fillMaxWidth(f).height(height).clip(CircleShape).background(color))
    }
}

@Composable
fun Notice(text: String, tone: Tone = Tone.Warning, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val (bg, fg) = toneColors(tone)
    Row(modifier.fillMaxWidth().clip(Biz.small).background(bg).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = fg, fontSize = 13.5.sp, lineHeight = 18.sp)
        action?.invoke()
    }
}

// ---------------------------------------------------------------------------------------------------------- chips
@Composable
fun ChipRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, count: Int? = null, enabled: Boolean = true) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier.heightIn(min = 34.dp).clip(Biz.small)
            .background(if (selected) cs.primary else cs.surfaceContainerLowest)
            .border(1.dp, if (selected) cs.primary else SkBrand.tokens.cardBorder, Biz.small)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, fontSize = 14.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (!enabled) cs.onSurfaceVariant.copy(alpha = 0.5f) else if (selected) cs.onPrimary else cs.onSurface, maxLines = 1)
        if (count != null) {
            Spacer(Modifier.width(4.dp))
            Text(count.toString(), style = Biz.num, fontSize = 11.sp, color = if (selected) cs.onPrimary.copy(alpha = 0.85f) else cs.onSurfaceVariant)
        }
    }
}

/** Fixed equal-width segmented selector. */
@Composable
fun <T> Segmented(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth().clip(Biz.small).background(cs.surfaceVariant).padding(3.dp)) {
        options.forEach { o ->
            val sel = o == selected
            Box(
                Modifier.weight(1f).heightIn(min = 36.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (sel) cs.surfaceContainerLowest else Color.Transparent)
                    .clickable { onSelect(o) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(o), fontSize = 12.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                    color = if (sel) cs.onSurface else cs.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------- inputs
@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
    unfocusedBorderColor = SkBrand.tokens.cardBorder,
)

@Composable
fun Field(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboard: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    error: String? = null,
    prefix: String? = null,
    placeholder: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, modifier = modifier.fillMaxWidth(),
        label = { Text(label, fontSize = 13.sp) },
        placeholder = placeholder?.let { { Text(it, fontSize = 13.sp) } },
        textStyle = TextStyle(fontFamily = SpaceGrotesk, fontSize = 14.sp),
        singleLine = singleLine, minLines = minLines, isError = error != null,
        supportingText = error?.let { { Text(it, fontSize = 11.sp) } },
        prefix = prefix?.let { { Text(it, fontSize = 14.sp) } },
        trailingIcon = trailing, enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = Biz.small, colors = fieldColors(),
    )
}

@Composable
fun MoneyField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, error: String? = null) =
    Field(value, { v -> onChange(v.filter { it.isDigit() || it == '.' }) }, label, modifier, KeyboardType.Decimal, prefix = "₹ ", error = error)

@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, min: Int = 1, max: Int = 99) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.clip(Biz.small).border(1.dp, SkBrand.tokens.cardBorder, Biz.small), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { if (value > min) onChange(value - 1) }, modifier = Modifier.size(40.dp), enabled = value > min) {
            Icon(Icons.Filled.Remove, "Decrease", Modifier.size(18.dp))
        }
        Text(value.toString(), style = Biz.num, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.widthIn(min = 24.dp),
            textAlign = TextAlign.Center)
        IconButton(onClick = { if (value < max) onChange(value + 1) }, modifier = Modifier.size(40.dp), enabled = value < max) {
            Icon(Icons.Filled.Add, "Increase", Modifier.size(18.dp), tint = cs.primary)
        }
    }
}

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    primary: Boolean = true,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val cs = MaterialTheme.colorScheme
    val bg = when {
        !enabled -> cs.surfaceVariant
        danger && primary -> cs.error
        primary -> cs.primary
        else -> cs.surfaceContainerLowest
    }
    val fg = when {
        !enabled -> cs.onSurfaceVariant
        danger && primary -> cs.onError
        danger && !primary -> cs.error
        primary -> cs.onPrimary
        else -> cs.onSurface
    }
    Row(
        modifier.heightIn(min = 44.dp).clip(Biz.small).background(bg)
            .then(if (!primary) Modifier.border(1.dp, SkBrand.tokens.cardBorder, Biz.small) else Modifier)
            .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = fg); Spacer(Modifier.width(6.dp)) }
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Large tap target with icon above a short label, for quick actions. */
@Composable
fun QuickAction(label: String, icon: ImageVector, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier.clip(Biz.shape).background(cs.surfaceContainerLowest).border(1.dp, SkBrand.tokens.cardBorder, Biz.shape)
            .clickable(onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(32.dp).clip(Biz.small).background(cs.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(18.dp), tint = cs.primary)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
    }
}

// ---------------------------------------------------------------------------------------------------------- pickers
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DatePickDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit, allowFuture: Boolean = false) {
    val today = LocalDate.now(Biz.zone)
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : androidx.compose.material3.SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                allowFuture || !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPick(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onDismiss()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DatePicker(state) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickDialog(initial: LocalTime, onDismiss: () -> Unit, onPick: (LocalTime) -> Unit) {
    val state = rememberTimePickerState(initial.hour, initial.minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onPick(LocalTime.of(state.hour, state.minute)); onDismiss() }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = { TimePicker(state) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateRangePickDialog(onDismiss: () -> Unit, onPick: (LocalDate, LocalDate) -> Unit) {
    val state = rememberDateRangePickerState()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val s = state.selectedStartDateMillis
                val e = state.selectedEndDateMillis ?: s
                if (s != null && e != null) {
                    onPick(Instant.ofEpochMilli(s).atZone(ZoneOffset.UTC).toLocalDate(), Instant.ofEpochMilli(e).atZone(ZoneOffset.UTC).toLocalDate())
                }
                onDismiss()
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    ) { DateRangePicker(state, Modifier.height(480.dp), title = { Text("Select dates", Modifier.padding(16.dp)) }) }
}

@Composable
fun DateButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ActionButton(text, onClick, modifier, icon = Icons.Filled.CalendarMonth, primary = false)
}

// ---------------------------------------------------------------------------------------------------------- charts
/**
 * Vertical bar chart with an optional second series drawn as a thinner inner bar (e.g. revenue vs profit).
 * Tap a bar to read its exact value. Labels are thinned to fit.
 */
@Composable
fun Bars(
    values: List<Long>,
    labels: List<String>,
    modifier: Modifier = Modifier,
    secondary: List<Long>? = null,
    format: (Long) -> String = ::rupeesShort,
    height: Dp = 132.dp,
    primaryLabel: String = "",
    secondaryLabel: String = "",
) {
    val cs = MaterialTheme.colorScheme
    val main = cs.primary
    val second = cs.secondary
    val neg = SkBrand.status.danger
    val grid = cs.outlineVariant
    var selected by remember(values) { mutableIntStateOf(-1) }
    val max = (values + (secondary ?: emptyList())).maxOfOrNull { abs(it) }?.takeIf { it > 0 } ?: 1L
    Column(modifier) {
        Row(Modifier.fillMaxWidth().height(18.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected in values.indices) {
                Text("${labels.getOrElse(selected) { "" }}  ", fontSize = 11.sp, color = cs.onSurfaceVariant)
                Text(format(values[selected]), style = Biz.num, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = main)
                if (secondary != null) {
                    Text("  ·  ", fontSize = 11.sp, color = cs.onSurfaceVariant)
                    Text(format(secondary[selected]), style = Biz.num, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = second)
                }
            } else {
                Text("Max ${format(max)}", fontSize = 11.sp, color = cs.onSurfaceVariant, modifier = Modifier.weight(1f))
                if (primaryLabel.isNotBlank()) Legend(primaryLabel, main)
                if (secondaryLabel.isNotBlank()) { Spacer(Modifier.width(8.dp)); Legend(secondaryLabel, second) }
            }
        }
        Canvas(
            Modifier.fillMaxWidth().height(height).semantics { contentDescription = "Bar chart, ${values.size} bars, max ${format(max)}" }
                .pointerInput(values) {
                    detectTapGestures { o ->
                        if (values.isNotEmpty()) {
                            val i = (o.x / (size.width / values.size.toFloat())).toInt().coerceIn(0, values.size - 1)
                            selected = if (selected == i) -1 else i
                        }
                    }
                },
        ) {
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val w = (slot * 0.66f).coerceAtMost(28.dp.toPx())
            for (k in 1..3) {
                val y = size.height * (1 - k / 3f)
                drawLine(grid, Offset(0f, y), Offset(size.width, y), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
            }
            values.forEachIndexed { i, v ->
                val h = (abs(v).toFloat() / max) * size.height
                val x = i * slot + (slot - w) / 2
                val c = if (v < 0) neg else main
                drawRoundRect(c.copy(alpha = if (selected == -1 || selected == i) 1f else 0.35f), Offset(x, size.height - h), Size(w, h),
                    CornerRadius(3.dp.toPx()))
                secondary?.getOrNull(i)?.let { s ->
                    val h2 = (abs(s).toFloat() / max) * size.height
                    val w2 = w * 0.45f
                    drawRoundRect((if (s < 0) neg else second).copy(alpha = if (selected == -1 || selected == i) 1f else 0.35f),
                        Offset(x + (w - w2) / 2, size.height - h2), Size(w2, h2), CornerRadius(2.dp.toPx()))
                }
            }
        }
        if (labels.isNotEmpty()) {
            val step = ((labels.size + 6) / 7).coerceAtLeast(1)
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                labels.forEachIndexed { i, l ->
                    Text(if (i % step == 0) l else "", Modifier.weight(1f), fontSize = 9.sp, color = cs.onSurfaceVariant, textAlign = TextAlign.Center,
                        maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun Legend(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(text, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Horizontal ranked bar: label, bar, value. */
@Composable
fun RankRow(label: String, value: String, fraction: Float, sub: String? = null, color: Color = MaterialTheme.colorScheme.primary) {
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub != null) Text(sub + "  ", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = Biz.num, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(3.dp))
        Progress(fraction, color = color, height = 5.dp)
    }
}

/** Stacked 100% bar with legend, e.g. new vs repeat customers. */
@Composable
fun SplitBar(parts: List<Triple<String, Int, Color>>) {
    val total = parts.sumOf { it.second }.coerceAtLeast(1)
    Column {
        Row(Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
            parts.filter { it.second > 0 }.forEach { (_, v, c) -> Box(Modifier.weight(v.toFloat()).height(10.dp).background(c)) }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            parts.forEach { (l, v, c) -> Legend("$l $v (${(v * 100 / total)}%)", c) }
        }
    }
}

/** Compact data table. First column left-aligned, the rest right-aligned numbers. */
@Composable
fun DataTable(header: List<String>, rows: List<List<String>>, weights: List<Float> = List(header.size) { if (it == 0) 1.6f else 1f },
              emphasizeLast: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().background(cs.surfaceVariant, Biz.small).padding(horizontal = 6.dp, vertical = 5.dp)) {
            header.forEachIndexed { i, h ->
                Text(h, Modifier.weight(weights[i]), fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurfaceVariant,
                    textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1)
            }
        }
        rows.forEachIndexed { r, row ->
            val strong = emphasizeLast && r == rows.lastIndex
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 5.dp)) {
                row.forEachIndexed { i, c ->
                    Text(c, Modifier.weight(weights[i]), style = Biz.num, fontSize = 12.sp,
                        fontWeight = if (strong || i == 0) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (c.startsWith("−")) SkBrand.status.danger else Color.Unspecified)
                }
            }
            if (r < rows.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(cs.outlineVariant))
        }
    }
}

@Composable
fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.fillMaxWidth().padding(vertical = 16.dp), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center)
}

@Composable
fun Confirm(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, danger: Boolean = false) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = { Text(text, fontSize = 14.sp) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirm, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Remember-able mutable text state helper. */
@Composable
fun rememberText(key: Any?, initial: String) = remember(key) { mutableStateOf(initial) }
