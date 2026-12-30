package com.sapnaskitchen.aiagent.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalView
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.app.navigation.SkNavHost
import com.sapnaskitchen.aiagent.coreui.theme.SkTheme
import com.sapnaskitchen.aiagent.data.business.AdvanceReminderLogic
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.domain.model.ThemeMode
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
    businessRepository: BusinessRepository,
) : ViewModel() {
    /** null until settings are read, so the theme never flashes. */
    val themeMode = settingsRepository.settings.map<_, ThemeMode?> { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val daisyTheme = businessRepository.daisyTheme
        .stateIn(viewModelScope, SharingStarted.Eagerly, "dark")

    private val _openOrderId = MutableStateFlow<Long?>(null)
    val openOrderId = _openOrderId.asStateFlow()

    fun handleIntent(intent: Intent?) {
        val id = intent?.getLongExtra(AdvanceReminderLogic.EXTRA_ORDER_ID, -1L) ?: -1L
        if (id > 0L) _openOrderId.value = id
    }

    fun consumeOpenOrder() {
        _openOrderId.value = null
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    @Inject lateinit var appLock: com.sapnaskitchen.aiagent.data.business.AppLock
    @Inject lateinit var adminSync: com.sapnaskitchen.aiagent.data.business.AdminSyncManager

    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.themeMode.value == null || appLock.locked.value == null }
        lifecycleScope.launch { appLock.initialise() }
        vm.handleIntent(intent)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        enableEdgeToEdge()
        setContent {
            val mode by vm.themeMode.collectAsStateWithLifecycle()
            val daisy by vm.daisyTheme.collectAsStateWithLifecycle()
            val locked by appLock.locked.collectAsStateWithLifecycle()
            val openOrderId by vm.openOrderId.collectAsStateWithLifecycle()
            SkTheme(themeMode = mode ?: ThemeMode.SYSTEM, daisyThemeName = daisy) {
                val view = LocalView.current
                val isDark = com.sapnaskitchen.aiagent.coreui.theme.SkBrand.tokens.isDark
                if (!view.isInEditMode) {
                    SideEffect {
                        WindowCompat.getInsetsController(window, view).apply {
                            isAppearanceLightStatusBars = !isDark
                            isAppearanceLightNavigationBars = !isDark
                        }
                    }
                }
                androidx.compose.foundation.layout.Box {
                    SkNavHost(openOrderId = openOrderId, onConsumeOpenOrder = vm::consumeOpenOrder)
                    if (locked != false) com.sapnaskitchen.aiagent.features.business.LockScreen()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { appLock.onForeground(System.currentTimeMillis()) }
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { adminSync.syncNow() } }
        runCatching { com.sapnaskitchen.aiagent.data.business.OrderAlertService.start(this) }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) appLock.onBackground(System.currentTimeMillis())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.handleIntent(intent)
    }
}
