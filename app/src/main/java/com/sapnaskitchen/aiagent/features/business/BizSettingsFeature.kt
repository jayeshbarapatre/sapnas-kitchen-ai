package com.sapnaskitchen.aiagent.features.business

import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.VisualTransformation
import com.sapnaskitchen.aiagent.coreui.theme.DaisyTheme
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.findDaisyTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.DAISY_THEMES
import com.sapnaskitchen.aiagent.data.business.AdminSyncManager
import com.sapnaskitchen.aiagent.data.business.AppLock
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.LockConfig
import com.sapnaskitchen.aiagent.data.business.PinHasher
import com.sapnaskitchen.aiagent.data.business.SettingKeys
import com.sapnaskitchen.aiagent.domain.business.BizSettings
import com.sapnaskitchen.aiagent.domain.business.ProfitMode
import com.sapnaskitchen.aiagent.domain.business.SaleRecognition
import com.sapnaskitchen.aiagent.domain.model.ThemeMode
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class BizSettingsViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val lock: AppLock,
    private val adminSync: AdminSyncManager,
    private val settingsRepo: SettingsRepository,
) : ViewModel() {
    val settings = repo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val daisyTheme = repo.daisyTheme.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val themeMode = settingsRepo.settings.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val lockConfig = MutableStateFlow(LockConfig())
    val syncUrl = MutableStateFlow(AdminSyncManager.DEFAULT_BACKEND_URL)
    val syncToken = MutableStateFlow("")
    val autoSync = MutableStateFlow(true)
    val lastSyncAt = MutableStateFlow<Long?>(null)
    val syncing = MutableStateFlow(false)
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    init {
        refreshLock()
        viewModelScope.launch {
            syncUrl.value = repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.ifBlank { AdminSyncManager.DEFAULT_BACKEND_URL } ?: AdminSyncManager.DEFAULT_BACKEND_URL
            syncToken.value = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty()
            autoSync.value = repo.getSetting(SettingKeys.ADMIN_AUTO_SYNC) != "false"
            lastSyncAt.value = repo.getSetting(SettingKeys.ADMIN_LAST_SYNC_AT)?.toLongOrNull()
        }
    }

    fun saveAdminSync(url: String, token: String, auto: Boolean) = viewModelScope.launch {
        val cleanUrl = url.trim().ifBlank { AdminSyncManager.DEFAULT_BACKEND_URL }.trimEnd('/')
        val cleanToken = token.trim()
        repo.putSetting(SettingKeys.ADMIN_BACKEND_URL, cleanUrl)
        repo.putSetting(SettingKeys.ADMIN_API_TOKEN, cleanToken)
        repo.putSetting(SettingKeys.ADMIN_AUTO_SYNC, auto.toString())
        syncUrl.value = cleanUrl
        syncToken.value = cleanToken
        autoSync.value = auto
        if (cleanToken.isNotBlank()) syncNow() else msg.send("Admin sync settings saved")
    }

    fun loginAdminSync(url: String, username: String, password: String, auto: Boolean) = viewModelScope.launch {
        syncing.value = true
        val cleanUrl = url.trim().ifBlank { AdminSyncManager.DEFAULT_BACKEND_URL }.trimEnd('/')
        repo.putSetting(SettingKeys.ADMIN_AUTO_SYNC, auto.toString())
        autoSync.value = auto
        val res = adminSync.loginWithCredentials(cleanUrl, username, password)
        syncing.value = false
        syncUrl.value = repo.getSetting(SettingKeys.ADMIN_BACKEND_URL)?.ifBlank { AdminSyncManager.DEFAULT_BACKEND_URL } ?: cleanUrl
        syncToken.value = repo.getSetting(SettingKeys.ADMIN_API_TOKEN).orEmpty()
        lastSyncAt.value = repo.getSetting(SettingKeys.ADMIN_LAST_SYNC_AT)?.toLongOrNull()
        res.onSuccess { msg.send("Signed in · $it") }.onFailure { msg.send("Sign-in failed: ${it.message}") }
    }

    fun syncNow() = viewModelScope.launch {
        syncing.value = true
        val res = adminSync.syncNow()
        syncing.value = false
        lastSyncAt.value = repo.getSetting(SettingKeys.ADMIN_LAST_SYNC_AT)?.toLongOrNull()
        res.onSuccess { msg.send(it) }.onFailure { msg.send("Sync failed: ${it.message}") }
    }

    private fun refreshLock() = viewModelScope.launch { lockConfig.value = lock.config() }

    fun setTarget(text: String) = viewModelScope.launch {
        val n = text.trim().toIntOrNull()
        if (n == null || n !in 1..10_000) { msg.send("Enter a target between 1 and 10,000 orders"); return@launch }
        repo.setMonthlyTarget(n); msg.send("Monthly target set to $n orders")
    }

    fun setProfitMode(m: ProfitMode) = viewModelScope.launch { repo.setProfitMode(m) }
    fun setRecognition(r: SaleRecognition) = viewModelScope.launch { repo.setRecognition(r) }
    fun setDaisyTheme(name: String) = viewModelScope.launch {
        val clean = name.trim().lowercase()
        if (clean.isBlank()) {
            settingsRepo.update { it.copy(themeMode = ThemeMode.SYSTEM) }
            adminSync.saveDaisyTheme("")
            msg.send("Theme: System (light / dark)")
        } else {
            val d = com.sapnaskitchen.aiagent.coreui.theme.findDaisyTheme(clean)
            settingsRepo.update { it.copy(themeMode = if (d.isDark) ThemeMode.DARK else ThemeMode.LIGHT) }
            adminSync.saveDaisyTheme(d.name)
            msg.send("Theme: ${d.name}")
        }
    }

    fun setPin(pin: String) = viewModelScope.launch {
        withContext(Dispatchers.Default) { lock.setPin(pin) }
        refreshLock(); msg.send("App lock is on")
    }

    fun disableLock() = viewModelScope.launch { lock.disable(); refreshLock(); msg.send("App lock is off") }
    fun setBiometric(on: Boolean) = viewModelScope.launch { lock.setBiometric(on); refreshLock() }
}

