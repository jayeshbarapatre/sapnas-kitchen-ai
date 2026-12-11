package com.sapnaskitchen.aiagent.integrations.whatsapp

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Placeholder listener so the owner can grant Notification Access during setup.
 *
 * Phase 1 deliberately does NOT read, store or forward any notification content.
 * Capturing WhatsApp Business notifications is planned for a later phase and will only
 * be enabled after explicit owner approval.
 */
class WhatsAppNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Intentionally empty in Phase 1.
    }
}
