package com.sapnaskitchen.aiagent.features.settings

import android.Manifest
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.Notifications
import com.sapnaskitchen.aiagent.core.format.formatDateTime
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.IconBadge
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.repository.BackupRepository
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import com.sapnaskitchen.aiagent.security.BackupCrypto
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

// ------------------------------------------------------------------ Permissions

private data class PermissionStatus(val granted: Boolean, val label: String, val tone: StatusTone)

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == android.content.pm.PackageManager.PERMISSION_GRANTED

@Composable
fun PermissionsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    OnResume { tick++ }
    var explain by rememberSaveable { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { tick++ }
    val locationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { tick++ }

    val notifications = remember(tick) {
        val ok = Notifications.canPost(context)
        PermissionStatus(ok, if (ok) "Allowed" else "Not allowed", if (ok) StatusTone.Success else StatusTone.Warning)
    }
    val listener = remember(tick) {
        val ok = ExternalApps.isNotificationAccessGranted(context)
        PermissionStatus(ok, if (ok) "Granted" else "Not granted", if (ok) StatusTone.Success else StatusTone.Neutral)
    }
    val location = remember(tick) {
        val fine = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)
        val coarse = granted(context, Manifest.permission.ACCESS_COARSE_LOCATION)
        PermissionStatus(fine || coarse, if (fine) "Precise" else if (coarse) "Approximate" else "Not granted",
            if (fine || coarse) StatusTone.Success else StatusTone.Neutral)
    }
    val battery = remember(tick) {
        val ok = context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
        PermissionStatus(ok, if (ok) "Unrestricted" else "Optimised", if (ok) StatusTone.Success else StatusTone.Neutral)
    }

    SkScreen(title = "Permissions", subtitle = "Nothing is requested without your tap", onBack = onBack) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            message?.let { InfoBanner(it, StatusTone.Info) }
            PermissionCard(Icons.Default.Language, "Internet", "Used only to reach services you configure (OpenAI, Google, Meta, Porter). Granted automatically by Android.",
                PermissionStatus(true, "Allowed", StatusTone.Success))
            PermissionCard(Icons.Default.Notifications, "Notifications", "Order, payment, delivery and urgent AI takeover alerts on this phone. Without it you will miss them.", notifications) {
                if (!notifications.granted) {
                    PrimaryButton("Allow notifications", {
                        if (Build.VERSION.SDK_INT >= 33 && !granted(context, Manifest.permission.POST_NOTIFICATIONS)) explain = "notifications"
                        else ExternalApps.openAppNotificationSettings(context)
                    }, Modifier.fillMaxWidth())
                } else {
                    SecondaryButton("Send test notification", {
                        val ok = Notifications.post(context, 2001, Notifications.CHANNEL_GENERAL, "Notifications work", "Sapna's Kitchen AI Agent can alert you.")
                        message = if (ok) "Test notification sent." else "Could not post — check system notification settings."
                    }, Modifier.fillMaxWidth())
                }
            }
            PermissionCard(Icons.Default.NotificationsActive, "Notification access",
                "Lets the app read incoming WhatsApp Business messages, only after you turn on message capture. Nothing is read otherwise.", listener) {
                SecondaryButton(if (listener.granted) "Manage" else "Open settings", { ExternalApps.openNotificationAccessSettings(context) }, Modifier.fillMaxWidth())
            }
            PermissionCard(Icons.Default.LocationOn, "Location",
                "Used once, on your tap, to fill the kitchen pickup coordinates. Never tracked in the background.", location) {
                if (!location.granted) PrimaryButton("Allow location", { explain = "location" }, Modifier.fillMaxWidth())
                else SecondaryButton("App settings", { ExternalApps.openAppDetails(context) }, Modifier.fillMaxWidth())
            }
            PermissionCard(Icons.Default.BatteryChargingFull, "Background processing",
                "Only needed if you enable automatic health checks and see them delayed. Most owners can leave this optimised.", battery) {
                SecondaryButton("Battery settings", { ExternalApps.openBatteryOptimizationSettings(context) }, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(Spacing.xxl))
        }
    }

    when (explain) {
        "notifications" -> ConfirmDialog("Allow notifications?", "Android will ask for permission. You can change it later in system settings.",
            "Continue", { if (Build.VERSION.SDK_INT >= 33) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }, { explain = null })
        "location" -> ConfirmDialog("Allow location?", "Location is read only when you tap \"Use current location\" in the business profile.",
            "Continue", { locationLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, { explain = null })
    }
}

@Composable
private fun PermissionCard(icon: ImageVector, title: String, why: String, status: PermissionStatus, action: (@Composable () -> Unit)? = null) {
    SkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconBadge(icon, MaterialTheme.colorScheme.onSecondaryContainer, MaterialTheme.colorScheme.secondaryContainer, 36)
            Spacer(Modifier.width(Spacing.md))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            StatusPill(status.label, status.tone)
        }
        Spacer(Modifier.height(Spacing.sm))
        Text(why, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) { Spacer(Modifier.height(Spacing.md)); action() }
    }
}

