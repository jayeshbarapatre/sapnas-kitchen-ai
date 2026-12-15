package com.sapnaskitchen.aiagent.app.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.OrderRepository
import com.sapnaskitchen.aiagent.features.conversations.ConversationDetailScreen
import com.sapnaskitchen.aiagent.features.conversations.ConversationsScreen
import com.sapnaskitchen.aiagent.features.dashboard.DashboardActions
import com.sapnaskitchen.aiagent.features.dashboard.DashboardScreen
import com.sapnaskitchen.aiagent.features.kitchen.KitchenScreen
import com.sapnaskitchen.aiagent.features.menu.MenuScreen
import com.sapnaskitchen.aiagent.features.orders.NewOrderScreen
import com.sapnaskitchen.aiagent.features.orders.OrderDetailScreen
import com.sapnaskitchen.aiagent.features.orders.OrdersScreen
import com.sapnaskitchen.aiagent.features.porter.PorterScreen
import com.sapnaskitchen.aiagent.features.reports.ReportsScreen
import com.sapnaskitchen.aiagent.features.settings.AboutScreen
import com.sapnaskitchen.aiagent.features.settings.ApiConfigDetailScreen
import com.sapnaskitchen.aiagent.features.settings.ApiConfigurationScreen
import com.sapnaskitchen.aiagent.features.settings.AuditLogScreen
import com.sapnaskitchen.aiagent.features.settings.BackupScreen
import com.sapnaskitchen.aiagent.features.settings.BusinessProfileScreen
import com.sapnaskitchen.aiagent.features.settings.IntegrationHealthScreen
import com.sapnaskitchen.aiagent.features.settings.MoreScreen
import com.sapnaskitchen.aiagent.features.settings.PermissionsScreen
import com.sapnaskitchen.aiagent.features.settings.SettingsScreen
import com.sapnaskitchen.aiagent.features.setup.SetupScreen
import com.sapnaskitchen.aiagent.features.setup.SplashScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private data class TopLevel(val route: Route, val label: String, val icon: ImageVector)

data class NavBadges(
    val inbox: Int = 0,
    val orders: Int = 0,
    val delivery: Int = 0,
) {
    fun countFor(route: Route): Int = when (route) {
        Route.Conversations -> inbox
        Route.Orders -> orders
        Route.Porter -> delivery
        else -> 0
    }
}

@HiltViewModel
class NavBadgeViewModel @Inject constructor(
    orders: OrderRepository,
    conversations: ConversationRepository,
) : ViewModel() {
    val badges = combine(
        orders.observeOrders(),
        conversations.observeConversations(),
        conversations.observeAttention(),
    ) { allOrders, allChats, attention ->
        val pendingOrders = allOrders.count {
            it.status == OrderStatus.PENDING_OWNER_CONFIRMATION ||
                it.status == OrderStatus.AWAITING_CONFIRMATION ||
                it.needsAttention
        }
        val deliveryOrders = allOrders.count { it.status in OrderStatus.deliveryQueue }
        val unreadChats = allChats.count { it.unreadCount > 0 }
        val inboxCount = maxOf(unreadChats, attention.drafts + attention.takenOver)
        NavBadges(inbox = inboxCount, orders = pendingOrders, delivery = deliveryOrders)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavBadges())
}

private val topLevel = listOf(
    TopLevel(Route.Dashboard, "Home", SkIcons.Home),
    TopLevel(Route.Conversations, "Inbox", SkIcons.Inbox),
    TopLevel(Route.Orders, "Orders", SkIcons.Receipt),
    TopLevel(Route.Porter, "Delivery", SkIcons.Scooter),
    TopLevel(Route.More, "Settings", SkIcons.Gear),
)

