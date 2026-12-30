@file:OptIn(ExperimentalMaterial3Api::class)

package com.sapnaskitchen.aiagent.coreui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.LocalStatusColors
import com.sapnaskitchen.aiagent.coreui.theme.MonoNumberStyle
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import kotlinx.coroutines.flow.Flow

// =====================================================================================================================
// Sapna's Kitchen design system v2 — reusable, stateless UI components. No business logic lives here.
// =====================================================================================================================

// ---------------------------------------------------------------- Interaction

/** Gentle press-down scale used by every tappable card and button. */
fun Modifier.pressScale(source: MutableInteractionSource): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, spring(stiffness = 600f), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
}

/** Soft, warm drop shadow plus hairline border: the standard card surface. */
@Composable
fun Modifier.skSurface(shape: RoundedCornerShape = RoundedCornerShape(Radius.card), elevated: Boolean = true): Modifier {
    val b = SkBrand.tokens
    return this
        .then(if (elevated && !b.isDark) Modifier.shadow(10.dp, shape, ambientColor = b.shadow, spotColor = b.shadow) else Modifier)
        .clip(shape)
        .background(MaterialTheme.colorScheme.surfaceContainerLow)
        .border(1.dp, b.cardBorder, shape)
}

// ---------------------------------------------------------------- Brand

/** The Sapna's Kitchen mark: chili→orange tile with the drumstick symbol. */
@Composable
fun SkLogoMark(size: Dp = 44.dp, modifier: Modifier = Modifier) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(SkBrand.tokens.hero)
            .semantics { contentDescription = "Sapna's Kitchen" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(SkIcons.Drumstick, null, tint = SkBrand.tokens.heroOn, modifier = Modifier.size(size * 0.6f))
    }
}

@Composable
fun SkWordmark(modifier: Modifier = Modifier, tagline: Boolean = true, onDark: Boolean = false) {
    val ink = if (onDark) SkBrand.tokens.heroOn else MaterialTheme.colorScheme.onBackground
    Column(modifier) {
        Text("Sapna's Kitchen", style = MaterialTheme.typography.titleLarge, color = ink, maxLines = 1)
        if (tagline) Text(
            "HOMEMADE CHICKEN · AI KITCHEN", style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.6.sp),
            color = if (onDark) SkBrand.tokens.heroMuted else MaterialTheme.colorScheme.primary, maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------- Screen scaffold

/**
 * Standard screen frame: editorial header (round back button, large title, subtitle), snackbar wired to [messages],
 * optional FAB and bottom bar.
 */
@Composable
fun SkScreen(
    title: String,
    onBack: (() -> Unit)? = null,
    subtitle: String? = null,
    messages: Flow<String>? = null,
    actions: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val snackbar = remember { SnackbarHostState() }
    if (messages != null) {
        LaunchedEffect(messages) { messages.collect { snackbar.showSnackbar(it) } }
    }
    Scaffold(
        topBar = {
            Row(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()
                    .padding(start = if (onBack != null) Spacing.md else Spacing.screen, end = Spacing.sm, top = Spacing.sm, bottom = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    RoundIconButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack)
                    Spacer(Modifier.width(Spacing.md))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) { actions() }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbar) { d ->
                Snackbar(d, shape = RoundedCornerShape(Radius.control), containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface)
            }
        },
        floatingActionButton = floatingActionButton,
        bottomBar = bottomBar,
        containerColor = MaterialTheme.colorScheme.background,
        content = content,
    )
}

@Composable
fun RoundIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier, tinted: Boolean = false) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.size(44.dp).pressScale(src).clip(CircleShape)
            .background(if (tinted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, SkBrand.tokens.cardBorder, CircleShape)
            .clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = if (tinted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp))
    }
}

// ---------------------------------------------------------------- Cards & layout

