package com.sapnaskitchen.aiagent.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.activity.viewModels
import com.sapnaskitchen.aiagent.app.navigation.PendingNotificationDeepLink
import com.sapnaskitchen.aiagent.app.navigation.SkNavHost
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.coreui.theme.SkTheme
import com.sapnaskitchen.aiagent.domain.model.ThemeMode
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine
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
    private val backendSync: BackendSyncEngine,
) : ViewModel() {
    /** null until settings are read, so the theme never flashes. */
    val themeMode = settingsRepository.settings.map<_, ThemeMode?> { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _deepLink = MutableStateFlow<PendingNotificationDeepLink?>(null)
    val deepLink = _deepLink.asStateFlow()

    fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val dataUri = intent.data?.toString()
        if (!dataUri.isNullOrBlank() && intent.data?.scheme == "sapnaskitchen") {
            viewModelScope.launch { backendSync.pairFromSetupLink(dataUri) }
            return
        }
        val orderId = intent.getLongExtra(OwnerNotificationEngine.EXTRA_ORDER_ID, -1L).takeIf { it > 0 }
        val convId = intent.getLongExtra(OwnerNotificationEngine.EXTRA_CONVERSATION_ID, -1L).takeIf { it > 0 }
        if (orderId != null || convId != null) {
            _deepLink.value = PendingNotificationDeepLink(orderId = orderId, conversationId = convId)
        }
    }

    fun consumeDeepLink() {
        _deepLink.value = null
    }
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.themeMode.value == null }
        vm.handleIntent(intent)
        enableEdgeToEdge()
        setContent {
            val mode by vm.themeMode.collectAsStateWithLifecycle()
            val link by vm.deepLink.collectAsStateWithLifecycle()
            SkTheme(themeMode = mode ?: ThemeMode.SYSTEM) {
                SkNavHost(deepLink = link, onConsumeDeepLink = vm::consumeDeepLink)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        vm.handleIntent(intent)
    }
}