/** Floating pill navigation bar with an animated indicator and live attention badges. */
@Composable
private fun SkBottomBar(destination: androidx.navigation.NavDestination?, badges: NavBadges, onSelect: (Route) -> Unit) {
    val b = SkBrand.tokens
    Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()
        .padding(start = Spacing.md, end = Spacing.md, top = Spacing.xs, bottom = Spacing.sm)) {
        Row(
            Modifier.fillMaxWidth().shadow(16.dp, RoundedCornerShape(28.dp), ambientColor = b.shadow, spotColor = b.shadow)
                .clip(RoundedCornerShape(28.dp)).background(b.navBar).border(1.dp, b.cardBorder, RoundedCornerShape(28.dp))
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            topLevel.forEach { t ->
                val selected = destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true
                val bg by animateColorAsState(if (selected) b.navIndicator else Color.Transparent, label = "nav")
                val fg by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant, label = "navfg")
                val count = badges.countFor(t.route)
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(bg)
                        .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(t.route) })
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    BadgedBox(
                        badge = {
                            if (count > 0) {
                                Badge(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Text(if (count > 99) "99+" else count.toString(), style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        },
                    ) {
                        Icon(t.icon, null, tint = fg, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
                }
            }
        }
    }
}

fun NavHostController.navigateTopLevel(route: Route) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

data class PendingNotificationDeepLink(
    val orderId: Long? = null,
    val conversationId: Long? = null,
)

