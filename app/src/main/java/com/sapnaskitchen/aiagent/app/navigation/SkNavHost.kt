package com.sapnaskitchen.aiagent.app.navigation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.SoupKitchen
import androidx.compose.material.icons.outlined.Chat
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.SoupKitchen
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.domain.model.IntegrationType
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

private data class TopLevel(val route: Route, val label: String, val selected: ImageVector, val unselected: ImageVector)

private val topLevel = listOf(
    TopLevel(Route.Dashboard, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    TopLevel(Route.Orders, "Orders", Icons.Filled.ReceiptLong, Icons.Outlined.ReceiptLong),
    TopLevel(Route.Conversations, "Chats", Icons.Filled.Chat, Icons.Outlined.Chat),
    TopLevel(Route.Kitchen, "Kitchen", Icons.Filled.SoupKitchen, Icons.Outlined.SoupKitchen),
    TopLevel(Route.More, "More", Icons.Filled.MoreHoriz, Icons.Outlined.MoreHoriz),
)

fun NavHostController.navigateTopLevel(route: Route) = navigate(route) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

@Composable
fun SkNavHost(navController: NavHostController = rememberNavController()) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBottomBar = topLevel.any { t -> destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true }

    Scaffold(
        // Only the bottom bar's own height is passed down; each screen handles system bars itself.
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(showBottomBar, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                NavigationBar {
                    topLevel.forEach { t ->
                        val selected = destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true
                        NavigationBarItem(
                            selected = selected,
                            onClick = { navController.navigateTopLevel(t.route) },
                            icon = { Icon(if (selected) t.selected else t.unselected, null) },
                            label = { Text(t.label) },
                        )
                    }
                }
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
                        kitchen = { nav.navigateTopLevel(Route.Kitchen) },
                        porter = { nav.navigate(Route.Porter) },
                        menu = { nav.navigate(Route.Menu) },
                        apiConfig = { nav.navigate(Route.ApiConfiguration) },
                        businessSettings = { nav.navigate(Route.BusinessProfile) },
                        settings = { nav.navigate(Route.Settings) },
                        permissions = { nav.navigate(Route.Permissions) },
                        integration = openIntegration,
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
            composable<Route.Kitchen> { KitchenScreen(onOpenOrder = { nav.navigate(Route.OrderDetail(it)) }) }
            composable<Route.AutomationSettings> { com.sapnaskitchen.aiagent.features.settings.AutomationSettingsScreen(onBack = back) }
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
                    onPorter = { nav.navigate(Route.Porter) },
                    onMenu = { nav.navigate(Route.Menu) },
                    onReports = { nav.navigate(Route.Reports) },
                    onSettings = { nav.navigate(Route.Settings) },
                    onAbout = { nav.navigate(Route.About) },
                    onCustomers = { nav.navigate(Route.Customers) },
                    onAiTest = { nav.navigate(Route.AiSimulator) },
                )
            }
            composable<Route.Porter> {
                PorterScreen(onBack = back, onOpenOrder = { nav.navigate(Route.OrderDetail(it)) },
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