@Composable
fun SkCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentPadding: PaddingValues = PaddingValues(Spacing.lg),
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(Radius.card)
    val src = remember { MutableInteractionSource() }
    val b = SkBrand.tokens
    Column(
        modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.pressScale(src) else Modifier)
            .then(if (!b.isDark) Modifier.shadow(8.dp, shape, ambientColor = b.shadow, spotColor = b.shadow) else Modifier)
            .clip(shape).background(containerColor).border(1.dp, b.cardBorder, shape)
            .then(if (onClick != null) Modifier.clickable(interactionSource = src, indication = androidx.compose.material3.ripple(), onClick = onClick) else Modifier)
            .padding(contentPadding).animateContentSize(),
        content = content,
    )
}

/** Full-bleed brand card with the chili gradient. Used for the single most important status on a screen. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, brush: Brush = SkBrand.tokens.hero, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(modifier.fillMaxWidth().shadow(18.dp, shape, ambientColor = SkBrand.tokens.shadow, spotColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.33f)).clip(shape).background(brush)) {
        // Decorative drumstick watermark
        Icon(SkIcons.Drumstick, null, tint = SkBrand.tokens.heroOn.copy(alpha = 0.08f),
            modifier = Modifier.size(180.dp).align(Alignment.TopEnd).padding(top = 8.dp).graphicsLayer { translationX = 40f; rotationZ = -12f })
        Column(Modifier.padding(Spacing.xl), content = content)
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(top = Spacing.xl, bottom = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

@Composable
fun IconBadge(icon: ImageVector, tint: Color, background: Color, size: Int = 40) {
    Box(
        Modifier.size(size.dp).clip(RoundedCornerShape((size * 0.34f).dp)).background(background),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = tint, modifier = Modifier.size((size * 0.52f).dp)) }
}

/** Number that counts up when it first appears or changes. */
@Composable
fun AnimatedNumber(value: Long, format: (Long) -> String, style: androidx.compose.ui.text.TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified) {
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val v by animateFloatAsState(if (started) value.toFloat() else 0f, tween(900, easing = FastOutSlowInEasing), label = "num")
    Text(format(v.toLong()), style = style.merge(MonoNumberStyle), modifier = modifier, color = color, maxLines = 1)
}

@Composable
fun MetricTile(label: String, value: String, icon: ImageVector, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    SkCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        IconBadge(icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, 36)
        Spacer(Modifier.height(Spacing.md))
        Text(value, style = MaterialTheme.typography.headlineSmall.merge(MonoNumberStyle), maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
    }
}

/** KPI card with animated value, icon, accent and optional caption. */
@Composable
fun KpiCard(
    label: String,
    value: Long,
    format: (Long) -> String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    accent: Color = MaterialTheme.colorScheme.primary,
    caption: String? = null,
    onClick: (() -> Unit)? = null,
) {
    SkCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(Spacing.lg)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, accent, accent.copy(alpha = 0.12f), 36)
            Spacer(Modifier.weight(1f))
            if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(Spacing.md))
        AnimatedNumber(value, format, MaterialTheme.typography.headlineMedium)
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        if (caption != null) Text(caption, style = MaterialTheme.typography.labelSmall, color = accent, maxLines = 1)
    }
}

@Composable
fun KeyValueRow(key: String, value: String, modifier: Modifier = Modifier, emphasize: Boolean = false) {
    Row(modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
        Text(key, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.42f))
        Text(
            value,
            style = if (emphasize) MaterialTheme.typography.titleMedium.merge(MonoNumberStyle) else MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f),
        )
    }
}

/** Initials avatar with a deterministic warm tint. */
@Composable
fun Avatar(name: String, size: Dp = 44.dp, modifier: Modifier = Modifier) {
    val tints = SkBrand.tokens.chart
    val c = tints[(name.hashCode() and 0x7fffffff) % tints.size]
    val initials = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "#" }
    Box(modifier.size(size).clip(CircleShape).background(c.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
        Text(initials, style = MaterialTheme.typography.titleSmall, color = c)
    }
}

// ---------------------------------------------------------------- Status

enum class StatusTone { Success, Warning, Danger, Info, Neutral }

@Composable
fun toneColors(tone: StatusTone): Pair<Color, Color> {
    val s = LocalStatusColors.current
    return when (tone) {
        StatusTone.Success -> s.successContainer to s.onSuccessContainer
        StatusTone.Warning -> s.warningContainer to s.onWarningContainer
        StatusTone.Danger -> s.dangerContainer to s.onDangerContainer
        StatusTone.Info -> s.infoContainer to s.onInfoContainer
        StatusTone.Neutral -> s.neutralContainer to s.onNeutralContainer
    }
}

