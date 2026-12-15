package com.sapnaskitchen.aiagent.integrations.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.sapnaskitchen.aiagent.automation.notifications.FcmDiagnostics
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.notifications.PushDispatchResult
import com.sapnaskitchen.aiagent.automation.notifications.PushTransport
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.OwnerNotificationRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Firebase Cloud Messaging client service.
 * Works when the app is foregrounded, backgrounded, or closed whenever a Firebase project (`google-services.json`)
 * is linked. Gracefully persists incoming push payloads and updates notification delivery status to FCM_DELIVERED.
 */
@AndroidEntryPoint
class SkFirebaseMessagingService : FirebaseMessagingService() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var notificationEngine: OwnerNotificationEngine
    @Inject lateinit var notificationRepo: OwnerNotificationRepository
    @Inject lateinit var audit: AuditRepository
    @Inject lateinit var backendSync: com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine
    @Inject lateinit var clock: Clock

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        scope.launch {
            runCatching {
                settingsRepository.update {
                    it.copy(
                        notifications = it.notifications.copy(
                            fcmLastToken = token,
                            fcmStatusDetail = "Registered FCM device token (${token.take(12)}…)",
                        ),
                    )
                }
                audit.log(AuditCategory.NOTIFICATION, "FCM registration token updated", "Token prefix: ${token.take(10)}")
                backendSync.pushFcmTokenIfConfigured(token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val typeName = data["eventType"] ?: OwnerNotificationType.NEW_ORDER_RECEIVED.name
        val type = runCatching { OwnerNotificationType.valueOf(typeName) }.getOrDefault(OwnerNotificationType.NEW_ORDER_RECEIVED)
        val eventKey = data["eventKey"] ?: "fcm:${message.messageId ?: clock.now()}"
        val title = message.notification?.title ?: data["title"] ?: type.label
        val body = message.notification?.body ?: data["body"] ?: "Tap to open Sapna's Kitchen"
        val customerPhone = data["customerPhone"]
        val orderNumber = data["orderNumber"]
        val statusLabel = data["status"]

        scope.launch {
            val rowId = notificationEngine.emit(
                eventKey = eventKey,
                type = type,
                title = title,
                body = body,
                customerPhone = customerPhone,
                statusLabel = statusLabel ?: orderNumber,
                takeoverReason = data["takeoverReason"],
                lastCustomerMessage = data["lastCustomerMessage"],
                lastCompletedStep = data["lastCompletedStep"],
                requiredAction = data["requiredAction"],
            )
            if (rowId != null) {
                notificationRepo.updateDelivery(
                    id = rowId,
                    status = com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus.FCM_DELIVERED,
                    error = null,
                    retryCount = 0,
                )
            }
        }
    }
}

/**
 * Honest FCM Push Transport. Never claims push notifications were delivered remotely unless FCM is configured
 * with a Firebase project (`google-services.json`) and token registration succeeds.
 */
@Singleton
class FcmPushTransport @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settingsRepository: SettingsRepository,
) : PushTransport {

    private fun isFirebaseInitialized(): Boolean = runCatching { FirebaseApp.getApps(context).isNotEmpty() }.getOrDefault(false)

    suspend fun refreshTokenDiagnostics(): FcmDiagnostics {
        if (!isFirebaseInitialized()) {
            val detail = "Firebase is not initialized (missing google-services.json). Local high-priority notifications remain active."
            settingsRepository.update {
                it.copy(notifications = it.notifications.copy(fcmStatusDetail = detail))
            }
            return FcmDiagnostics(configured = false, token = null, detail = detail)
        }
        return try {
            val token = FirebaseMessaging.getInstance().token.await()
            val detail = "FCM connected · token ${token.take(12)}…"
            settingsRepository.update {
                it.copy(notifications = it.notifications.copy(fcmLastToken = token, fcmStatusDetail = detail))
            }
            FcmDiagnostics(configured = true, token = token, detail = detail)
        } catch (e: Exception) {
            val detail = "FCM registration failed: ${e.message ?: e.javaClass.simpleName}"
            settingsRepository.update {
                it.copy(notifications = it.notifications.copy(fcmStatusDetail = detail))
            }
            FcmDiagnostics(configured = false, token = null, detail = detail)
        }
    }

    override fun diagnostics(): FcmDiagnostics {
        if (!isFirebaseInitialized()) {
            return FcmDiagnostics(
                configured = false,
                token = null,
                detail = "Firebase project not linked (missing google-services.json); local notifications active",
            )
        }
        return FcmDiagnostics(configured = true, token = null, detail = "FirebaseApp initialized")
    }

    override suspend fun send(notification: OwnerNotification): PushDispatchResult {
        if (!isFirebaseInitialized()) {
            return PushDispatchResult.NotConfigured
        }
        val prefs = settingsRepository.settings.first().notifications
        if (prefs.fcmLastToken.isNullOrBlank()) {
            return PushDispatchResult.Failed("No FCM device registration token available yet")
        }
        // Without a backend FCM v1 Service Account relay, device-only builds cannot invoke FCM HTTP v1 securely.
        return PushDispatchResult.NotConfigured
    }
}
