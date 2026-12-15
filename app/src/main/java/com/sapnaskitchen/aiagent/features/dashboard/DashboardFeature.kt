package com.sapnaskitchen.aiagent.features.dashboard

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddShoppingCart
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.PendingActions
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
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
import com.sapnaskitchen.aiagent.coreui.components.AnimatedNumber
import com.sapnaskitchen.aiagent.coreui.components.Avatar
import com.sapnaskitchen.aiagent.coreui.components.BarChart
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.DishThumb
import com.sapnaskitchen.aiagent.coreui.components.Divider
import com.sapnaskitchen.aiagent.coreui.components.HeroCard
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.RoundIconButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SettingsRow
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkLogoMark
import com.sapnaskitchen.aiagent.coreui.components.Skeleton
import com.sapnaskitchen.aiagent.coreui.components.StatusDot
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.icon
import com.sapnaskitchen.aiagent.coreui.components.stage
import com.sapnaskitchen.aiagent.coreui.components.toneColors
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.MonoNumberStyle
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AiProvider
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ConnectionState
import com.sapnaskitchen.aiagent.domain.model.DashboardStats
import com.sapnaskitchen.aiagent.domain.model.IntegrationHealth
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.Order
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.repository.ChatAttention
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.AiDisplayState
import com.sapnaskitchen.aiagent.domain.usecase.ObserveIntegrationHealthUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlUseCase
import com.sapnaskitchen.aiagent.features.settings.OnResume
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
    val chats: ChatAttention = ChatAttention(),
    val aiProvider: AiProvider = AiProvider.GEMINI,
    val unreadNotificationCount: Int = 0,
    val activeTakeoverCount: Int = 0,
) {
    fun healthOf(type: IntegrationType) = health.firstOrNull { it.type == type }
    val aiDisplay: AiDisplayState get() = OwnerControlRules.aiDisplayState(settings, health, aiProvider)
    val porterDisplay: PorterDisplay get() = when (healthOf(IntegrationType.PORTER)?.state) {
        ConnectionState.CONNECTED -> PorterDisplay.AVAILABLE
        ConnectionState.NOT_CONFIGURED, null -> PorterDisplay.NOT_CONFIGURED
        else -> PorterDisplay.NOT_VERIFIED
    }
    val failingIntegrations: List<IntegrationHealth> get() = health.filter { it.state == ConnectionState.FAILED }
    /** Items that need the owner's attention (drives the notification bell). */
    val attentionCount: Int get() =
        unreadNotificationCount +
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
    conversations: ConversationRepository,
    notificationsRepo: com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository,
    takeoverRepo: com.sapnaskitchen.aiagent.domain.repository.TakeoverRepository,
    private val backendSync: com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine,
) : ViewModel() {

    init {
        viewModelScope.launch {
            backendSync.syncIfConfigured()
        }
    }

    /** Start of the current day; re-emits after midnight so "today" stays correct while the app is open. */
    private val dayStart = flow {
        while (true) {
            emit(startOfDay(clock.now()))
            delay(60_000)
        }
    }.distinctUntilChanged()

    val state: StateFlow<DashboardUiState> = combine(
        combine(settingsRepository.settings, settingsRepository.integrationConfig) { s, c -> s to c },
        observeHealth(),
        dayStart.flatMapLatest { orders.observeDashboardStats(it) },
        combine(connectivity.status, conversations.observeAttention(), notificationsRepo.observeUnreadCount(), takeoverRepo.observeActiveCount()) { net, chats, unread, takeovers ->
            listOf(net, chats, unread, takeovers)
        },
    ) { (settings, config), health, stats, extra ->
        val net = extra[0] as Connectivity
        val chats = extra[1] as ChatAttention
        val unread = extra[2] as Int
        val takeovers = extra[3] as Int
        DashboardUiState(false, settings, health, stats, net, chats, config.aiProvider, unread, takeovers)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DashboardUiState())

    /** Last orders (any status) for the "Recent orders" list. Read-only. */
    val recent: StateFlow<List<Order>?> = orders.observeOrders()
        .map<List<Order>, List<Order>?> { it.sortedByDescending { o -> o.createdAt }.take(4) }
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
    val notificationCenter: () -> Unit = {},
    val takeoverCenter: () -> Unit = {},
    val cloudSetup: () -> Unit = {},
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
            item(key = "header") { DashboardHeader(state, onAlerts = actions.notificationCenter, onSettings = actions.settings) }
            if (!state.loading && state.activeTakeoverCount > 0) {
                item(key = "takeover-banner") {
                    InfoBanner(
                        "${state.activeTakeoverCount} customer chat(s) need human takeover. AI is paused on them.",
                        StatusTone.Danger,
                        icon = Icons.Default.ReportProblem,
                        actionLabel = "Intervention",
                        onAction = actions.takeoverCenter,
                    )
                }
            }
            if (!state.loading && state.healthOf(IntegrationType.BACKEND)?.state != ConnectionState.CONNECTED) {
                item(key = "cloud-setup") {
                    InfoBanner(
                        "Connect your 24/7 Cloud Backend & Meta WhatsApp Webhook to auto-sync live customer orders.",
                        StatusTone.Info,
                        icon = Icons.Default.Cloud,
                        actionLabel = "Setup",
                        onAction = actions.cloudSetup,
                    )
                }
            }
            if (!state.loading && !state.settings.setupCompleted) {
                item(key = "setup") {
                    InfoBanner("Finish the owner setup to open the kitchen.", StatusTone.Warning,
                        icon = Icons.Default.ReportProblem, actionLabel = "Set up", onAction = actions.openSetup)
                }
            }
            item(key = "kitchen") {
                if (state.loading) Skeleton(Modifier.fillMaxWidth().height(230.dp), RoundedCornerShape(28.dp))
                else KitchenCommandHero(
                    state = state,
                    onOpen = { vm.setKitchen(KitchenStatus.OPEN) },
                    onClose = { vm.setKitchen(KitchenStatus.CLOSED) },
                    onSetup = actions.openSetup,
                    onToggleAi = {
                        vm.setAi(if (state.aiDisplay == AiDisplayState.ACTIVE) AiStatus.PAUSED else AiStatus.ACTIVE)
                    },
                    onOpenAi = actions.aiAgent,
                )
            }
            if (!state.loading && state.attentionCount > 0) {
                item(key = "attention") { AttentionQueueCard(state, actions) }
            }

            item(key = "today") {
                SectionHeader("Today") { TextButton(onClick = actions.reports) { Text("Analytics") } }
            }
            item(key = "kpis") {
                if (state.loading) {
                    Skeleton(Modifier.fillMaxWidth().height(104.dp), RoundedCornerShape(Radius.card))
                } else if (state.stats.isEmpty) {
                    EmptyTodayCard(actions.newOrder, actions.menu)
                } else {
                    TodaySummaryStrip(state.stats, actions)
                }
            }

            item(key = "qa-h") { SectionHeader("Quick tools") }
            item(key = "qa") { QuickToolsGrid(actions) }

            item(key = "recent-h") { SectionHeader("Recent orders") { TextButton(onClick = actions.orders) { Text("See all") } } }
            item(key = "recent") { RecentOrders(recent, actions) }

            item(key = "chart") { ActivityCard(week) }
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
            delay(60_000 - value % 60_000)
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
            SkLogoMark(44.dp)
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
        Spacer(Modifier.height(Spacing.sm))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                SimpleDateFormat("EEE, d MMM · h:mm a", Locale("en", "IN")).format(Date(now)),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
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
        Modifier.clip(CircleShape).background(bg).padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = fg, modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(c.label, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

// ============================================================ Kitchen & AI Command Hero

@Composable
private fun KitchenCommandHero(
    state: DashboardUiState,
    onOpen: () -> Unit,
    onClose: () -> Unit,
    onSetup: () -> Unit,
    onToggleAi: () -> Unit,
    onOpenAi: () -> Unit,
) {
    val status = state.settings.kitchenStatus
    var confirmClose by rememberSaveable { mutableStateOf(false) }
    var confirmOpen by rememberSaveable { mutableStateOf(false) }
    val b = SkBrand.tokens
    val brush = if (status == KitchenStatus.OPEN) b.hero else b.warm

    HeroCard(brush = brush) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.clip(CircleShape).background(b.heroOn.copy(alpha = 0.16f)).padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (status == KitchenStatus.OPEN) b.heroOn else b.heroMuted))
                Spacer(Modifier.width(6.dp))
                Text(
                    when (status) {
                        KitchenStatus.OPEN -> "KITCHEN OPEN"
                        KitchenStatus.CLOSED -> "KITCHEN CLOSED"
                        KitchenStatus.NEEDS_OWNER_SETUP -> "SETUP NEEDED"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = b.heroOn,
                )
            }
            Spacer(Modifier.weight(1f))
            val ai = state.aiDisplay
            Row(
                Modifier
                    .clip(CircleShape)
                    .background(b.heroOn.copy(alpha = 0.16f))
                    .clickable(onClick = if (ai == AiDisplayState.NOT_CONFIGURED) onOpenAi else onToggleAi)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SkIcons.Sparkle, null, tint = b.heroOn, modifier = Modifier.size(13.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    when (ai) {
                        AiDisplayState.ACTIVE -> "AI On"
                        AiDisplayState.PAUSED -> "AI Paused"
                        AiDisplayState.NOT_CONFIGURED -> "Set up AI"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = b.heroOn,
                )
            }
        }
        Spacer(Modifier.height(Spacing.md))
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text("Verified turnover (today)", style = MaterialTheme.typography.labelMedium, color = b.heroMuted)
                AnimatedNumber(state.stats.verifiedTurnoverTodayPaise, { formatRupees(it) }, MaterialTheme.typography.displaySmall, color = b.heroOn)
            }
            AnimatedContent(status, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(250)) }, label = "kitchenStatus") { s ->
                Text(
                    when (s) {
                        KitchenStatus.OPEN -> "Accepting orders"
                        KitchenStatus.CLOSED -> "Enquiries saved"
                        KitchenStatus.NEEDS_OWNER_SETUP -> "Finish setup"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = b.heroMuted,
                )
            }
        }
        Spacer(Modifier.height(Spacing.lg))
        if (status == KitchenStatus.NEEDS_OWNER_SETUP) {
            HeroButton("Complete setup", onSetup, Modifier.fillMaxWidth(), filled = true)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                HeroButton(
                    text = if (status == KitchenStatus.OPEN) "Close Kitchen" else "Open Kitchen",
                    onClick = { if (status == KitchenStatus.OPEN) confirmClose = true else confirmOpen = true },
                    modifier = Modifier.weight(1f),
                    filled = status != KitchenStatus.OPEN,
                )
                HeroButton(
                    text = if (state.aiDisplay == AiDisplayState.ACTIVE) "Pause AI" else if (state.aiDisplay == AiDisplayState.PAUSED) "Resume AI" else "AI Setup",
                    onClick = if (state.aiDisplay == AiDisplayState.NOT_CONFIGURED) onOpenAi else onToggleAi,
                    modifier = Modifier.weight(1f),
                    filled = false,
                )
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
        modifier.heightIn(min = 48.dp).clip(shape)
            .background(if (filled && enabled) b.heroOn else b.heroOn.copy(alpha = if (enabled) 0f else 0.12f))
            .border(1.5.dp, b.heroOn.copy(alpha = if (enabled) 0.7f else 0.0f), shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge,
            color = if (filled && enabled) MaterialTheme.colorScheme.primary else b.heroOn.copy(alpha = if (enabled) 1f else 0.55f))
    }
}

