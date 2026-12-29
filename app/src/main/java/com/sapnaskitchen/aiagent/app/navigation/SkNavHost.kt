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
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.features.business.BizCustomerDetailScreen
import com.sapnaskitchen.aiagent.features.business.BizCustomersScreen
import com.sapnaskitchen.aiagent.features.business.BizMoreScreen
import com.sapnaskitchen.aiagent.features.business.BizOrderDetailScreen
import com.sapnaskitchen.aiagent.features.business.BizOrdersScreen
import com.sapnaskitchen.aiagent.features.business.BizReportsScreen
import com.sapnaskitchen.aiagent.features.business.BizSettingsScreen
import com.sapnaskitchen.aiagent.features.business.DailyClosingScreen
import com.sapnaskitchen.aiagent.features.business.DataBackupScreen
import com.sapnaskitchen.aiagent.features.business.ExpenseEditScreen
import com.sapnaskitchen.aiagent.features.business.ExpensesScreen
import com.sapnaskitchen.aiagent.features.business.HomeActions
import com.sapnaskitchen.aiagent.features.business.HomeScreen
import com.sapnaskitchen.aiagent.features.business.MoreIcons
import com.sapnaskitchen.aiagent.features.business.MoreLink
import com.sapnaskitchen.aiagent.features.business.NotificationsScreen
import com.sapnaskitchen.aiagent.features.business.OrderEditorScreen
import com.sapnaskitchen.aiagent.features.business.ProductEditScreen
import com.sapnaskitchen.aiagent.features.business.ProductsScreen
import com.sapnaskitchen.aiagent.features.setup.SplashScreen
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

private data class TopLevel(val route: Route, val label: String, val icon: ImageVector)

data class NavBadges(val orders: Int = 0) {
    fun countFor(route: Route): Int = if (route is Route.BizOrders) orders else 0
}

@HiltViewModel
class NavBadgeViewModel @Inject constructor(
    repo: BusinessRepository,
) : ViewModel() {
    val badges = repo.live.map { snap ->
        val active = snap?.orders?.count { it.status != BizStatus.DELIVERED && it.status != BizStatus.CANCELLED } ?: 0
        NavBadges(orders = active)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavBadges())
}

private val topLevel = listOf(
    TopLevel(Route.Home, "Dashboard", SkIcons.Home),
    TopLevel(Route.BizOrders(), "Orders", SkIcons.Receipt),
    TopLevel(Route.BizCustomers, "Customers", SkIcons.Users),
    TopLevel(Route.BizReports, "Reports", SkIcons.Chart),
    TopLevel(Route.BizMore, "More", SkIcons.Gear),
)