@Composable
fun SkNavHost(
    navController: NavHostController = rememberNavController(),
    badgeVm: NavBadgeViewModel = hiltViewModel(),
    deepLink: PendingNotificationDeepLink? = null,
    onConsumeDeepLink: () -> Unit = {},
) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBottomBar = topLevel.any { t -> destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
    val badges by badgeVm.badges.collectAsStateWithLifecycle()

    LaunchedEffect(deepLink, destination) {
        if (deepLink != null && destination != null && !destination.hasRoute(Route.Splash::class)) {
            when {
                deepLink.conversationId != null && deepLink.orderId == null ->
                    navController.navigate(Route.ConversationDetail(deepLink.conversationId))
                deepLink.orderId != null ->
                    navController.navigate(Route.OrderDetail(deepLink.orderId))
                deepLink.conversationId != null ->
                    navController.navigate(Route.ConversationDetail(deepLink.conversationId))
                else -> navController.navigate(Route.NotificationCenter)
            }
            onConsumeDeepLink()
        }
    }

    Scaffold(
        // Only the bottom bar's own height is passed down; each screen handles system bars itself.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(showBottomBar, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                SkBottomBar(destination, badges) { navController.navigateTopLevel(it) }
            }
        },
    ) { inner ->
        val nav = navController
        val back: () -> Unit = { nav.popBackStack() }
        val openIntegration: (IntegrationType) -> Unit = { nav.navigate(Route.ApiConfigDetail(it.name)) }
        NavHost(
            navController = nav,
            startDestination = Route.Splash,
            modifier = Modifier.padding(bottom = inner.calculateBottomPadding()).consumeWindowInsets(inner),
        ) {
            composable<Route.Splash> {
                SplashScreen(onReady = { needsSetup ->
                    nav.navigate(if (needsSetup) Route.Setup else Route.Dashboard) { popUpTo<Route.Splash> { inclusive = true } }
                })
            }
            composable<Route.Setup> {
                SetupScreen(
                    onFinished = {
                        nav.navigate(Route.Dashboard) {
                            popUpTo(nav.graph.id) { inclusive = true }
                            launchSingleTop = true
                        }
                    },
                    onBack = if (nav.previousBackStackEntry != null) back else null,
                )
            }
            composable<Route.Dashboard> {
                DashboardScreen(
                    DashboardActions(
                        openSetup = { nav.navigate(Route.Setup) },
                        newOrder = { nav.navigate(Route.NewOrder) },
                        orders = { nav.navigateTopLevel(Route.Orders) },
                        conversations = { nav.navigateTopLevel(Route.Conversations) },
                        kitchen = { nav.navigate(Route.Kitchen) },
                        porter = { nav.navigateTopLevel(Route.Porter) },
                        menu = { nav.navigate(Route.Menu) },
                        apiConfig = { nav.navigate(Route.ApiConfiguration) },
                        businessSettings = { nav.navigate(Route.BusinessProfile) },
                        settings = { nav.navigate(Route.Settings) },
                        permissions = { nav.navigate(Route.Permissions) },
                        integration = openIntegration,
                        openOrder = { nav.navigate(Route.OrderDetail(it)) },
                        aiAgent = { nav.navigate(Route.AiAgent) },
                        customers = { nav.navigate(Route.Customers) },
                        reports = { nav.navigate(Route.Reports) },
                        notificationCenter = { nav.navigate(Route.NotificationCenter) },
                        takeoverCenter = { nav.navigate(Route.HumanIntervention) },
                        cloudSetup = { nav.navigate(Route.CloudSetup) },
                    ),
                )
            }
            composable<Route.Orders> {
                OrdersScreen(onOpenOrder = { nav.navigate(Route.OrderDetail(it)) }, onNewOrder = { nav.navigate(Route.NewOrder) })
            }
            composable<Route.OrderDetail> {
                OrderDetailScreen(
                    onBack = back,
                    onOpenConversation = { nav.navigate(Route.ConversationDetail(it)) },
                    onEdit = { nav.navigate(Route.EditOrder(it)) },
                )
            }
            composable<Route.EditOrder> {
                NewOrderScreen(onBack = back, onCreated = { back() }, onOpenMenu = { nav.navigate(Route.Menu) })
            }
            composable<Route.NewOrder> {
                NewOrderScreen(
                    onBack = back,
                    onCreated = { id -> nav.navigate(Route.OrderDetail(id)) { popUpTo<Route.NewOrder> { inclusive = true } } },
                    onOpenMenu = { nav.navigate(Route.Menu) },
                )
            }
            composable<Route.Conversations> { ConversationsScreen(onOpen = { nav.navigate(Route.ConversationDetail(it)) }) }
            composable<Route.ConversationDetail> { ConversationDetailScreen(onBack = back) }
            composable<Route.Kitchen> { KitchenScreen(onBack = back, onOpenOrder = { nav.navigate(Route.OrderDetail(it)) }) }
            composable<Route.AutomationSettings> { com.sapnaskitchen.aiagent.features.settings.AutomationSettingsScreen(onBack = back) }
            composable<Route.AiAgent> {
                com.sapnaskitchen.aiagent.features.aiagent.AiAgentScreen(
                    onBack = back,
                    onInbox = { nav.navigateTopLevel(Route.Conversations) },
                    onAutomation = { nav.navigate(Route.AutomationSettings) },
                    onAiTest = { nav.navigate(Route.AiSimulator) },
                    onApiConfig = { nav.navigate(Route.AiProvider) },
                )
            }
            composable<Route.MessagingAutomation> {
                com.sapnaskitchen.aiagent.features.messaging.MessagingAutomationScreen(onBack = back)
            }
            composable<Route.AiProvider> {
                com.sapnaskitchen.aiagent.features.aiprovider.AiProviderScreen(onBack = back, onOpenIntegration = openIntegration,
                    onAiTest = { nav.navigate(Route.AiSimulator) })
            }
            composable<Route.AiSimulator> { com.sapnaskitchen.aiagent.features.aisim.AiSimulatorScreen(onBack = back) }
            composable<Route.Customers> {
                com.sapnaskitchen.aiagent.features.customers.CustomersScreen(onBack = back, onOpen = { nav.navigate(Route.CustomerDetail(it)) })
            }
            composable<Route.CustomerDetail> {
                com.sapnaskitchen.aiagent.features.customers.CustomerDetailScreen(
                    onBack = back,
                    onOpenOrder = { nav.navigate(Route.OrderDetail(it)) },
                    onOpenChat = { nav.navigate(Route.ConversationDetail(it)) },
                )
            }
            composable<Route.More> {
                MoreScreen(
                    onPorter = { nav.navigateTopLevel(Route.Porter) },
                    onKitchen = { nav.navigate(Route.Kitchen) },
                    onAiAgent = { nav.navigate(Route.AiAgent) },
                    onAiProvider = { nav.navigate(Route.AiProvider) },
                    onBusinessProfile = { nav.navigate(Route.BusinessProfile) },
                    onApiConfig = { nav.navigate(Route.ApiConfiguration) },
                    onAutomation = { nav.navigate(Route.AutomationSettings) },
                    onMessaging = { nav.navigate(Route.MessagingAutomation) },
                    onPermissions = { nav.navigate(Route.Permissions) },
                    onMenu = { nav.navigate(Route.Menu) },
                    onReports = { nav.navigate(Route.Reports) },
                    onSettings = { nav.navigate(Route.Settings) },
                    onAbout = { nav.navigate(Route.About) },
                    onCustomers = { nav.navigate(Route.Customers) },
                    onAiTest = { nav.navigate(Route.AiSimulator) },
                    onBackup = { nav.navigate(Route.Backup) },
                    onAuditLog = { nav.navigate(Route.AuditLog) },
                    onIntegrationHealth = { nav.navigate(Route.IntegrationHealth) },
                    onNotificationCenter = { nav.navigate(Route.NotificationCenter) },
                    onNotificationSettings = { nav.navigate(Route.NotificationSettings) },
                    onHumanIntervention = { nav.navigate(Route.HumanIntervention) },
                    onWorkflowSimulator = { nav.navigate(Route.WorkflowSimulator) },
                    onCloudSetup = { nav.navigate(Route.CloudSetup) },
                )
            }
            composable<Route.CloudSetup> {
                com.sapnaskitchen.aiagent.features.setup.GuidedCloudSetupScreen(
                    onBack = back,
                    onOpenNotificationsPermission = { nav.navigate(Route.Permissions) },
                    onOpenDashboard = { nav.navigateTopLevel(Route.Dashboard) },
                )
            }
            composable<Route.NotificationCenter> {
                com.sapnaskitchen.aiagent.features.notifications.NotificationCenterScreen(
                    onBack = back,
                    onOpenOrder = { nav.navigate(Route.OrderDetail(it)) },
                    onOpenConversation = { nav.navigate(Route.ConversationDetail(it)) },
                    onOpenSettings = { nav.navigate(Route.NotificationSettings) },
                )
            }
            composable<Route.NotificationSettings> {
                com.sapnaskitchen.aiagent.features.notifications.NotificationSettingsScreen(onBack = back)
            }
            composable<Route.HumanIntervention> {
                com.sapnaskitchen.aiagent.features.takeover.HumanInterventionScreen(
                    onBack = back,
                    onOpenConversation = { nav.navigate(Route.ConversationDetail(it)) },
                    onOpenOrder = { nav.navigate(Route.OrderDetail(it)) },
                )
            }
            composable<Route.WorkflowSimulator> {
                com.sapnaskitchen.aiagent.features.settings.WorkflowSimulatorScreen(
                    onBack = back,
                    onOpenTakeoverCenter = { nav.navigate(Route.HumanIntervention) },
                    onOpenNotifications = { nav.navigate(Route.NotificationCenter) },
                )
            }
            composable<Route.Porter> {
                PorterScreen(onBack = null, onOpenOrder = { nav.navigate(Route.OrderDetail(it)) },
                    onOpenPorterConfig = { openIntegration(IntegrationType.PORTER) })
            }
            composable<Route.Menu> { MenuScreen(onBack = back) }
            composable<Route.Reports> { ReportsScreen(onBack = back) }
            composable<Route.Settings> {
                SettingsScreen(
                    onBack = back,
                    onBusinessProfile = { nav.navigate(Route.BusinessProfile) },
                    onApiConfig = { nav.navigate(Route.ApiConfiguration) },
                    onIntegrationHealth = { nav.navigate(Route.IntegrationHealth) },
                    onPermissions = { nav.navigate(Route.Permissions) },
                    onBackup = { nav.navigate(Route.Backup) },
                    onAuditLog = { nav.navigate(Route.AuditLog) },
                    onAbout = { nav.navigate(Route.About) },
                    onSetup = { nav.navigate(Route.Setup) },
                    onAutomation = { nav.navigate(Route.AutomationSettings) },
                )
            }
            composable<Route.BusinessProfile> { BusinessProfileScreen(onBack = back) }
            composable<Route.ApiConfiguration> { ApiConfigurationScreen(onBack = back, onOpen = openIntegration) }
            composable<Route.ApiConfigDetail> { e ->
                // Validate the argument early so a bad deep link cannot crash the ViewModel.
                val name = e.toRoute<Route.ApiConfigDetail>().integration
                if (IntegrationType.entries.any { it.name == name }) {
                    ApiConfigDetailScreen(onBack = back, onOpenBusinessProfile = { nav.navigate(Route.BusinessProfile) })
                } else LaunchedEffect(name) { back() }
            }
            composable<Route.IntegrationHealth> { IntegrationHealthScreen(onBack = back, onOpen = openIntegration) }
            composable<Route.Permissions> { PermissionsScreen(onBack = back) }
            composable<Route.Backup> { BackupScreen(onBack = back) }
            composable<Route.AuditLog> { AuditLogScreen(onBack = back) }
            composable<Route.About> { AboutScreen(onBack = back) }
        }
    }
}