// ============================================================ Needs You Now Queue

@Composable
private fun AttentionQueueCard(state: DashboardUiState, a: DashboardActions) {
    val items = buildList {
        if (state.stats.pendingApproval > 0) {
            add(Triple("${state.stats.pendingApproval} order(s) need approval", "Tap to review & confirm", a.orders))
        }
        if (state.stats.manualReview > 0) {
            add(Triple("${state.stats.manualReview} order(s) need review", "Received while closed or flagged", a.orders))
        }
        if (state.chats.drafts > 0 || state.chats.takenOver > 0) {
            val total = state.chats.drafts + state.chats.takenOver
            add(Triple("$total WhatsApp chat(s) waiting", "Review AI draft or reply", a.conversations))
        }
        if (state.stats.ready > 0) {
            add(Triple("${state.stats.ready} order(s) ready for pickup", "Book a Porter rider", a.porter))
        }
        state.failingIntegrations.firstOrNull()?.let { h ->
            add(Triple("${h.type.displayName} needs attention", h.message ?: "Connection check failed") { a.integration(h.type) })
        }
    }
    if (items.isEmpty()) return

    SkCard(contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = Spacing.xs)) {
            StatusDot(StatusTone.Warning, 8.dp)
            Spacer(Modifier.width(Spacing.sm))
            Text("Needs your attention", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(Spacing.sm))
        items.forEachIndexed { idx, (title, sub, onClick) ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(Radius.tile))
                    .clickable(onClick = onClick)
                    .padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconBadge(Icons.Default.PendingActions, SkBrand.status.onWarningContainer, SkBrand.status.warningContainer, 36)
                Spacer(Modifier.width(Spacing.md))
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall)
                    Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("Open", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
            if (idx < items.lastIndex) Divider(Modifier.padding(horizontal = Spacing.sm))
        }
    }
}

