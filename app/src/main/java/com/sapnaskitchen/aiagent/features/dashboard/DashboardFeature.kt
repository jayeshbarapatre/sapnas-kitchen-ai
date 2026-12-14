package com.sapnaskitchen.aiagent.features.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.HourglassTop
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.OutdoorGrill
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.Notifications
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.startOfDay
import com.sapnaskitchen.aiagent.core.network.Connectivity
import com.sapnaskitchen.aiagent.core.network.ConnectivityObserver
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SettingsRow
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.icon
import com.sapnaskitchen.aiagent.coreui.components.toneColors
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.MonoNumberStyle
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.components.*
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.statusBarsPadding
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.AiDisplayState
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.features.settings.OnResume
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

private const val DAY_MS = 24L * 60 * 60 * 1000

// ============================================================ State

/** Owner-facing integration states shown on the dashboard. */
enum class HealthDisplay(val label: String, val tone: StatusTone) {
    CONNECTED("Connected", StatusTone.Success),
    CONFIGURED("Configured", StatusTone.Info),
    TESTING("Testing", StatusTone.Info),
    NOT_CONFIGURED("Not Configured", StatusTone.Neutral),
    DISCONNECTED("Disconnected", StatusTone.Warning),
    ERROR("Error", StatusTone.Danger),
}

fun IntegrationHealth.display(): HealthDisplay = when (state) {
    ConnectionState.CONNECTED -> HealthDisplay.CONNECTED
    ConnectionState.NOT_TESTED -> HealthDisplay.CONFIGURED
    ConnectionState.TESTING -> HealthDisplay.TESTING
    ConnectionState.NOT_CONFIGURED -> HealthDisplay.NOT_CONFIGURED
    ConnectionState.FAILED -> if (networkError) HealthDisplay.DISCONNECTED else HealthDisplay.ERROR
}

enum class PorterDisplay(val label: String, val tone: StatusTone) {
    AVAILABLE("Integration Available", StatusTone.Success),
    NOT_VERIFIED("Integration Not Verified", StatusTone.Info),
    NOT_CONFIGURED("Integration Not Configured", StatusTone.Neutral),
}