// ------------------------------------------------------------------ Backup

data class BackupUiState(val working: Boolean = false, val lastResult: String? = null, val lastSuccess: Boolean = true)

@HiltViewModel
class BackupViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val backup: BackupRepository,
) : ViewModel() {
    val state = MutableStateFlow(BackupUiState())
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun suggestedFileName(): String =
        "sapnas-kitchen-backup-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".skbak"

    fun export(uri: Uri, password: String) = viewModelScope.launch {
        state.value = BackupUiState(working = true)
        val result = runCatching {
            backup.export(password.toCharArray()) { bytes ->
                context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: error("Could not open the selected file")
            }
        }
        state.value = result.fold(
            { BackupUiState(false, "Backup saved: ${it.orders} orders, ${it.menuItems} menu items, ${it.conversations} conversations.", true) },
            { BackupUiState(false, "Backup failed: ${it.message}", false) },
        )
    }

    fun restore(uri: Uri, password: String) = viewModelScope.launch {
        state.value = BackupUiState(working = true)
        val result = runCatching {
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Could not open the selected file")
            }
            backup.restore(bytes, password.toCharArray())
        }
        state.value = result.fold(
            { BackupUiState(false, "Restored backup from ${formatDateTime(it.createdAt)}: ${it.orders} orders, ${it.menuItems} menu items. Kitchen is CLOSED, AI PAUSED, Porter automation OFF. Re-enter API keys.", true) },
            {
                val msg = when (it) {
                    is BackupCrypto.WrongPasswordException -> "Wrong password or damaged file."
                    is BackupCrypto.InvalidBackupException -> it.message ?: "Invalid backup file."
                    else -> "Restore failed: ${it.message}"
                }
                BackupUiState(false, msg, false)
            },
        )
    }
}

@Composable
fun BackupScreen(onBack: () -> Unit, vm: BackupViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var exportPassword by rememberSaveable { mutableStateOf("") }
    var exportConfirm by rememberSaveable { mutableStateOf("") }
    var exportError by remember { mutableStateOf<String?>(null) }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var restorePassword by rememberSaveable { mutableStateOf("") }
    var confirmRestore by remember { mutableStateOf(false) }

    val createLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.export(uri, exportPassword)
    }
    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }

    SkScreen(title = "Backup & restore", onBack = onBack, messages = vm.messages) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            InfoBanner("Backups are encrypted with your password (AES-256). API keys are never included — re-enter them after restoring.",
                StatusTone.Info, icon = Icons.Default.Lock)
            state.lastResult?.let { InfoBanner(it, if (state.lastSuccess) StatusTone.Success else StatusTone.Danger) }
            SectionHeader("Create backup")
            SkCard {
                SkTextField(exportPassword, { exportPassword = it; exportError = null }, "Backup password", secret = true,
                    supporting = "At least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters. Without it the backup cannot be opened.")
                SkTextField(exportConfirm, { exportConfirm = it; exportError = null }, "Confirm password", secret = true, error = exportError)
                PrimaryButton("Save backup file", {
                    exportError = when {
                        exportPassword.length < BackupCrypto.MIN_PASSWORD_LENGTH -> "Password is too short"
                        exportPassword != exportConfirm -> "Passwords do not match"
                        else -> null
                    }
                    if (exportError == null) createLauncher.launch(vm.suggestedFileName())
                }, Modifier.fillMaxWidth(), loading = state.working, icon = Icons.Default.CloudUpload)
            }
            SectionHeader("Restore")
            SkCard {
                Text("Restoring replaces all orders, menu, conversations and settings on this phone.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(Spacing.md))
                SecondaryButton("Choose backup file", { openLauncher.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(),
                    enabled = !state.working, icon = Icons.Default.CloudDownload)
            }
            Spacer(Modifier.height(Spacing.xxl))
        }
    }

    restoreUri?.let { uri ->
        SkBottomSheet(onDismiss = { restoreUri = null; restorePassword = "" }, title = "Enter backup password") {
            SkTextField(restorePassword, { restorePassword = it }, "Backup password", secret = true)
            Spacer(Modifier.height(Spacing.md))
            PrimaryButton("Restore", { confirmRestore = true }, Modifier.fillMaxWidth(), enabled = restorePassword.isNotEmpty(), destructive = true)
        }
        if (confirmRestore) {
            ConfirmDialog("Replace all data?", "Everything currently on this phone will be replaced by the backup.", "Restore",
                onConfirm = { vm.restore(uri, restorePassword); restoreUri = null; restorePassword = "" },
                onDismiss = { confirmRestore = false }, destructive = true)
        }
    }
}