// ============================================================ Today Summary Strip

@Composable
private fun TodaySummaryStrip(stats: DashboardStats, a: DashboardActions) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SummaryTile("Orders", stats.ordersToday, SkIcons.Receipt, Modifier.weight(1f), a.orders)
            SummaryTile("In Kitchen", stats.confirmed + stats.preparing, SkIcons.CookingPot, Modifier.weight(1f), a.kitchen)
            SummaryTile("Delivered", stats.deliveredToday, Icons.Default.CheckCircle, Modifier.weight(1f), a.orders)
        }
        SkCard(contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.sm), onClick = a.reports) {
            Text(
                "Total: ${stats.totalOrdersAllTime} · Paid: ${stats.paidOrdersCount} · Unpaid: ${stats.unpaidOrdersCount} · Pending: ${stats.pendingOrdersCount}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                "Avg verified order: ${formatRupees(stats.averageVerifiedOrderValuePaise)} · Porter bookings today: ${stats.porterBookings}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SummaryTile(label: String, count: Int, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) {
    SkCard(modifier = modifier, onClick = onClick, contentPadding = PaddingValues(Spacing.md)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
        Spacer(Modifier.height(Spacing.xs))
        AnimatedContent(count, label = label) { v ->
            Text(v.toString(), style = MaterialTheme.typography.headlineSmall.merge(MonoNumberStyle))
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

// ============================================================ Quick Tools (2x2)

@Composable
private fun QuickToolsGrid(a: DashboardActions) {
    val items = listOf(
        Triple("New Order", SkIcons.Receipt, a.newOrder),
        Triple("Kitchen Board", SkIcons.CookingPot, a.kitchen),
        Triple("Menu & Dishes", SkIcons.Restaurant, a.menu),
        Triple("Takeover Center", SkIcons.Shield, a.takeoverCenter),
    )
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                row.forEach { (label, icon, onClick) ->
                    SkCard(Modifier.weight(1f), onClick = onClick, contentPadding = PaddingValues(horizontal = Spacing.md, vertical = Spacing.md)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 36.dp)) {
                            IconBadge(icon, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f), 34)
                            Spacer(Modifier.width(Spacing.sm))
                            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ Activity & Recent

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
        BarChart(week.map { it.toFloat() }, labels, height = 100.dp)
    }
}

@Composable
private fun RecentOrders(recent: List<Order>?, a: DashboardActions) {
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
                if (i < recent.lastIndex) Divider(Modifier.padding(horizontal = Spacing.sm))
            }
        }
    }
}

@Composable
private fun EmptyTodayCard(onNewOrder: () -> Unit, onMenu: () -> Unit) {
    SkCard(contentPadding = PaddingValues(Spacing.xl)) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            DishThumb(SkIcons.CurryBowl, size = 64.dp)
            Spacer(Modifier.height(Spacing.md))
            Text("No orders yet today", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(Spacing.xs))
            Text(
                "Take a phone order manually, or update your menu first.",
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