data class DashboardUiState(
    val loading: Boolean = true,
    val settings: OwnerSettings = OwnerSettings(),
    val health: List<IntegrationHealth> = emptyList(),
    val stats: DashboardStats = DashboardStats(),
    val connectivity: Connectivity = Connectivity.ONLINE,
    val chats: com.sapnaskitchen.aiagent.domain.repository.ChatAttention = com.sapnaskitchen.aiagent.domain.repository.ChatAttention(),
) {
    fun healthOf(type: IntegrationType) = health.firstOrNull { it.type == type }
    val aiDisplay: AiDisplayState get() = OwnerControlRules.aiDisplayState(settings, health)
    val porterDisplay: PorterDisplay get() = when (healthOf(IntegrationType.PORTER)?.state) {
        ConnectionState.CONNECTED -> PorterDisplay.AVAILABLE
        ConnectionState.NOT_CONFIGURED, null -> PorterDisplay.NOT_CONFIGURED
        else -> PorterDisplay.NOT_VERIFIED
    }
    val failingIntegrations: List<IntegrationHealth> get() = health.filter { it.state == ConnectionState.FAILED }
    /** Items that need the owner's attention (drives the notification bell). */
    val attentionCount: Int get() =
        (if (stats.pendingApproval > 0) 1 else 0) + (if (stats.manualReview > 0) 1 else 0) +
            (if (stats.ready > 0) 1 else 0) + failingIntegrations.size + (if (!settings.setupCompleted) 1 else 0) +
            (if (chats.drafts > 0) 1 else 0) + (if (chats.takenOver > 0) 1 else 0)
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    observeHealth: ObserveIntegrationHealthUseCase,
    orders: OrderRepository,
    connectivity: ConnectivityObserver,
    private val clock: Clock,
    private val ownerControl: OwnerControlUseCase,
    conversations: com.sapnaskitchen.aiagent.domain.repository.ConversationRepository,
) : ViewModel() {

    /** Start of the current day; re-emits after midnight so "today" stays correct while the app is open. */
    private val dayStart = flow {
        while (true) {
            emit(startOfDay(clock.now()))
            delay(60_000)
        }
    }.distinctUntilChanged()

    val state: StateFlow<DashboardUiState> = combine(
        settingsRepository.settings,
        observeHealth(),
        dayStart.flatMapLatest { orders.observeDashboardStats(it) },
        connectivity.status,
        conversations.observeAttention(),
    ) { settings, health, stats, net, chats ->
        DashboardUiState(false, settings, health, stats, net, chats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    /** Last orders (any status) for the "Recent orders" list. Read-only. */
    val recent: StateFlow<List<com.sapnaskitchen.aiagent.domain.model.Order>?> = orders.observeOrders()
        .map<List<com.sapnaskitchen.aiagent.domain.model.Order>, List<com.sapnaskitchen.aiagent.domain.model.Order>?> { it.sortedByDescending { o -> o.createdAt }.take(4) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Orders per day for the last 7 days (oldest first), counted from orders stored on this phone. */
    val weekActivity: StateFlow<List<Int>> = dayStart.flatMapLatest { today ->
        val from = today - 6 * DAY_MS
        orders.observeOrdersCreatedSince(from).map { list ->
            List(7) { d -> list.count { o -> o.createdAt >= from + d * DAY_MS && o.createdAt < from + (d + 1) * DAY_MS } }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), List(7) { 0 })

    private val _blocked = MutableStateFlow<ActionResult.Blocked?>(null)
    val blocked = _blocked.asStateFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun setKitchen(target: KitchenStatus) = run(ownerControl::setKitchenStatus, target,
        if (target == KitchenStatus.OPEN) "Kitchen OPEN. Pending orders still need your approval." else "Kitchen CLOSED. Enquiries and order requests are still collected.")
    fun setAi(target: AiStatus) = run(ownerControl::setAiStatus, target,
        if (target == AiStatus.ACTIVE) "AI resumed" else "All AI paused")
    fun setPorterAutomation(enable: Boolean) = run(ownerControl::setPorterAutomation, enable,
        "Porter automation ${if (enable) "ON" else "OFF"}")
    fun dismissBlocked() { _blocked.value = null }

    private fun <T> run(action: suspend (T) -> ActionResult, arg: T, success: String) = viewModelScope.launch {
        when (val r = action(arg)) {
            ActionResult.Success -> _messages.send(success)
            is ActionResult.Blocked -> _blocked.value = r
        }
    }
}

// ============================================================ Screen

class DashboardActions(
    val openSetup: () -> Unit,
    val newOrder: () -> Unit,
    val orders: () -> Unit,
    val conversations: () -> Unit,
    val kitchen: () -> Unit,
    val porter: () -> Unit,
    val menu: () -> Unit,
    val apiConfig: () -> Unit,
    val businessSettings: () -> Unit,
    val settings: () -> Unit,
    val permissions: () -> Unit,
    val integration: (IntegrationType) -> Unit,
    val openOrder: (Long) -> Unit = {},
    val aiAgent: () -> Unit = {},
    val customers: () -> Unit = {},
    val reports: () -> Unit = {},
)

@Composable
fun DashboardScreen(actions: DashboardActions, vm: DashboardViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val blocked by vm.blocked.collectAsStateWithLifecycle()
    val recent by vm.recent.collectAsStateWithLifecycle()
    val week by vm.weekActivity.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    var showAlerts by rememberSaveable { mutableStateOf(false) }

    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(start = Spacing.screen, end = Spacing.screen, bottom = Spacing.xxl),
            verticalArrangement = Arrangement.spacedBy(Spacing.md),
        ) {
            item(key = "header") { DashboardHeader(state, onAlerts = { showAlerts = true }, onSettings = actions.settings) }
            if (!state.loading && !state.settings.setupCompleted) {
                item(key = "setup") {
                    InfoBanner("Finish the owner setup to open the kitchen.", StatusTone.Warning,
                        icon = Icons.Default.ReportProblem, actionLabel = "Set up", onAction = actions.openSetup)
                }
            }
            item(key = "kitchen") {
                if (state.loading) Skeleton(Modifier.fillMaxWidth().height(260.dp), RoundedCornerShape(28.dp))
                else KitchenHero(state, onOpen = { vm.setKitchen(KitchenStatus.OPEN) }, onClose = { vm.setKitchen(KitchenStatus.CLOSED) },
                    onSetup = actions.openSetup)
            }
            item(key = "chips") { StatusStrip(state, actions) }

            item(key = "today") { SectionHeader("Today") { TextButton(onClick = actions.reports) { Text("Analytics") } } }
            item(key = "kpis") {
                if (state.loading) KpiSkeleton()
                else if (state.stats.isEmpty) EmptyTodayCard(actions.newOrder, actions.menu)
                else KpiGrid(state.stats, actions)
            }
            item(key = "pipeline") { if (!state.loading && !state.stats.isEmpty) PipelineCard(state.stats, actions) }

            item(key = "chart") { ActivityCard(week) }

            item(key = "recent-h") { SectionHeader("Recent orders") { TextButton(onClick = actions.orders) { Text("See all") } } }
            item(key = "recent") { RecentOrders(recent, actions) }

            item(key = "controls-h") { SectionHeader("Controls") }
            item(key = "ai") {
                AiStatusCard(state.aiDisplay, onPause = { vm.setAi(AiStatus.PAUSED) }, onResume = { vm.setAi(AiStatus.ACTIVE) },
                    onConfigure = actions.apiConfig, onOpen = actions.aiAgent)
            }
            item(key = "porter") {
                PorterStatusCard(state.settings.porterAutomationEnabled, state.porterDisplay,
                    onToggle = { vm.setPorterAutomation(it) }, onOpenPorter = actions.porter)
            }

            item(key = "health-h") { SectionHeader("Integration health") { TextButton(onClick = actions.apiConfig) { Text("Manage") } } }
            item(key = "health") { HealthGrid(state.health, actions.integration) }

            item(key = "qa-h") { SectionHeader("Quick actions") }
            item(key = "qa") { QuickActions(actions) }
        }
    }

    blocked?.let { b ->
        AlertDialog(
            onDismissRequest = vm::dismissBlocked,
            icon = { Icon(Icons.Default.ReportProblem, null, tint = MaterialTheme.colorScheme.error) },
            title = { Text("Not available yet") },
            text = { Text(b.reasons.joinToString("\n") { "• $it" }) },
            confirmButton = { TextButton(onClick = vm::dismissBlocked) { Text("OK") } },
            shape = RoundedCornerShape(28.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )
    }
    if (showAlerts) AlertsSheet(state, actions, onDismiss = { showAlerts = false })
}

// ============================================================ Header

@Composable
private fun DashboardHeader(state: DashboardUiState, onAlerts: () -> Unit, onSettings: () -> Unit) {
    val now by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(60_000 - value % 60_000) // tick on each minute boundary
        }
    }
    val context = LocalContext.current
    var notifTick by remember { mutableIntStateOf(0) }
    OnResume { notifTick++ }
    val notificationsAllowed = remember(notifTick) { Notifications.canPost(context) }
    val attention = state.attentionCount + if (notificationsAllowed) 0 else 1
    val hour = remember(now) { java.util.Calendar.getInstance().apply { timeInMillis = now }.get(java.util.Calendar.HOUR_OF_DAY) }
    val greeting = when (hour) { in 5..11 -> "Good morning"; in 12..16 -> "Good afternoon"; else -> "Good evening" }

    Column(Modifier.padding(top = Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SkLogoMark(48.dp)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(greeting, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(state.settings.businessName, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BadgedBox(badge = { if (attention > 0) Badge(containerColor = MaterialTheme.colorScheme.primary) { Text(attention.toString()) } }) {
                RoundIconButton(if (attention > 0) Icons.Default.Notifications else Icons.Default.NotificationsNone, "Alerts ($attention)", onAlerts)
            }
            Spacer(Modifier.width(Spacing.sm))
            RoundIconButton(SkIcons.Gear, "Settings", onSettings)
        }
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                SimpleDateFormat("EEEE, d MMMM · h:mm a", Locale("en", "IN")).format(Date(now)),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            ConnectivityChip(state.connectivity)
        }
    }
}

@Composable
private fun ConnectivityChip(c: Connectivity) {
    val (tone, icon) = when (c) {
        Connectivity.ONLINE -> StatusTone.Success to Icons.Default.Cloud
        Connectivity.NO_INTERNET -> StatusTone.Warning to Icons.Default.CloudOff
        Connectivity.OFFLINE -> StatusTone.Danger to Icons.Default.WifiOff
    }
    val (bg, fg) = toneColors(tone)
    Row(
        Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(c.label, style = MaterialTheme.typography.labelMedium, color = fg)
    }
}

// ============================================================ Kitchen hero

@Composable
private fun KitchenHero(state: DashboardUiState, onOpen: () -> Unit, onClose: () -> Unit, onSetup: () -> Unit) {
    val status = state.settings.kitchenStatus
    val pending = state.stats.pendingApproval
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var confirmOpen by rememberSaveable { mutableStateOf(false) }
    val b = SkBrand.tokens
    val brush = if (status == KitchenStatus.OPEN) b.hero else b.warm
    HeroCard(brush = brush) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(CircleShape).background(b.heroOn.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (status == KitchenStatus.OPEN) b.heroOn else b.heroMuted))
                Spacer(Modifier.width(6.dp))
                Text("KITCHEN", style = MaterialTheme.typography.labelMedium, color = b.heroOn)
            }
        }
        Spacer(Modifier.height(Spacing.md))
        AnimatedContent(status, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(250)) }, label = "kitchenStatus") { s ->
            Text(
                when (s) { KitchenStatus.OPEN -> "OPEN"; KitchenStatus.CLOSED -> "CLOSED"; KitchenStatus.NEEDS_OWNER_SETUP -> "NEEDS OWNER SETUP" },
                style = MaterialTheme.typography.displaySmall, color = b.heroOn,
            )
        }
        Text(
            when (status) {
                KitchenStatus.OPEN -> "Accepting orders. Every order still follows your approval rules."
                KitchenStatus.CLOSED -> "Enquiries and order requests are still collected and wait for your confirmation."
                KitchenStatus.NEEDS_OWNER_SETUP -> "Add your business address and pickup details to start."
            },
            style = MaterialTheme.typography.bodyMedium, color = b.heroMuted,
        )
        Spacer(Modifier.height(Spacing.lg))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Delivered revenue today", style = MaterialTheme.typography.labelMedium, color = b.heroMuted)
                AnimatedNumber(state.stats.revenueTodayPaise, { formatRupees(it) }, MaterialTheme.typography.headlineMedium, color = b.heroOn)
            }
            if (pending > 0 && status != KitchenStatus.NEEDS_OWNER_SETUP) {
                Text("$pending awaiting your approval", style = MaterialTheme.typography.labelMedium, color = b.heroOn,
                    modifier = Modifier.clip(CircleShape).background(b.heroOn.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 6.dp))
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        if (status == KitchenStatus.NEEDS_OWNER_SETUP) {
            HeroButton("Complete setup", onSetup, Modifier.fillMaxWidth(), filled = true)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                HeroButton("Open Kitchen", { confirmOpen = true }, Modifier.weight(1f), enabled = status != KitchenStatus.OPEN, filled = true)
                HeroButton("Close Kitchen", { confirmClose = true }, Modifier.weight(1f), enabled = status != KitchenStatus.CLOSED, filled = false)
            }
        }
    }
    if (confirmOpen) {
        ConfirmDialog("Open the kitchen?", "Pending order requests are NOT confirmed automatically — review them in Orders.",
            "Open kitchen", onOpen, { confirmOpen = false })
    }
    if (confirmClose) {
        ConfirmDialog("Close the kitchen?", "Existing orders continue. New enquiries and order requests are still collected and kept pending for you.",
            "Close kitchen", onClose, { confirmClose = false }, destructive = true)
    }
}