@Composable
private fun SkBottomBar(destination: androidx.navigation.NavDestination?, badges: NavBadges, onSelect: (Route) -> Unit) {
    val b = SkBrand.tokens
    Box(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()
            .padding(start = Spacing.md, end = Spacing.md, top = Spacing.xs, bottom = Spacing.sm),
    ) {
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

@Composable
fun SkNavHost(
    navController: NavHostController = rememberNavController(),
    badgeVm: NavBadgeViewModel = hiltViewModel(),
    openOrderId: Long? = null,
    onConsumeOpenOrder: () -> Unit = {},
) {
    val entry by navController.currentBackStackEntryAsState()
    val destination = entry?.destination
    val showBottomBar = topLevel.any { t -> destination?.hierarchy?.any { it.hasRoute(t.route::class) } == true }
    val badges by badgeVm.badges.collectAsStateWithLifecycle()

    LaunchedEffect(openOrderId, destination) {
        if (openOrderId != null && destination != null && !destination.hasRoute(Route.Splash::class)) {
            navController.navigate(Route.BizOrderDetail(openOrderId))
            onConsumeOpenOrder()
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        bottomBar = {
            AnimatedVisibility(showBottomBar, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                SkBottomBar(destination, badges) { navController.navigateTopLevel(it) }
            }
        },
    ) { inner ->
        val nav = navController
        val back: () -> Unit = { nav.popBackStack() }
        NavHost(
            navController = nav,
            startDestination = Route.Splash,
            modifier = Modifier.padding(bottom = inner.calculateBottomPadding()).consumeWindowInsets(inner),
        ) {
            composable<Route.Splash> {
                SplashScreen(onReady = {
                    nav.navigate(Route.Home) { popUpTo<Route.Splash> { inclusive = true } }
                })
            }
            composable<Route.Home> {
                HomeScreen(
                    HomeActions(
                        newOrder = { nav.navigate(Route.OrderEditor()) },
                        menu = { nav.navigate(Route.Products) },
                        addExpense = { nav.navigate(Route.ExpenseEdit()) },
                        expenses = { nav.navigate(Route.Expenses) },
                        closeDay = { nav.navigate(Route.DailyClosing) },
                        openOrder = { nav.navigate(Route.BizOrderDetail(it)) },
                        orders = { nav.navigateTopLevel(Route.BizOrders()) },
                        customers = { nav.navigateTopLevel(Route.BizCustomers) },
                        pendingPayments = { nav.navigate(Route.BizOrders(dueOnly = true)) },
                        reports = { nav.navigateTopLevel(Route.BizReports) },
                        backup = { nav.navigate(Route.DataBackup) },
                        products = { nav.navigate(Route.Products) },
                        settings = { nav.navigate(Route.BizSettings) },
                        notifications = { nav.navigate(Route.Notifications) },
                    ),
                )
            }
            composable<Route.BizOrders> {
                BizOrdersScreen(
                    onOpen = { nav.navigate(Route.BizOrderDetail(it)) },
                    onNew = { nav.navigate(Route.OrderEditor()) },
                    onImport = {},
                )
            }
            composable<Route.BizOrderDetail> {
                BizOrderDetailScreen(
                    onBack = back,
                    onEdit = { nav.navigate(Route.OrderEditor(it)) },
                    onCustomer = { nav.navigate(Route.BizCustomerDetail(it)) },
                    onAddExpense = { nav.navigate(Route.ExpenseEdit(orderId = it)) },
                    onOpenExpense = { nav.navigate(Route.ExpenseEdit(expenseId = it)) },
                )
            }
            composable<Route.OrderEditor> {
                OrderEditorScreen(onBack = back, onSaved = { id ->
                    nav.navigate(Route.BizOrderDetail(id)) { popUpTo<Route.OrderEditor> { inclusive = true } }
                })
            }
            composable<Route.BizCustomers> {
                BizCustomersScreen(onOpenCustomer = { nav.navigate(Route.BizCustomerDetail(it)) })
            }
            composable<Route.BizCustomerDetail> {
                BizCustomerDetailScreen(
                    onBack = back,
                    onOpenOrder = { nav.navigate(Route.BizOrderDetail(it)) },
                )
            }
            composable<Route.Products> {
                ProductsScreen(onBack = back, onEdit = { nav.navigate(Route.ProductEdit(it)) })
            }
            composable<Route.ProductEdit> {
                ProductEditScreen(onBack = back)
            }
            composable<Route.Expenses> {
                ExpensesScreen(
                    onBack = back,
                    onEdit = { nav.navigate(Route.ExpenseEdit(expenseId = it)) },
                    onAdd = { nav.navigate(Route.ExpenseEdit()) },
                )
            }
            composable<Route.ExpenseEdit> {
                ExpenseEditScreen(onBack = back)
            }
            composable<Route.BizReports> {
                BizReportsScreen()
            }
            composable<Route.DailyClosing> {
                DailyClosingScreen(onBack = back)
            }
            composable<Route.DataBackup> {
                DataBackupScreen(onBack = back)
            }
            composable<Route.BizSettings> {
                BizSettingsScreen(onBack = back, onTheme = {})
            }
            composable<Route.Notifications> {
                NotificationsScreen(
                    onBack = back,
                    onOpenOrder = { nav.navigate(Route.BizOrderDetail(it)) },
                )
            }
            composable<Route.BizMore> {
                BizMoreScreen(
                    business = listOf(
                        MoreLink("Menu items", "Add, edit dishes, prices, costs & units", MoreIcons.products) { nav.navigate(Route.Products) },
                        MoreLink("Expenses", "Track purchases, custom categories & reports", MoreIcons.expenses) { nav.navigate(Route.Expenses) },
                        MoreLink("Pending payments", "Orders with a balance due", MoreIcons.payments) { nav.navigate(Route.BizOrders(dueOnly = true)) },
                        MoreLink("Daily closing", "Close the day & view closing history", MoreIcons.closing) { nav.navigate(Route.DailyClosing) },
                        MoreLink("Backup, CSV import & export", "Encrypted backup, bulk CSV import & export", MoreIcons.backup) { nav.navigate(Route.DataBackup) },
                        MoreLink("Settings", "Business info, targets, profit rules & app lock", MoreIcons.settings) { nav.navigate(Route.BizSettings) },
                    ),
                )
            }
        }
    }
}
