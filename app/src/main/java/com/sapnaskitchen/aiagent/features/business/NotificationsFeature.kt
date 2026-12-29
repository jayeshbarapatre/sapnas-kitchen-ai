package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.AdminSyncManager
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val syncManager: AdminSyncManager,
) : ViewModel() {
    val notifications = syncManager.notifications

    fun markRead(id: Long) {
        viewModelScope.launch { syncManager.markNotificationRead(id) }
    }

    fun markAllRead() {
        viewModelScope.launch { syncManager.markAllNotificationsRead() }
    }

    fun refresh() {
        viewModelScope.launch { syncManager.syncNow() }
    }
}

@Composable
fun NotificationsScreen(
    onBack: () -> Unit,
    onOpenOrder: (Long) -> Unit,
    vm: NotificationsViewModel = hiltViewModel(),
) {
    val list by vm.notifications.collectAsStateWithLifecycle()
    val unreadCount = list.count { !it.isRead }
    val b = SkBrand.tokens

    BizScaffold(
        title = "Notifications",
        subtitle = if (unreadCount > 0) "$unreadCount unread · Tap any to open order" else "Tap any notification to open order",
        onBack = onBack,
        actions = {
            if (unreadCount > 0) {
                TextButton(onClick = vm::markAllRead) {
                    Icon(Icons.Filled.DoneAll, null, Modifier.size(16.dp))
                    Text(" Read all", fontSize = 12.sp)
                }
            }
            IconButton(onClick = vm::refresh) {
                Icon(Icons.Filled.Refresh, "Refresh")
            }
        },
    ) { pad ->
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Filled.Notifications, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Text("No notifications yet", fontWeight = FontWeight.SemiBold)
                    Text("New customer orders will appear here.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().padding(pad),
                contentPadding = PaddingValues(horizontal = Biz.pad, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.id }) { n ->
                    val bg = if (!n.isRead) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface
                    val border = if (!n.isRead) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else b.cardBorder
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(bg)
                            .border(1.dp, border, RoundedCornerShape(12.dp))
                            .clickable {
                                vm.markRead(n.id)
                                if (n.orderId > 0L) onOpenOrder(n.orderId)
                            }
                            .padding(12.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!n.isRead) {
                                Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            }
                            Text(n.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            Text(fmtWhen(n.createdAt), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (n.body.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(n.body, fontSize = 12.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