@Composable
private fun HeroButton(text: String, onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true, filled: Boolean) {
    val b = SkBrand.tokens
    val shape = RoundedCornerShape(Radius.control)
    Box(
        modifier.heightIn(min = 52.dp).clip(shape)
            .background(if (filled && enabled) b.heroOn else b.heroOn.copy(alpha = if (enabled) 0f else 0.12f))
            .border(1.5.dp, b.heroOn.copy(alpha = if (enabled) 0.7f else 0.0f), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge,
            color = if (filled && enabled) MaterialTheme.colorScheme.primary else b.heroOn.copy(alpha = if (enabled) 1f else 0.55f))
    }
}

// ============================================================ Status strip

@Composable
private fun StatusStrip(state: DashboardUiState, a: DashboardActions) {
    val ai = state.aiDisplay
    val wa = state.healthOf(IntegrationType.WHATSAPP)?.display() ?: HealthDisplay.NOT_CONFIGURED
    val chips = listOf(
        Quad("AI agent", ai.label.lowercase().replaceFirstChar { it.uppercase() }, when (ai) { AiDisplayState.ACTIVE -> StatusTone.Success; AiDisplayState.PAUSED -> StatusTone.Warning; else -> StatusTone.Neutral },
            SkIcons.Sparkle, a.aiAgent),
        Quad("WhatsApp", wa.label, wa.tone, SkIcons.Inbox, a.conversations),
        Quad("Kitchen", state.settings.kitchenStatus.name.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() },
            state.settings.kitchenStatus.tone(), SkIcons.CookingPot, a.kitchen),
        Quad("Porter", if (state.settings.porterAutomationEnabled) "Automation on" else "Manual", state.porterDisplay.tone, SkIcons.Scooter, a.porter),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        chips.chunked(2).forEach { col ->
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                col.forEach { c ->
                    SkCard(onClick = c.onClick, contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(c.icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), 34)
                            Spacer(Modifier.width(Spacing.sm))
                            Column(Modifier.weight(1f)) {
                                Text(c.title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    StatusDot(c.tone, 7.dp)
                                    Spacer(Modifier.width(5.dp))
                                    Text(c.value, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class Quad(val title: String, val value: String, val tone: StatusTone, val icon: ImageVector, val onClick: () -> Unit)

// ============================================================ KPIs

@Composable
private fun KpiGrid(stats: DashboardStats, a: DashboardActions) {
    val n: (Long) -> String = { it.toString() }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            KpiCard("Orders today", stats.ordersToday.toLong(), n, SkIcons.Receipt, Modifier.weight(1f), onClick = a.orders)
            KpiCard("Pending approval", stats.pendingApproval.toLong(), n, Icons.Default.PendingActions, Modifier.weight(1f),
                accent = if (stats.pendingApproval > 0) SkBrand.status.onWarningContainer else MaterialTheme.colorScheme.primary,
                caption = if (stats.pendingApproval > 0) "Needs you" else null, onClick = a.orders)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            KpiCard("Delivered today", stats.deliveredToday.toLong(), n, Icons.Default.TaskAlt, Modifier.weight(1f),
                accent = SkBrand.status.onSuccessContainer, onClick = a.orders)
            KpiCard("Active orders", stats.activeOrders.toLong(), n, SkIcons.CookingPot, Modifier.weight(1f),
                accent = MaterialTheme.colorScheme.secondary, onClick = a.kitchen)
        }
    }
}

@Composable
private fun KpiSkeleton() {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        repeat(2) {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                Skeleton(Modifier.weight(1f).height(132.dp), RoundedCornerShape(Radius.card))
                Skeleton(Modifier.weight(1f).height(132.dp), RoundedCornerShape(Radius.card))
            }
        }
    }
}

private data class StatTile(val label: String, val value: Int, val icon: ImageVector, val highlight: Boolean, val onClick: () -> Unit)

/** Every workflow counter, compact. Nothing from the previous dashboard is dropped. */
@Composable
private fun PipelineCard(stats: DashboardStats, actions: DashboardActions) {
    val tiles = listOf(
        StatTile("Enquiries", stats.enquiries, Icons.Default.Forum, false, actions.conversations),
        StatTile("Confirmed", stats.confirmed, Icons.Default.ThumbUp, false, actions.kitchen),
        StatTile("Preparing", stats.preparing, Icons.Default.OutdoorGrill, false, actions.kitchen),
        StatTile("Ready", stats.ready, Icons.Default.HourglassTop, stats.ready > 0, actions.porter),
        StatTile("Porter bookings", stats.porterBookings, Icons.Default.LocalShipping, false, actions.porter),
        StatTile("Manual review", stats.manualReview, Icons.Default.ReportProblem, stats.manualReview > 0, actions.orders),
    )
    SkCard(contentPadding = PaddingValues(Spacing.md)) {
        Text("Order pipeline", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = Spacing.sm, top = Spacing.xs, bottom = Spacing.sm))
        tiles.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                row.forEach { t ->
                    val (bg, fg) = if (t.highlight) toneColors(StatusTone.Warning) else Color.Transparent to MaterialTheme.colorScheme.onSurface
                    Column(
                        Modifier.weight(1f).clip(RoundedCornerShape(Radius.tile)).background(bg).clickable(onClick = t.onClick)
                            .padding(Spacing.sm),
                    ) {
                        Icon(t.icon, null, tint = if (t.highlight) fg else MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.height(Spacing.xs))
                        AnimatedContent(t.value, label = t.label) { Text(it.toString(), style = MaterialTheme.typography.titleLarge.merge(MonoNumberStyle), color = fg) }
                        Text(t.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Text("Counts come from orders and chats stored on this phone. Confirmed, preparing, ready and manual review show all open orders; the rest are today only.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(Spacing.sm))
    }
}

@Composable
private fun ActivityCard(week: List<Int>) {
    val labels = remember {
        val f = SimpleDateFormat("EEE", Locale("en", "IN"))
        List(7) { i -> f.format(Date(System.currentTimeMillis() - (6 - i) * DAY_MS)).take(2) }
    }
    SkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Order activity", style = MaterialTheme.typography.titleSmall)
                Text("Last 7 days · orders created", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedNumber(week.sum().toLong(), { it.toString() }, MaterialTheme.typography.headlineSmall)
        }
        Spacer(Modifier.height(Spacing.lg))
        if (week.all { it == 0 }) {
            Text("No orders in the last 7 days yet. The chart fills in from real orders.", style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(Spacing.sm))
        }
        BarChart(week.map { it.toFloat() }, labels, height = 110.dp)
    }
}

@Composable
private fun RecentOrders(recent: List<com.sapnaskitchen.aiagent.domain.model.Order>?, a: DashboardActions) {
    when {
        recent == null -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) { repeat(2) { Skeleton(Modifier.fillMaxWidth().height(72.dp), RoundedCornerShape(Radius.card)) } }
        recent.isEmpty() -> SkCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconBadge(SkIcons.Receipt, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer, 40)
                Spacer(Modifier.width(Spacing.md))
                Text("No orders yet. New orders will show here.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
        }
        else -> SkCard(contentPadding = PaddingValues(Spacing.sm)) {
            recent.forEachIndexed { i, o ->
                val st = o.status.stage()
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile)).clickable { a.openOrder(o.id) }.padding(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Avatar(o.customerName, 40.dp)
                    Spacer(Modifier.width(Spacing.md))
                    Column(Modifier.weight(1f)) {
                        Text(o.customerName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("#${o.orderNumber} · ${st.label}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                    }
                    Text(formatRupees(o.totalPaise), style = MaterialTheme.typography.titleSmall.merge(MonoNumberStyle))
                }
                if (i < recent.lastIndex) com.sapnaskitchen.aiagent.coreui.components.Divider(Modifier.padding(horizontal = Spacing.sm))
            }
        }
    }
}

@Composable
private fun EmptyTodayCard(onNewOrder: () -> Unit, onMenu: () -> Unit) {
    SkCard(contentPadding = PaddingValues(Spacing.xl)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            DishThumb(SkIcons.CurryBowl, size = 72.dp)
            Spacer(Modifier.height(Spacing.md))
            Text("No orders yet today", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                "Statistics fill in as orders and enquiries arrive. Take a phone order manually, or set up your menu first.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Spacing.lg))
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                SecondaryButton("Menu", onMenu, Modifier.weight(1f), icon = SkIcons.Restaurant)
                PrimaryButton("Add order", onNewOrder, Modifier.weight(1f), icon = Icons.Default.AddShoppingCart)
            }
        }
    }
}

// ============================================================ Control cards

@Composable
private fun AiStatusCard(display: AiDisplayState, onPause: () -> Unit, onResume: () -> Unit, onConfigure: () -> Unit, onOpen: () -> Unit) {
    val tone = when (display) {
        AiDisplayState.ACTIVE -> StatusTone.Success
        AiDisplayState.PAUSED -> StatusTone.Warning
        AiDisplayState.NOT_CONFIGURED -> StatusTone.Neutral
    }
    SkCard(onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(SkIcons.Sparkle, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text("AI agent", style = MaterialTheme.typography.titleMedium)
                Text("Open control centre", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            AnimatedContent(display, label = "aiPill") { StatusPill(it.label, tone) }
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(
            when (display) {
                AiDisplayState.ACTIVE -> "You have authorised AI. The global pause overrides every chat. The reply engine is not installed in this version, so nothing is sent automatically yet."
                AiDisplayState.PAUSED -> "AI will not reply to anyone. Resuming needs OpenAI and WhatsApp to pass a real connection test."
                AiDisplayState.NOT_CONFIGURED -> "Add and verify OpenAI and WhatsApp before AI can be resumed."
            },
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Spacing.md))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton("Pause All AI", onPause, Modifier.weight(1f), enabled = display == AiDisplayState.ACTIVE, destructive = true)
            if (display == AiDisplayState.NOT_CONFIGURED) PrimaryButton("Configure", onConfigure, Modifier.weight(1f))
            else PrimaryButton("Resume AI", onResume, Modifier.weight(1f), enabled = display != AiDisplayState.ACTIVE)
        }
    }
}

@Composable
private fun PorterStatusCard(automation: Boolean, display: PorterDisplay, onToggle: (Boolean) -> Unit, onOpenPorter: () -> Unit) {
    SkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(SkIcons.Scooter, MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.secondaryContainer)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text("Porter", style = MaterialTheme.typography.titleMedium)
                Text(if (automation) "Automation ON" else "Automation OFF", style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = automation, onCheckedChange = onToggle)
        }
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            if (!automation) StatusPill("Manual Booking", StatusTone.Info)
            StatusPill(display.label, display.tone)
        }
        Spacer(Modifier.height(Spacing.md))
        SecondaryButton("Porter deliveries", onOpenPorter, Modifier.fillMaxWidth(), icon = SkIcons.Scooter)
    }
}

