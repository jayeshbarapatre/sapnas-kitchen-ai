package com.sapnaskitchen.aiagent.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.app.navigation.SkNavHost
import com.sapnaskitchen.aiagent.coreui.theme.SkTheme
import com.sapnaskitchen.aiagent.domain.model.ThemeMode
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    settingsRepository: SettingsRepository,
) : ViewModel() {
    /** null until settings are read, so the theme never flashes. */
    val themeMode = settingsRepository.settings.map<_, ThemeMode?> { it.themeMode }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    @Inject lateinit var appLock: com.sapnaskitchen.aiagent.data.business.AppLock

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        splash.setKeepOnScreenCondition { vm.themeMode.value == null || appLock.locked.value == null }
        lifecycleScope.launch { appLock.initialise() }
        enableEdgeToEdge()
        setContent {
            val mode by vm.themeMode.collectAsStateWithLifecycle()
            val locked by appLock.locked.collectAsStateWithLifecycle()
            SkTheme(themeMode = mode ?: ThemeMode.SYSTEM) {
                androidx.compose.foundation.layout.Box {
                    SkNavHost()
                    if (locked != false) com.sapnaskitchen.aiagent.features.business.LockScreen()
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        lifecycleScope.launch { appLock.onForeground(System.currentTimeMillis()) }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) appLock.onBackground(System.currentTimeMillis())
    }
}
