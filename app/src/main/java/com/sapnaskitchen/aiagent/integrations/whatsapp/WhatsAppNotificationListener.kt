package com.sapnaskitchen.aiagent.integrations.whatsapp

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationCompat
import com.sapnaskitchen.aiagent.automation.InboxProcessor
import com.sapnaskitchen.aiagent.automation.IncomingMessage
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Reads incoming WhatsApp / WhatsApp Business notifications through Android's official Notification Listener API,
 * only after the owner granted Notification Access AND switched on "Capture WhatsApp messages" in the app.
 *
 * It only reads what Android shows in the notification. It does not use WhatsApp Web, private APIs or reply actions,
 * and it never sends anything. Group chats and summary notifications are ignored. Message text is never logged.
 */
@AndroidEntryPoint
class WhatsAppNotificationListener : NotificationListenerService() {
    @Inject lateinit var inbox: InboxProcessor

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val messages = extract(sbn ?: return)
        if (messages.isEmpty()) return
        scope.launch { messages.forEach { runCatching { inbox.process(it) } } }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        val PACKAGES = setOf(ExternalApps.WHATSAPP, ExternalApps.WHATSAPP_BUSINESS)

        fun extract(sbn: StatusBarNotification): List<IncomingMessage> {
            if (sbn.packageName !in PACKAGES) return emptyList()
            val n = sbn.notification ?: return emptyList()
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
            val extras = n.extras ?: return emptyList()
            if (extras.getBoolean(NotificationCompat.EXTRA_IS_GROUP_CONVERSATION, false)) return emptyList()
            val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n)
            if (style != null) {
                if (style.isGroupConversation) return emptyList()
                val title = style.conversationTitle?.toString()
                return style.messages.mapNotNull { m ->
                    val sender = m.person?.name?.toString() ?: return@mapNotNull null // null person = our own message
                    val text = m.text?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    IncomingMessage(title ?: sender, text, m.timestamp, MessageSource.NOTIFICATION)
                }
            }
            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: return emptyList()
            val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: return emptyList()
            // Summary lines like "5 new messages" are not customer text.
            if (Regex("^\\d+ new messages?").containsMatchIn(text) || title.equals("WhatsApp", true) || title.equals("WhatsApp Business", true)) return emptyList()
            return listOf(IncomingMessage(title, text, sbn.postTime, MessageSource.NOTIFICATION))
        }
    }
}