/** Live dot: pulses for Success (online / open). */
@Composable
fun StatusDot(tone: StatusTone, size: Dp = 8.dp, pulse: Boolean = tone == StatusTone.Success) {
    val (_, fg) = toneColors(tone)
    val a = if (pulse) rememberInfiniteTransition(label = "dot").animateFloat(1f, 0.35f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "a").value else 1f
    Box(Modifier.size(size).graphicsLayer { alpha = a }.clip(CircleShape).background(fg))
}

@Composable
fun StatusPill(text: String, tone: StatusTone, modifier: Modifier = Modifier) {
    val (bg, fg) = toneColors(tone)
    Row(
        modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(tone, 7.dp, pulse = false)
        Spacer(Modifier.width(6.dp))
        Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1)
    }
}

@Composable
fun InfoBanner(
    text: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val (bg, fg) = toneColors(tone)
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile)).background(bg).padding(horizontal = Spacing.lg, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(3.dp).height(28.dp).clip(CircleShape).background(fg.copy(alpha = 0.6f)))
        Spacer(Modifier.width(Spacing.md))
        if (icon != null) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.md))
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = fg, modifier = Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel, color = fg, fontWeight = FontWeight.Bold) }
        }
    }
}

// ---------------------------------------------------------------- Buttons

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.xl),
) {
    val src = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled && !loading,
        interactionSource = src,
        modifier = modifier.heightIn(min = 54.dp).pressScale(src),
        shape = RoundedCornerShape(Radius.control),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        colors = if (destructive) ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError,
        ) else ButtonDefaults.buttonColors(),
        contentPadding = contentPadding,
    ) {
        if (loading) {
            CircularProgressIndicator(
                Modifier.size(18.dp),
                strokeWidth = 2.dp,
                color = if (destructive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary,
            )
            Spacer(Modifier.width(Spacing.sm))
        } else if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp))
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    destructive: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(horizontal = Spacing.lg),
) {
    val src = remember { MutableInteractionSource() }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        interactionSource = src,
        modifier = modifier.heightIn(min = 54.dp).pressScale(src),
        shape = RoundedCornerShape(Radius.control),
        border = androidx.compose.foundation.BorderStroke(1.dp, if (enabled) MaterialTheme.colorScheme.outline else SkBrand.tokens.cardBorder),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            contentColor = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = contentPadding,
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(20.dp), tint = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(Spacing.sm))
        }
        Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- Inputs

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    unfocusedBorderColor = SkBrand.tokens.cardBorder,
    focusedBorderColor = MaterialTheme.colorScheme.primary,
)

@Composable
fun SkTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    supporting: String? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    minLines: Int = 1,
    secret: Boolean = false,
    enabled: Boolean = true,
    leadingIcon: ImageVector? = null,
    prefix: String? = null,
    suffix: String? = null,
    placeholder: String? = null,
) {
    var revealed by rememberSaveable { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        isError = error != null,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        shape = RoundedCornerShape(Radius.control),
        colors = fieldColors(),
        textStyle = MaterialTheme.typography.bodyLarge,
        placeholder = placeholder?.let { { Text(it) } },
        prefix = prefix?.let { { Text(it) } },
        suffix = suffix?.let { { Text(it) } },
        leadingIcon = leadingIcon?.let { { Icon(it, null, tint = MaterialTheme.colorScheme.primary) } },
        supportingText = (error ?: supporting)?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = if (secret) KeyboardType.Password else keyboardType,
            autoCorrectEnabled = !secret && keyboardType == KeyboardType.Text,
        ),
        visualTransformation = if (secret && !revealed) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = if (secret) {
            {
                IconButton(onClick = { revealed = !revealed }) {
                    Icon(
                        if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        if (revealed) "Hide" else "Show",
                    )
                }
            }
        } else null,
    )
}

