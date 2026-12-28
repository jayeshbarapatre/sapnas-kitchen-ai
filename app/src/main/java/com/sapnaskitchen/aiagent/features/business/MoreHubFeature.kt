package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.EventAvailable
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class MoreLink(val label: String, val sub: String, val icon: ImageVector, val onClick: () -> Unit)

@Composable
fun BizMoreScreen(business: List<MoreLink>) {
    BizScaffold(title = "More") { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(Biz.pad, 0.dp, Biz.pad, 24.dp),
            verticalArrangement = Arrangement.spacedBy(Biz.gap),
        ) {
            item { LinkGroup("Restaurant management", business) }
        }
    }
}

@Composable
private fun LinkGroup(title: String, links: List<MoreLink>) {
    SectionLabel(title)
    Panel(contentPadding = 0.dp) {
        links.forEachIndexed { i, l ->
            if (i > 0) HDivider(Modifier.padding(start = 52.dp))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = l.onClick).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(30.dp).clip(Biz.small).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
                    Icon(l.icon, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(l.label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(l.sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

object MoreIcons {
    val products = Icons.Filled.Inventory2
    val expenses = Icons.AutoMirrored.Filled.ReceiptLong
    val closing = Icons.Filled.EventAvailable
    val payments = Icons.Filled.Payments
    val backup = Icons.Filled.Backup
    val settings = Icons.Filled.Settings
}