fun biometricAvailable(context: Context): Boolean = runCatching { biometricCheck(context) }.getOrDefault(false)

private fun biometricCheck(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        context.packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FINGERPRINT)
    val bm = context.getSystemService(BiometricManager::class.java) ?: return false
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) == BiometricManager.BIOMETRIC_SUCCESS
    else @Suppress("DEPRECATION") bm.canAuthenticate() == BiometricManager.BIOMETRIC_SUCCESS
}

/** Shows the system biometric prompt (Android 9+), using the framework API so no extra library is needed. */
fun showBiometricPrompt(context: Context, onSuccess: () -> Unit, onFail: (String) -> Unit) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) { onFail("Biometric unlock needs Android 9 or newer"); return }
    val prompt = BiometricPrompt.Builder(context)
        .setTitle("Unlock Sapna's Kitchen")
        .setNegativeButton("Use PIN", context.mainExecutor) { _, _ -> onFail("") }
        .build()
    runCatching {
        prompt.authenticate(CancellationSignal(), context.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) = onSuccess()
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = onFail(errString?.toString().orEmpty())
        })
    }.onFailure { onFail(it.message.orEmpty()) }
}

@Composable
fun BizSettingsScreen(onBack: () -> Unit, onTheme: () -> Unit, vm: BizSettingsViewModel = hiltViewModel()) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ownerSettings by vm.themeMode.collectAsStateWithLifecycle()
    val lockCfg by vm.lockConfig.collectAsStateWithLifecycle()
    val syncUrl by vm.syncUrl.collectAsStateWithLifecycle()
    val syncToken by vm.syncToken.collectAsStateWithLifecycle()
    val autoSync by vm.autoSync.collectAsStateWithLifecycle()
    val lastSyncAt by vm.lastSyncAt.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var pinDialog by remember { mutableStateOf(false) }
    BizScaffold(title = "Business settings", onBack = onBack, messages = vm.messages) { pad ->
        val s = settings ?: BizSettings()
        var target by rememberText(s.monthlyTarget, s.monthlyTarget.toString())
        var urlInput by rememberText(syncUrl, syncUrl)
        var tokenInput by rememberText(syncToken, syncToken)
        var useCredLogin by remember { mutableStateOf(false) }
        var userInput by remember { mutableStateOf("sapna") }
        var passInput by remember { mutableStateOf("") }
        var showPass by remember { mutableStateOf(false) }
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(Biz.pad, 4.dp, Biz.pad, 32.dp),
            verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
            item {
                Panel(title = "Admin Web Dashboard Sync") {
                    Text(
                        "Open ${urlInput.trimEnd('/')}/admin in any browser to add Menu Items, Orders, Customers & Expenses. " +
                            "They automatically sync to this app.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Field(urlInput, { urlInput = it }, "Dashboard Server URL")
                    Spacer(Modifier.height(4.dp))
                    if (useCredLogin) {
                        Field(userInput, { userInput = it }, "User ID")
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = passInput,
                            onValueChange = { passInput = it },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Password", fontSize = 13.sp) },
                            singleLine = true,
                            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            trailingIcon = {
                                IconButton(onClick = { showPass = !showPass }) {
                                    Icon(
                                        if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        if (showPass) "Hide" else "Show",
                                    )
                                }
                            },
                            shape = Biz.small,
                        )
                    } else {
                        Field(tokenInput, { tokenInput = it }, "Admin API Token (BACKEND_API_TOKEN)")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Auto-sync every 60s", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(lastSyncAt?.let { "Last synced: ${fmtWhen(it)}" } ?: "Not synced yet",
                                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(autoSync, { on -> vm.saveAdminSync(urlInput, tokenInput, on) })
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (useCredLogin) {
                            ActionButton(
                                if (syncing) "Signing in…" else "Sign in & Sync",
                                { vm.loginAdminSync(urlInput, userInput, passInput, autoSync) },
                                Modifier.weight(1f),
                                enabled = !syncing && userInput.isNotBlank() && passInput.isNotEmpty(),
                            )
                        } else {
                            ActionButton("Save & Sync", { vm.saveAdminSync(urlInput, tokenInput, autoSync) }, Modifier.weight(1f), enabled = !syncing)
                        }
                        ActionButton(if (syncing) "Syncing…" else "Sync Now", vm::syncNow, Modifier.weight(1f), primary = false, enabled = !syncing)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                        TextButton(onClick = { useCredLogin = !useCredLogin }) {
                            Text(
                                if (useCredLogin) "Or connect with API Token" else "Sign in with User ID & Password",
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            item {
                val nm = remember { androidx.core.app.NotificationManagerCompat.from(ctx) }
                val notifOk = remember { nm.areNotificationsEnabled() }
                val exactAlarmOk = remember {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                        (ctx.getSystemService(android.content.Context.ALARM_SERVICE) as? android.app.AlarmManager)?.canScheduleExactAlarms() ?: true
                    } else true
                }
                val batteryOk = remember {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        (ctx.getSystemService(android.content.Context.POWER_SERVICE) as? android.os.PowerManager)?.isIgnoringBatteryOptimizations(ctx.packageName) ?: true
                    } else true
                }
                Panel(title = "Reminder & Alarm Reliability") {
                    Text(
                        "Notifications: ${if (notifOk) "Allowed" else "Blocked"} · Exact Alarms: ${if (exactAlarmOk) "Allowed" else "Needs Permission"} · Battery: ${if (batteryOk) "Unrestricted" else "Restricted"}",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (notifOk && exactAlarmOk && batteryOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!exactAlarmOk && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                            ActionButton("Allow Exact Alarms", {
                                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).apply {
                                    data = android.net.Uri.parse("package:${ctx.packageName}")
                                })
                            }, Modifier.weight(1f), primary = false)
                        }
                        if (!batteryOk && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                            ActionButton("Unrestricted Battery", {
                                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                            }, Modifier.weight(1f), primary = false)
                        }
                    }
                    Text("Ensures 3-hour advance delivery reminders and customer QR order alerts fire even when the app is closed.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Panel(title = "Monthly order target") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Field(target, { v -> target = v.filter(Char::isDigit).take(5) }, "Orders per month", Modifier.weight(1f), KeyboardType.Number)
                        Spacer(Modifier.width(8.dp))
                        ActionButton("Save", { vm.setTarget(target) }, enabled = target.toIntOrNull() != s.monthlyTarget)
                    }
                    Text("Progress uses calendar days and counts orders that are counted as sales (see below).", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item {
                Panel(title = "When does an order count as a sale?") {
                    Segmented(SaleRecognition.entries, s.recognition, {
                        when (it) { SaleRecognition.CONFIRMED_ONWARD -> "From confirmed"; SaleRecognition.DELIVERED_ONLY -> "Only delivered" }
                    }, vm::setRecognition)
                    Text(
                        when (s.recognition) {
                            SaleRecognition.CONFIRMED_ONWARD -> "Confirmed, preparing, ready and delivered orders count. Received (unconfirmed) and cancelled orders do not."
                            SaleRecognition.DELIVERED_ONLY -> "Only delivered orders count towards sales, profit and the target."
                        }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            item {
                Panel(title = "Product cost for profit") {
                    Segmented(ProfitMode.entries, s.profitMode, {
                        when (it) { ProfitMode.ESTIMATED_COSTS -> "Per-order cost"; ProfitMode.ACTUAL_PURCHASES -> "Actual purchases" }
                    }, vm::setProfitMode)
                    Text(
                        when (s.profitMode) {
                            ProfitMode.ESTIMATED_COSTS -> "Uses the cost saved on each order item (recommended). Ingredient expenses (chicken, packaging, masala, oil, gas) " +
                                "are tracked as cash-out but not subtracted again, so nothing is counted twice."
                            ProfitMode.ACTUAL_PURCHASES -> "Uses ingredient expenses entered in the period as product cost. Per-order cost estimates are ignored for profit."
                        }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            item {
                Panel(title = "App lock") {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("PIN lock", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text("Asks for a PIN when the app opens or after 1 minute in the background.", fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(lockCfg.enabled, { on -> if (on) pinDialog = true else vm.disableLock() })
                    }
                    if (lockCfg.enabled) {
                        TextButton({ pinDialog = true }) { Text("Change PIN") }
                        val bioOk = remember { biometricAvailable(ctx) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Fingerprint / face unlock", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(if (bioOk) "PIN still works as a fallback." else "Not available on this phone (needs Android 9+ and an enrolled biometric).",
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Switch(lockCfg.biometric && bioOk, vm::setBiometric, enabled = bioOk)
                        }
                    }
                    Text("Forgot the PIN? The only way back in is clearing app data, which deletes everything — keep backups.", fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item {
                val curDaisy by vm.daisyTheme.collectAsStateWithLifecycle()
                val autoSelected = curDaisy.isNullOrBlank()
                val isSysDark = androidx.compose.foundation.isSystemInDarkTheme()
                val activeTheme: DaisyTheme = if (autoSelected) {
                    findDaisyTheme(if (isSysDark) "dark" else "light")
                } else {
                    findDaisyTheme(curDaisy)
                }
                var themeMenuOpen by remember { mutableStateOf(false) }
                var themeSearch by remember { mutableStateOf("") }
                Panel(title = "Color Theme (daisyUI · ${DAISY_THEMES.size} themes)") {
                    Text(
                        if (autoSelected) "Active: Auto (light / dark) · Syncs with Admin" else "Active: ${activeTheme.name} · Syncs with Admin",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, SkBrand.tokens.cardBorder, RoundedCornerShape(10.dp))
                                .clickable {
                                    themeSearch = ""
                                    themeMenuOpen = true
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            DaisyThemeSwatchRow(activeTheme)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                if (autoSelected) "auto (light / dark)" else activeTheme.name,
                                modifier = Modifier.weight(1f),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                            )
                            Icon(
                                Icons.Filled.KeyboardArrowDown,
                                contentDescription = "Choose Theme",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        DropdownMenu(
                            expanded = themeMenuOpen,
                            onDismissRequest = { themeMenuOpen = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .width(292.dp)
                                .border(1.dp, SkBrand.tokens.cardBorder, RoundedCornerShape(12.dp)),
                        ) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                OutlinedTextField(
                                    value = themeSearch,
                                    onValueChange = { themeSearch = it },
                                    placeholder = { Text("Search 35 daisyUI themes...", fontSize = 12.sp) },
                                    singleLine = true,
                                    shape = Biz.small,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(max = 280.dp)
                                    .verticalScroll(rememberScrollState()),
                            ) {
                                val q = themeSearch.trim().lowercase()
                                if (q.isEmpty() || "auto light dark system".contains(q)) {
                                    val autoPreview = findDaisyTheme(if (isSysDark) "dark" else "light")
                                    DropdownMenuItem(
                                        text = {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                DaisyThemeSwatchRow(autoPreview)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    "auto (light / dark)",
                                                    modifier = Modifier.weight(1f),
                                                    fontSize = 13.sp,
                                                    fontWeight = if (autoSelected) FontWeight.Bold else FontWeight.Medium,
                                                )
                                                if (autoSelected) {
                                                    Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        },
                                        onClick = {
                                            vm.setDaisyTheme("")
                                            themeMenuOpen = false
                                        },
                                    )
                                }
                                DAISY_THEMES.filter { q.isEmpty() || it.name.contains(q, ignoreCase = true) }.forEach { t ->
                                    val selected = !autoSelected && curDaisy.equals(t.name, ignoreCase = true)
                                    DropdownMenuItem(
                                        text = {
                                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                                DaisyThemeSwatchRow(t)
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    t.name,
                                                    modifier = Modifier.weight(1f),
                                                    fontSize = 13.sp,
                                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                )
                                                if (selected) {
                                                    Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        },
                                        onClick = {
                                            vm.setDaisyTheme(t.name)
                                            themeMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (pinDialog) SetPinDialog({ pinDialog = false }) { vm.setPin(it); pinDialog = false }
}

@Composable
private fun DaisyThemeSwatchRow(t: DaisyTheme) {
    Row(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(t.base100)
            .border(1.dp, t.base300, RoundedCornerShape(6.dp))
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(5.dp).height(14.dp).clip(RoundedCornerShape(2.dp))) {
            Box(Modifier.fillMaxWidth().weight(1f).background(t.base200))
            Box(Modifier.fillMaxWidth().weight(1f).background(t.base300))
        }
        listOf(
            t.primary to t.primaryContent,
            t.secondary to t.secondaryContent,
            t.accent to t.accentContent,
            t.neutral to t.neutralContent,
        ).forEach { (bg, fg) ->
            Box(
                Modifier
                    .size(14.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Text("A", fontSize = 8.sp, fontWeight = FontWeight.Bold, color = fg, lineHeight = 9.sp)
            }
        }
    }
}

@Composable
private fun SetPinDialog(onDismiss: () -> Unit, onSet: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val err = when {
        a.isNotEmpty() && !PinHasher.isValidPin(a) -> "4 to 6 digits"
        b.isNotEmpty() && a != b -> "PINs do not match"
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set app PIN") },
        text = {
            Column {
                PinInput(a, { a = it }, "New PIN", err)
                PinInput(b, { b = it }, "Repeat PIN", null)
            }
        },
        confirmButton = { TextButton({ onSet(a) }, enabled = PinHasher.isValidPin(a) && a == b) { Text("Set PIN") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PinInput(value: String, onChange: (String) -> Unit, label: String, error: String?, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value, { v -> onChange(v.filter(Char::isDigit).take(6)) }, modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), isError = error != null, supportingText = error?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), shape = Biz.small,
        textStyle = MaterialTheme.typography.titleLarge.copy(textAlign = TextAlign.Center, letterSpacing = 8.sp),
    )
}

// ------------------------------------------------------------------------------------------------------------- lock screen
@HiltViewModel
class LockViewModel @Inject constructor(private val lock: AppLock) : ViewModel() {
    val config = MutableStateFlow<LockConfig?>(null)
    val error = MutableStateFlow<String?>(null)
    private var failures = 0
    init { viewModelScope.launch { config.value = lock.config() } }

    fun submit(pin: String, clear: () -> Unit) = viewModelScope.launch {
        val ok = withContext(Dispatchers.Default) { lock.verify(pin) }
        if (!ok) {
            failures++
            error.value = "Wrong PIN" + if (failures >= 3) " ($failures attempts)" else ""
            if (failures >= 5) kotlinx.coroutines.delay(failures * 1_000L)
            clear()
        }
    }

    fun biometricOk() = lock.unlockedByBiometric()
}

@Composable
fun LockScreen(vm: LockViewModel = hiltViewModel()) {
    val cfg by vm.config.collectAsStateWithLifecycle()
    val err by vm.error.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    val bio = cfg?.biometric == true && remember { biometricAvailable(ctx) }
    val askBio = { showBiometricPrompt(ctx.findActivityContext(), vm::biometricOk) { } }
    LaunchedEffect(bio) { if (bio) askBio() }
    // Back must not reach the screens underneath the lock.
    androidx.activity.compose.BackHandler { (ctx.findActivityContext() as? android.app.Activity)?.moveTaskToBack(true) }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.Center) {
            Column(Modifier.widthIn(max = 320.dp).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(56.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Lock, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.primary)
                }
                Text("Sapna's Kitchen", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Enter your PIN", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                PinInput(pin, { pin = it; vm.error.value = null }, "PIN", err)
                Spacer(Modifier.height(8.dp))
                ActionButton("Unlock", { vm.submit(pin) { pin = "" } }, Modifier.fillMaxWidth(), enabled = pin.length >= 4)
                if (bio) {
                    Spacer(Modifier.height(8.dp))
                    ActionButton("Use fingerprint / face", { askBio() }, Modifier.fillMaxWidth(), icon = Icons.Filled.Fingerprint, primary = false)
                }
            }
        }
    }
}

private tailrec fun Context.findActivityContext(): Context = when (this) {
    is android.app.Activity -> this
    is ContextWrapper -> baseContext.findActivityContext()
    else -> this
}
