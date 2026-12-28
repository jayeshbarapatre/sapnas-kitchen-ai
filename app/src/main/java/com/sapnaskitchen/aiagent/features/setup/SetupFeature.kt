package com.sapnaskitchen.aiagent.features.setup

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SplashViewModel @Inject constructor(settingsRepository: SettingsRepository) : ViewModel() {
    val needsSetup = MutableStateFlow<Boolean?>(null)

    init {
        viewModelScope.launch {
            val s = settingsRepository.settings.first()
            delay(500)
            needsSetup.value = !s.setupCompleted && !s.setupDeferred
        }
    }
}

@Composable
fun SplashScreen(onReady: (needsSetup: Boolean) -> Unit, vm: SplashViewModel = hiltViewModel()) {
    val needsSetup by vm.needsSetup.collectAsStateWithLifecycle()
    LaunchedEffect(needsSetup) { needsSetup?.let(onReady) }
    val b = SkBrand.tokens
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val scale by animateFloatAsState(if (shown) 1f else 0.6f, spring(dampingRatio = 0.55f, stiffness = 220f), label = "logo")
    val alpha by animateFloatAsState(if (shown) 1f else 0f, tween(600), label = "fade")
    Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Color(0xFF0A0A0A))) {
        Icon(
            SkIcons.Drumstick, null, tint = androidx.compose.ui.graphics.Color(0xFFF26B3A).copy(alpha = 0.08f),
            modifier = Modifier.size(420.dp).align(Alignment.BottomEnd)
                .graphicsLayer { translationX = 120f; translationY = 80f; rotationZ = -18f },
        )
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier.size(112.dp).graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(34.dp)).background(androidx.compose.ui.graphics.Color(0xFFF26B3A)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(SkIcons.Drumstick, null, tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(64.dp))
            }
            Spacer(Modifier.height(Spacing.xl))
            Column(Modifier.graphicsLayer { this.alpha = alpha }, horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Sapna's Kitchen", style = MaterialTheme.typography.displaySmall, color = androidx.compose.ui.graphics.Color.White)
                Spacer(Modifier.height(Spacing.xs))
                Text("RESTAURANT BUSINESS MANAGER", style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 2.sp), color = androidx.compose.ui.graphics.Color(0xFFF26B3A))
            }
            Spacer(Modifier.height(Spacing.xxxl))
            LinearProgressIndicator(
                modifier = Modifier.padding(horizontal = 120.dp).fillMaxWidth().clip(CircleShape),
                color = androidx.compose.ui.graphics.Color(0xFFF26B3A),
                trackColor = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.14f),
            )
        }
        Text(
            "Ghar jaisa swaad, smartly managed",
            style = MaterialTheme.typography.bodyMedium,
            color = androidx.compose.ui.graphics.Color(0xFFA1A1AA),
            modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = Spacing.xxl).graphicsLayer { this.alpha = alpha },
        )
    }
}