@Composable
fun SkSearchField(query: String, onQueryChange: (String) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth(),
        placeholder = { Text(placeholder) },
        leadingIcon = { Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
        trailingIcon = if (query.isNotEmpty()) {
            { IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Default.Close, "Clear search") } }
        } else null,
        singleLine = true,
        shape = CircleShape,
        colors = fieldColors(),
    )
}

@Composable
fun <T> FilterChipRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyRow(modifier, horizontalArrangement = Arrangement.spacedBy(Spacing.sm), contentPadding = PaddingValues(vertical = Spacing.xs)) {
        items(options, key = { label(it) }) { option ->
            SkChip(label(option), option == selected) { onSelect(option) }
        }
    }
}

/** Pill chip: solid ink when selected, hairline when not. */
@Composable
fun SkChip(text: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    FilterChip(
        selected = selected, onClick = onClick, enabled = enabled,
        label = { Text(text, style = MaterialTheme.typography.labelLarge) },
        shape = CircleShape,
        modifier = Modifier.heightIn(min = 40.dp),
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            selectedContainerColor = MaterialTheme.colorScheme.onBackground,
            selectedLabelColor = MaterialTheme.colorScheme.background,
            labelColor = MaterialTheme.colorScheme.onSurface,
        ),
        border = FilterChipDefaults.filterChipBorder(enabled = enabled, selected = selected,
            borderColor = SkBrand.tokens.cardBorder, selectedBorderColor = Color.Transparent),
    )
}

/** Segmented control in a pill track. */
@Composable
fun <T> SegmentedTabs(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        options.forEach { o ->
            val sel = o == selected
            Box(
                Modifier.weight(1f).heightIn(min = 40.dp).clip(CircleShape)
                    .background(if (sel) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
                    .then(if (sel) Modifier.border(1.dp, SkBrand.tokens.cardBorder, CircleShape) else Modifier)
                    .clickable { onSelect(o) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(o), style = MaterialTheme.typography.labelLarge,
                    color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
        }
    }
}

// ---------------------------------------------------------------- Rows

@Composable
fun SettingsRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.tile))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .heightIn(min = 60.dp)
            .padding(horizontal = Spacing.sm, vertical = Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            IconBadge(icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), 40)
            Spacer(Modifier.width(Spacing.lg))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            trailing != null -> trailing()
            onClick != null -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    SettingsRow(
        title = title, subtitle = subtitle, icon = icon, modifier = modifier,
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        trailing = {
            Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled,
                colors = SwitchDefaults.colors(checkedTrackColor = MaterialTheme.colorScheme.primary,
                    uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest, uncheckedBorderColor = Color.Transparent,
                    uncheckedThumbColor = MaterialTheme.colorScheme.surfaceContainerLow))
        },
    )
}

// ---------------------------------------------------------------- Charts (Canvas, no library)

/** Vertical bars with labels underneath. Values are drawn relative to the largest one. */
@Composable
fun BarChart(values: List<Float>, labels: List<String>, modifier: Modifier = Modifier, highlightLast: Boolean = true, height: Dp = 140.dp) {
    val bar = MaterialTheme.colorScheme.primary
    val muted = MaterialTheme.colorScheme.primary.copy(alpha = 0.22f)
    val grid = SkBrand.tokens.cardBorder
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val p by animateFloatAsState(if (shown) 1f else 0f, tween(800, easing = FastOutSlowInEasing), label = "bars")
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(height)) {
            val max = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
            val n = values.size.coerceAtLeast(1)
            val slot = size.width / n
            val w = slot * 0.56f
            for (i in 0..3) { val y = size.height * i / 3f; drawLine(grid, Offset(0f, y), Offset(size.width, y), 1.dp.toPx()) }
            values.forEachIndexed { i, v ->
                val h = (v / max) * size.height * p
                val x = slot * i + (slot - w) / 2
                drawRoundRect(if (highlightLast && i == values.lastIndex || !highlightLast) bar else muted,
                    Offset(x, size.height - h), Size(w, h.coerceAtLeast(if (v > 0) 4f else 2f)), CornerRadius(w / 3, w / 3))
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            labels.forEach { Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center, maxLines = 1) }
        }
    }
}