// ============================================================ Integration health

@Composable
private fun HealthGrid(health: List<IntegrationHealth>, onOpen: (IntegrationType) -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    OnResume { tick++ }
    val notificationAccess = remember(tick) { ExternalApps.isNotificationAccessGranted(context) }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        health.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { h ->
                    val d = h.display()
                    SkCard(Modifier.weight(1f), onClick = { onOpen(h.type) }, contentPadding = PaddingValues(Spacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconBadge(h.type.icon(), MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), 32)
                            Spacer(Modifier.width(Spacing.sm))
                            Text(if (h.type == IntegrationType.MAPS) "Google Maps" else h.type.displayName,
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.height(Spacing.sm))
                        StatusPill(d.label, d.tone)
                        if (h.type == IntegrationType.WHATSAPP && !notificationAccess) {
                            Spacer(Modifier.height(Spacing.xs))
                            StatusPill("Permission Required", StatusTone.Warning)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

// ============================================================ Quick actions

@Composable
private fun QuickActions(a: DashboardActions) {
    val items = listOf(
        Triple("Add Manual Order", Icons.Default.AddShoppingCart, a.newOrder),
        Triple("View All Orders", SkIcons.Receipt, a.orders),
        Triple("View Conversations", SkIcons.Inbox, a.conversations),
        Triple("Kitchen READY Update", SkIcons.CookingPot, a.kitchen),
        Triple("Porter Deliveries", SkIcons.Scooter, a.porter),
        Triple("Manage Menu", SkIcons.Restaurant, a.menu),
        Triple("Customers", SkIcons.Users, a.customers),
        Triple("Analytics", SkIcons.Chart, a.reports),
        Triple("Integration Settings", Icons.Default.Key, a.apiConfig),
        Triple("Business Settings", Icons.Default.Business, a.businessSettings),
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { (label, icon, onClick) ->
                    SkCard(Modifier.weight(1f), onClick = onClick, contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 40.dp)) {
                            IconBadge(icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), 36)
                            Spacer(Modifier.width(Spacing.sm))
                            Text(label, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ Alerts

@Composable
private fun AlertsSheet(state: DashboardUiState, a: DashboardActions, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val go: (() -> Unit) -> () -> Unit = { f -> { onDismiss(); f() } }
    SkBottomSheet(onDismiss = onDismiss, title = "Needs your attention") {
        var any = false
        if (!state.settings.setupCompleted) { any = true
            SettingsRow("Owner setup is incomplete", subtitle = "Kitchen cannot be opened yet", icon = Icons.Default.ReportProblem, onClick = go(a.openSetup)) }
        if (state.stats.pendingApproval > 0) { any = true
            SettingsRow("${state.stats.pendingApproval} order(s) awaiting approval", subtitle = "Nothing is confirmed without you", icon = Icons.Default.PendingActions, onClick = go(a.orders)) }
        if (state.stats.manualReview > 0) { any = true
            SettingsRow("${state.stats.manualReview} order(s) need manual review", subtitle = "e.g. received while the kitchen was closed", icon = Icons.Default.ReportProblem, onClick = go(a.orders)) }
        if (state.chats.drafts > 0) { any = true
            SettingsRow("${state.chats.drafts} reply draft(s) not sent", subtitle = "Review and send them from WhatsApp", icon = Icons.Default.PendingActions, onClick = go(a.conversations)) }
        if (state.chats.takenOver > 0) { any = true
            SettingsRow("${state.chats.takenOver} chat(s) waiting for you", subtitle = "AI handed over or you took over", icon = Icons.Default.ReportProblem, onClick = go(a.conversations)) }
        if (state.stats.ready > 0) { any = true
            SettingsRow("${state.stats.ready} order(s) ready for pickup", subtitle = "Book a Porter rider", icon = SkIcons.Scooter, onClick = go(a.porter)) }
        state.failingIntegrations.forEach { h -> any = true
            SettingsRow("${h.type.displayName}: ${h.display().label}", subtitle = h.message ?: "Last test failed", icon = h.type.icon(), onClick = go { a.integration(h.type) }) }
        if (!Notifications.canPost(context)) { any = true
            SettingsRow("Notifications are off", subtitle = "Allow them to receive alerts", icon = Icons.Default.NotificationsNone, onClick = go(a.permissions)) }
        if (!any) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = Spacing.lg)) {
                Icon(Icons.Default.CheckCircle, null, tint = SkBrand.status.onSuccessContainer)
                Spacer(Modifier.width(Spacing.md))
                Text("All clear. Nothing needs you right now.", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

// ============================================================ Shared row (used by API configuration)

@Composable
fun IntegrationRow(health: IntegrationHealth, onClick: () -> Unit) {
    val d = health.display()
    SkCard(onClick = onClick, contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(health.type.icon(), MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer, 36)
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(health.type.displayName, style = MaterialTheme.typography.titleSmall)
                Text(health.type.shortDescription, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(d.label, d.tone)
        }
        if (health.state == ConnectionState.FAILED && health.message != null) {
            Spacer(Modifier.height(Spacing.xs))
            Text(health.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, maxLines = 2)
        }
    }
}