/** Smooth area line chart. */
@Composable
fun AreaChart(values: List<Float>, modifier: Modifier = Modifier, height: Dp = 120.dp) {
    val line = MaterialTheme.colorScheme.primary
    val dotCenter = MaterialTheme.colorScheme.surface
    Canvas(modifier.fillMaxWidth().height(height)) {
        if (values.size < 2) return@Canvas
        val max = (values.maxOrNull() ?: 0f).coerceAtLeast(1f)
        val pts = values.mapIndexed { i, v -> Offset(size.width * i / (values.size - 1), size.height - (v / max) * size.height * 0.9f - 4f) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 1 until pts.size) {
                val a = pts[i - 1]; val b = pts[i]; val cx = (a.x + b.x) / 2
                cubicTo(cx, a.y, cx, b.y, b.x, b.y)
            }
        }
        val fill = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(line.copy(alpha = 0.28f), line.copy(alpha = 0f))))
        drawPath(path, line, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        drawCircle(line, 5.dp.toPx(), pts.last()); drawCircle(dotCenter, 2.5.dp.toPx(), pts.last())
    }
}

/** Horizontal proportion bar row (label · bar · value). */
@Composable
fun RankBar(label: String, value: String, fraction: Float, color: Color = MaterialTheme.colorScheme.primary) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row { Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(value, style = MaterialTheme.typography.labelLarge.merge(MonoNumberStyle)) }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(color))
        }
    }
}

// ---------------------------------------------------------------- States

/** Shimmering placeholder block for loading skeletons. */
@Composable
fun Skeleton(modifier: Modifier = Modifier, shape: RoundedCornerShape = RoundedCornerShape(Radius.tile)) {
    val t = rememberInfiniteTransition(label = "sk").animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(850), RepeatMode.Reverse), label = "a").value
    Box(modifier.clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = t)))
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier.fillMaxWidth().padding(horizontal = Spacing.xxl, vertical = Spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(112.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(112.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)))
            Box(Modifier.size(76.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer))
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
        }
        Spacer(Modifier.height(Spacing.xl))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(Spacing.sm))
        Text(
            message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(max = 320.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(Spacing.xl))
            PrimaryButton(actionLabel, onAction)
        }
    }
}

@Composable
fun LoadingState(modifier: Modifier = Modifier, message: String = "Loading…") {
    Column(modifier.fillMaxSize().padding(Spacing.screen), verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        Skeleton(Modifier.fillMaxWidth().height(120.dp), RoundedCornerShape(Radius.card))
        repeat(3) { Skeleton(Modifier.fillMaxWidth().height(76.dp), RoundedCornerShape(Radius.card)) }
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.semantics { contentDescription = message })
    }
}

@Composable
fun ErrorState(message: String, modifier: Modifier = Modifier, onRetry: (() -> Unit)? = null) {
    EmptyState(
        icon = Icons.Default.ErrorOutline, title = "Something went wrong", message = message,
        modifier = modifier, actionLabel = if (onRetry != null) "Try again" else null, onAction = onRetry,
    )
}

// ---------------------------------------------------------------- Dialogs & sheets

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    dismissLabel: String = "Cancel",
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(confirmLabel, color = if (destructive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(dismissLabel) } },
    )
}

@Composable
fun SkBottomSheet(onDismiss: () -> Unit, title: String, content: @Composable ColumnScope.() -> Unit) {
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = state,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = {
            Box(Modifier.padding(top = Spacing.md, bottom = Spacing.sm).size(44.dp, 5.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.outline))
        },
    ) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = Spacing.xl).padding(bottom = Spacing.xxl),
        ) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(Spacing.lg))
            content()
        }
    }
}

/** Small decorative container for item thumbnails (menu dishes etc.). */
@Composable
fun DishThumb(icon: ImageVector, modifier: Modifier = Modifier, size: Dp = 64.dp, content: (@Composable BoxScope.() -> Unit)? = null) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(size * 0.3f)).background(SkBrand.tokens.warm),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, null, tint = SkBrand.tokens.heroOn, modifier = Modifier.size(size * 0.5f))
        content?.invoke(this)
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(SkBrand.tokens.cardBorder))
}

@Composable
fun SurfacePanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.tile), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(Spacing.md), content = content)
    }
}
