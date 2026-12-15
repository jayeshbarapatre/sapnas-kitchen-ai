package com.sapnaskitchen.aiagent.features.messaging

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.automation.messaging.AutomationOutcome
import com.sapnaskitchen.aiagent.automation.messaging.MessagingAutomation
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.KeyValueRow
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SectionHeader
import com.sapnaskitchen.aiagent.coreui.components.SegmentedTabs
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkChip
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.MenuDocument
import com.sapnaskitchen.aiagent.domain.model.MenuDocumentKind
import com.sapnaskitchen.aiagent.domain.model.MessageTemplates
import com.sapnaskitchen.aiagent.domain.model.MessagingAutomationSettings
import com.sapnaskitchen.aiagent.domain.model.PaymentQr
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.CredentialRepository
import com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class MessagingUiState(
    val loading: Boolean = true,
    val config: MessagingAutomationSettings = MessagingAutomationSettings(),
    val businessName: String = "",
    val whatsAppReady: Boolean = false,
    val menus: List<MenuDocument> = emptyList(),
    val qrs: List<PaymentQr> = emptyList(),
    val history: List<AutoMessage> = emptyList(),
    val chats: List<Conversation> = emptyList(),
)

enum class MessagingTab(val label: String) { SETTINGS("Automations"), MENU("Menu"), QR("Payment QR"), HISTORY("History") }

@HiltViewModel
class MessagingAutomationViewModel @Inject constructor(
    private val app: Application,
    private val settings: SettingsRepository,
    private val repo: MessagingRepository,
    private val automation: MessagingAutomation,
    private val audit: AuditRepository,
    private val clock: Clock,
    credentials: CredentialRepository,
    conversations: ConversationRepository,
) : AndroidViewModel(app) {

    private val whatsApp = combine(credentials.configuredKeys, settings.integrationConfig) { keys, cfg ->
        CredentialKey.WHATSAPP_ACCESS_TOKEN in keys && cfg.whatsAppPhoneNumberId.isNotBlank()
    }

    val state = combine(
        settings.settings, whatsApp, repo.observeMenuDocuments(), repo.observeQrs(),
        combine(repo.observeMessages(300), conversations.observeConversations()) { h, c -> h to c },
    ) { s, wa, menus, qrs, (history, chats) ->
        MessagingUiState(false, s.messaging, s.businessName, wa, menus, qrs, history, chats)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagingUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private fun say(text: String) = viewModelScope.launch { _messages.send(text) }

    // ---- settings ----
    fun setMenuAuto(on: Boolean) = updateCfg("Menu auto-reply ${if (on) "on" else "off"}") {
        it.copy(menuAutoReplyEnabled = on, menuEnabledAt = if (on) clock.now() else it.menuEnabledAt)
    }
    fun setQrAuto(on: Boolean) = updateCfg("Payment QR auto-send ${if (on) "on" else "off"}") {
        it.copy(paymentQrAutoSendEnabled = on, paymentQrEnabledAt = if (on) clock.now() else it.paymentQrEnabledAt)
    }
    fun setTrackingAuto(on: Boolean) = updateCfg("Tracking link auto-send ${if (on) "on" else "off"}") {
        it.copy(trackingLinkAutoSendEnabled = on, trackingEnabledAt = if (on) clock.now() else it.trackingEnabledAt)
    }

    fun saveTemplate(type: AutoMessageType, text: String) {
        if (text.isBlank()) { say("Template cannot be empty"); return }
        if (type == AutoMessageType.TRACKING_LINK_SENT && "{tracking_url}" !in text) { say("The tracking template must contain {tracking_url}"); return }
        updateCfg("Template saved") {
            when (type) {
                AutoMessageType.MENU_SENT -> it.copy(menuTemplate = text.trim())
                AutoMessageType.PAYMENT_QR_SENT -> it.copy(paymentQrTemplate = text.trim())
                AutoMessageType.TRACKING_LINK_SENT -> it.copy(trackingTemplate = text.trim())
            }
        }
    }

    fun resetTemplate(type: AutoMessageType) = saveTemplate(type, when (type) {
        AutoMessageType.MENU_SENT -> MessagingAutomationSettings.DEFAULT_MENU_TEMPLATE
        AutoMessageType.PAYMENT_QR_SENT -> MessagingAutomationSettings.DEFAULT_QR_TEMPLATE
        AutoMessageType.TRACKING_LINK_SENT -> MessagingAutomationSettings.DEFAULT_TRACKING_TEMPLATE
    })

    private fun updateCfg(done: String, t: (MessagingAutomationSettings) -> MessagingAutomationSettings) = viewModelScope.launch {
        settings.update { it.copy(messaging = t(it.messaging)) }
        audit.log(AuditCategory.SETTINGS, "Message automation: $done")
        _messages.send(done)
    }

    // ---- files ----
    private class Picked(val bytes: ByteArray, val mime: String, val name: String)

    private suspend fun read(uri: Uri, allowPdf: Boolean): Picked? = withContext(Dispatchers.IO) {
        val cr = app.contentResolver
        val mime = cr.getType(uri).orEmpty()
        val okTypes = buildList { add("image/jpeg"); add("image/png"); if (allowPdf) add("application/pdf") }
        if (mime !in okTypes) { _messages.send("Use a JPG or PNG image${if (allowPdf) " or a PDF" else ""}."); return@withContext null }
        val limit = if (mime == "application/pdf") MAX_PDF else MAX_IMAGE
        val name = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }.orEmpty()
        val bytes = cr.openInputStream(uri)?.use { input ->
            val buf = input.readNBytesCompat(limit + 1)
            if (buf.size > limit) { _messages.send("File is too large (max ${limit / 1_000_000} MB for WhatsApp)."); return@withContext null }
            buf
        } ?: run { _messages.send("Could not read the file."); return@withContext null }
        if (mime.startsWith("image/")) {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) { _messages.send("That file is not a readable image."); return@withContext null }
        }
        Picked(bytes, mime, name.substringBeforeLast('.'))
    }

    fun uploadMenu(uri: Uri, title: String) = viewModelScope.launch {
        val p = read(uri, allowPdf = true) ?: return@launch
        repo.addMenuDocument(title.ifBlank { p.name.ifBlank { "Menu" } }, p.mime, p.bytes, activate = true)
        audit.log(AuditCategory.MENU, "Menu file uploaded", p.mime)
        _messages.send("Menu uploaded and set as the active menu")
    }

    fun replaceMenu(id: Long, uri: Uri) = viewModelScope.launch {
        val p = read(uri, allowPdf = true) ?: return@launch
        repo.replaceMenuDocumentFile(id, p.mime, p.bytes)
        audit.log(AuditCategory.MENU, "Menu file replaced")
        _messages.send("Menu file replaced")
    }

    fun renameMenu(id: Long, title: String) = viewModelScope.launch { repo.renameMenuDocument(id, title); _messages.send("Saved") }
    fun activateMenu(id: Long) = viewModelScope.launch { repo.activateMenuDocument(id); _messages.send("Active menu changed") }
    fun deleteMenu(id: Long) = viewModelScope.launch {
        repo.deleteMenuDocument(id); audit.log(AuditCategory.MENU, "Menu file deleted"); _messages.send("Menu file deleted")
    }

    fun addQr(uri: Uri, label: String, upi: String, payee: String, notes: String, validUntil: String) = viewModelScope.launch {
        val until = parseDate(validUntil) ?: if (validUntil.isNotBlank()) { _messages.send("Valid-until date must look like 31-12-2026"); return@launch } else null
        val p = read(uri, allowPdf = false) ?: return@launch
        repo.addQr(label, upi, payee, notes, until, p.mime, p.bytes, activate = true)
        audit.log(AuditCategory.SETTINGS, "Payment QR added")
        _messages.send("Payment QR saved and set active")
    }

    fun updateQr(id: Long, label: String, upi: String, payee: String, notes: String, validUntil: String) = viewModelScope.launch {
        val until = parseDate(validUntil) ?: if (validUntil.isNotBlank()) { _messages.send("Valid-until date must look like 31-12-2026"); return@launch } else null
        repo.updateQrDetails(id, label, upi, payee, notes, until)
        audit.log(AuditCategory.SETTINGS, "Payment QR details updated")
        _messages.send("QR details updated")
    }

    fun replaceQr(id: Long, uri: Uri) = viewModelScope.launch {
        val p = read(uri, allowPdf = false) ?: return@launch
        repo.replaceQrImage(id, p.mime, p.bytes)
        audit.log(AuditCategory.SETTINGS, "Payment QR image replaced")
        _messages.send("QR image replaced")
    }

    fun activateQr(id: Long) = viewModelScope.launch { repo.activateQr(id); _messages.send("Active payment QR changed") }
    fun deactivateQr(id: Long) = viewModelScope.launch { repo.deactivateQr(id); _messages.send("QR deactivated — no QR will be sent until one is active") }
    fun deleteQr(id: Long) = viewModelScope.launch {
        repo.deleteQr(id); audit.log(AuditCategory.SETTINGS, "Payment QR deleted"); _messages.send("Payment QR deleted")
    }

    // ---- previews (decoded from private storage; never written to shared storage) ----
    suspend fun menuPreview(doc: MenuDocument): ImageBitmap? = withContext(Dispatchers.IO) {
        val bytes = repo.readMenuFile(doc) ?: return@withContext null
        if (doc.kind == MenuDocumentKind.PDF) renderPdfFirstPage(bytes) else decode(bytes)
    }

    suspend fun qrPreview(qr: PaymentQr): ImageBitmap? = withContext(Dispatchers.IO) { repo.readQrFile(qr)?.let(::decode) }

    private fun decode(bytes: ByteArray): ImageBitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1600 || bounds.outHeight / sample > 1600) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }

    private fun renderPdfFirstPage(bytes: ByteArray): ImageBitmap? {
        val tmp = File.createTempFile("menu-preview", ".pdf", app.cacheDir)
        return try {
            tmp.writeBytes(bytes)
            ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { r ->
                    if (r.pageCount == 0) return null
                    r.openPage(0).use { page ->
                        val w = 1000
                        val h = (w.toFloat() * page.height / page.width).toInt().coerceAtLeast(1)
                        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp.asImageBitmap()
                    }
                }
            }
        } catch (e: Exception) {
            null
        } finally {
            tmp.delete()
        }
    }

    // ---- history / manual sends ----
    fun retry(id: Long) = viewModelScope.launch { _messages.send(describe(automation.retry(id))) }
    fun retryAllFailed() = viewModelScope.launch {
        val failed = state.value.history.filter { it.status == AutoMessageStatus.FAILED || it.status == AutoMessageStatus.PENDING }
        var ok = 0
        failed.forEach { if ((automation.retry(it.id) as? AutomationOutcome.Done)?.message?.status == AutoMessageStatus.SENT) ok++ }
        _messages.send("Retried ${failed.size}: $ok sent")
    }
    fun sendMenuTo(conversationId: Long) = viewModelScope.launch { _messages.send(describe(automation.sendMenuManually(conversationId))) }

    companion object {
        const val MAX_IMAGE = 5_000_000
        const val MAX_PDF = 20_000_000
        private val dateFmt get() = SimpleDateFormat("dd-MM-yyyy", Locale.ROOT).apply { isLenient = false }

        fun parseDate(s: String): Long? {
            if (s.isBlank()) return null
            val d = runCatching { dateFmt.parse(s.trim()) }.getOrNull() ?: return null
            return Calendar.getInstance().apply { time = d; set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59) }.timeInMillis
        }

        fun formatDate(ms: Long?): String = ms?.let { dateFmt.format(Date(it)) }.orEmpty()

        fun describe(o: AutomationOutcome): String = when (o) {
            is AutomationOutcome.Skipped -> o.reason
            is AutomationOutcome.Done -> when (o.message.status) {
                AutoMessageStatus.SENT -> "${o.message.type.label}: accepted by WhatsApp"
                AutoMessageStatus.PENDING -> "No connection — will retry automatically: ${o.message.error}"
                else -> "Not sent: ${o.message.error}"
            }
        }
    }
}

private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    var total = 0
    while (total < max) {
        val n = read(buf, 0, minOf(buf.size, max - total))
        if (n < 0) break
        out.write(buf, 0, n); total += n
    }
    return out.toByteArray()
}

@Composable
fun MessagingAutomationScreen(onBack: () -> Unit, initialTab: MessagingTab = MessagingTab.SETTINGS, vm: MessagingAutomationViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    SkScreen(title = "Message automation", subtitle = "Menu · Payment QR · Porter tracking", onBack = onBack, messages = vm.messages) { padding ->
        LazyColumn(
            Modifier.padding(padding),
            contentPadding = PaddingValues(Spacing.screen),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            item { SegmentedTabs(MessagingTab.entries, tab, { it.label }, { tab = it }) }
            if (!state.loading && !state.whatsAppReady) {
                item {
                    InfoBanner(
                        "WhatsApp Cloud API is not set up (access token + phone number ID). Automations will record messages as FAILED " +
                            "with the reason until it is configured in Settings → API configuration. Nothing is reported as sent without Meta's confirmation.",
                        StatusTone.Warning,
                    )
                }
            }
            when (tab) {
                MessagingTab.SETTINGS -> settingsTab(state, vm)
                MessagingTab.MENU -> menuTab(state, vm)
                MessagingTab.QR -> qrTab(state, vm)
                MessagingTab.HISTORY -> historyTab(state, vm)
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.settingsTab(state: MessagingUiState, vm: MessagingAutomationViewModel) {
    val c = state.config
    item {
        SkCard {
            ToggleRow("Auto-send menu", c.menuAutoReplyEnabled, vm::setMenuAuto,
                subtitle = "When a customer asks for the menu (English, Hindi, Gujarati, Hinglish), send the active menu file to that chat.",
                icon = Icons.Default.MenuBook)
            ToggleRow("Auto-send payment QR", c.paymentQrAutoSendEnabled, vm::setQrAuto,
                subtitle = "Once per order, when the order is confirmed (customer confirmed + approved). Does not mark the order paid.",
                icon = Icons.Default.QrCode2)
            ToggleRow("Auto-send Porter tracking link", c.trackingLinkAutoSendEnabled, vm::setTrackingAuto,
                subtitle = "Once per booking, only after a successful booking with a real tracking link, to that order's customer.",
                icon = Icons.Default.Send)
        }
    }
    item {
        InfoBanner("Only orders confirmed and bookings made after you switch an automation on are messaged. Older orders are never back-filled.", StatusTone.Info)
    }
    item { SectionHeader("Message templates") }
    item { TemplateCard("Menu reply", AutoMessageType.MENU_SENT, c.menuTemplate, state, vm) }
    item { TemplateCard("Payment QR message", AutoMessageType.PAYMENT_QR_SENT, c.paymentQrTemplate, state, vm) }
    item { TemplateCard("Tracking link message", AutoMessageType.TRACKING_LINK_SENT, c.trackingTemplate, state, vm) }
}

@Composable
private fun TemplateCard(title: String, type: AutoMessageType, template: String, state: MessagingUiState, vm: MessagingAutomationViewModel) {
    var text by rememberSaveable(template) { mutableStateOf(template) }
    SkCard {
        Text(title, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(Spacing.xs))
        SkTextField(text, { text = it }, "Template", singleLine = false, minLines = 3,
            supporting = "Placeholders: " + MessagingAutomationSettings.PLACEHOLDERS.joinToString(" "))
        Text("Preview", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = Spacing.sm))
        val preview = MessageTemplates.render(text, MessageTemplates.values("Priya", state.businessName, "SK-0042", formatRupees(45_000), "https://porter.in/track/EXAMPLE"))
        Text(preview, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(Spacing.sm))
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            PrimaryButton("Save", { vm.saveTemplate(type, text) }, Modifier.weight(1f), enabled = text != template)
            SecondaryButton("Reset", { vm.resetTemplate(type) }, Modifier.weight(1f))
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.menuTab(state: MessagingUiState, vm: MessagingAutomationViewModel) {
    item { MenuUploadCard(vm) }
    item { SectionHeader("Menu files · ${state.menus.size}") }
    if (state.menus.isEmpty()) {
        item { EmptyState(Icons.Default.MenuBook, "No menu uploaded", "Upload a menu image or PDF. The active one is what customers receive.") }
    }
    items(state.menus, key = { "m${it.id}" }) { doc -> MenuDocCard(doc, vm) }
}

@Composable
private fun MenuUploadCard(vm: MessagingAutomationViewModel) {
    var title by rememberSaveable { mutableStateOf("") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.uploadMenu(it, title); title = "" } }
    SkCard {
        Text("Upload menu", style = MaterialTheme.typography.titleSmall)
        Text("JPG/PNG up to 5 MB or PDF up to 20 MB. Stored privately inside the app. The new file becomes the active menu.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        SkTextField(title, { title = it }, "Title (optional)")
        PrimaryButton("Choose image or PDF", { picker.launch(arrayOf("image/jpeg", "image/png", "application/pdf")) }, Modifier.fillMaxWidth(), icon = Icons.Default.Upload)
    }
}

@Composable
private fun MenuDocCard(doc: MenuDocument, vm: MessagingAutomationViewModel) {
    var preview by remember(doc.id, doc.fileName) { mutableStateOf<ImageBitmap?>(null) }
    var missing by remember(doc.id, doc.fileName) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var rename by remember { mutableStateOf(false) }
    LaunchedEffect(doc.id, doc.fileName) { preview = vm.menuPreview(doc); missing = preview == null }
    val replacer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { vm.replaceMenu(doc.id, it) } }
    SkCard {
        Row {
            Column(Modifier.weight(1f)) {
                Text(doc.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${doc.kind.name} · ${doc.sizeBytes / 1024} KB · updated ${MessagingAutomationViewModel.formatDate(doc.updatedAt)}",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            StatusPill(if (doc.active) "ACTIVE" else "Inactive", if (doc.active) StatusTone.Success else StatusTone.Neutral)
        }
        Spacer(Modifier.height(Spacing.sm))
        PreviewBox(preview, missing, if (doc.kind == MenuDocumentKind.PDF) "PDF · page 1 preview" else null)
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (!doc.active) SkChip("Set active", false) { vm.activateMenu(doc.id) }
            SkChip("Replace", false) { replacer.launch(arrayOf("image/jpeg", "image/png", "application/pdf")) }
            SkChip("Rename", false) { rename = true }
            SkChip("Delete", false) { confirmDelete = true }
        }
    }
    if (confirmDelete) {
        ConfirmDialog("Delete this menu file?", "\"${doc.title}\" will be removed from the app. " +
            if (doc.active) "It is the active menu: no menu will be sent until another is active." else "",
            "Delete", { vm.deleteMenu(doc.id); confirmDelete = false }, { confirmDelete = false }, destructive = true)
    }
    if (rename) {
        var t by remember { mutableStateOf(doc.title) }
        SkBottomSheet(onDismiss = { rename = false }, title = "Rename menu") {
            SkTextField(t, { t = it }, "Title")
            PrimaryButton("Save", { vm.renameMenu(doc.id, t); rename = false }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@Composable
private fun PreviewBox(bitmap: ImageBitmap?, missing: Boolean, caption: String?) {
    if (bitmap != null) {
        Image(bitmap, contentDescription = "Preview", contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp).clip(RoundedCornerShape(12.dp)).background(Color.White))
        caption?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } else if (missing) {
        InfoBanner("File not found in app storage. Replace it or delete this entry.", StatusTone.Danger, icon = Icons.Default.Image)
    } else {
        Text("Loading preview…", style = MaterialTheme.typography.bodySmall)
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.qrTab(state: MessagingUiState, vm: MessagingAutomationViewModel) {
    item { QrFormCard(null, vm) }
    item { SectionHeader("Payment QR codes · ${state.qrs.size}") }
    if (state.qrs.isEmpty()) {
        item { EmptyState(Icons.Default.QrCode2, "No payment QR", "Upload your UPI QR from the gallery. Without an active QR no payment message is sent.") }
    } else if (state.qrs.none { it.active }) {
        item { InfoBanner("No QR is active. Payment QR messages will fail (and alert you) until one is set active.", StatusTone.Warning) }
    }
    items(state.qrs, key = { "q${it.id}" }) { qr -> QrCard(qr, vm) }
}

@Composable
private fun QrFormCard(existing: PaymentQr?, vm: MessagingAutomationViewModel, onDone: () -> Unit = {}) {
    var label by rememberSaveable { mutableStateOf(existing?.label.orEmpty()) }
    var upi by rememberSaveable { mutableStateOf(existing?.upiId.orEmpty()) }
    var payee by rememberSaveable { mutableStateOf(existing?.payeeName.orEmpty()) }
    var notes by rememberSaveable { mutableStateOf(existing?.notes.orEmpty()) }
    var until by rememberSaveable { mutableStateOf(MessagingAutomationViewModel.formatDate(existing?.validUntil)) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let { vm.addQr(it, label, upi, payee, notes, until); label = ""; upi = ""; payee = ""; notes = ""; until = "" }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        if (existing == null) {
            Text("Add payment QR", style = MaterialTheme.typography.titleSmall)
            Text("Pick the QR image from your gallery (JPG/PNG). It is copied into the app's private storage and survives restarts.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SkTextField(label, { label = it }, "Label (e.g. Shop UPI)")
        SkTextField(upi, { upi = it }, "UPI ID (optional, for your reference)")
        SkTextField(payee, { payee = it }, "Payee name (optional)")
        SkTextField(notes, { notes = it }, "Notes (optional)")
        SkTextField(until, { until = it }, "Valid until (optional, dd-MM-yyyy)", supporting = "An expired QR is never sent.")
        if (existing == null) {
            PrimaryButton("Choose QR from gallery", { picker.launch("image/*") }, Modifier.fillMaxWidth(), icon = Icons.Default.Upload)
        } else {
            PrimaryButton("Save details", { vm.updateQr(existing.id, label, upi, payee, notes, until); onDone() }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun QrCard(qr: PaymentQr, vm: MessagingAutomationViewModel) {
    var preview by remember(qr.id, qr.fileName) { mutableStateOf<ImageBitmap?>(null) }
    var missing by remember(qr.id, qr.fileName) { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf(false) }
    LaunchedEffect(qr.id, qr.fileName) { preview = vm.qrPreview(qr); missing = preview == null }
    val replacer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { vm.replaceQr(qr.id, it) } }
    val expired = qr.isExpired(System.currentTimeMillis())
    SkCard {
        Row {
            Text(qr.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            StatusPill(
                when { expired -> "EXPIRED"; qr.active -> "ACTIVE"; else -> "Inactive" },
                when { expired -> StatusTone.Danger; qr.active -> StatusTone.Success; else -> StatusTone.Neutral },
            )
        }
        if (qr.upiId.isNotBlank()) KeyValueRow("UPI ID", qr.upiId)
        if (qr.payeeName.isNotBlank()) KeyValueRow("Payee", qr.payeeName)
        if (qr.validUntil != null) KeyValueRow("Valid until", MessagingAutomationViewModel.formatDate(qr.validUntil))
        if (qr.notes.isNotBlank()) KeyValueRow("Notes", qr.notes)
        Spacer(Modifier.height(Spacing.sm))
        PreviewBox(preview, missing, null)
        Spacer(Modifier.height(Spacing.sm))
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            if (!qr.active) SkChip("Set active", false) { vm.activateQr(qr.id) } else SkChip("Deactivate", false) { vm.deactivateQr(qr.id) }
            SkChip("Edit", false) { edit = true }
            SkChip("Replace", false) { replacer.launch("image/*") }
            SkChip("Delete", false) { confirmDelete = true }
        }
    }
    if (confirmDelete) {
        ConfirmDialog("Delete payment QR?", "\"${qr.label}\" will be permanently removed from the app." +
            if (qr.active) " It is active: payment messages will stop until another QR is active." else "",
            "Delete", { vm.deleteQr(qr.id); confirmDelete = false }, { confirmDelete = false }, destructive = true)
    }
    if (edit) {
        SkBottomSheet(onDismiss = { edit = false }, title = "Edit QR details") {
            QrFormCard(qr, vm) { edit = false }
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

private enum class HistoryFilter(val label: String) { ALL("All"), FAILED("Failed / pending"), SENT("Sent") }

private fun androidx.compose.foundation.lazy.LazyListScope.historyTab(state: MessagingUiState, vm: MessagingAutomationViewModel) {
    item { HistoryHeader(state, vm) }
}

@Composable
private fun HistoryHeader(state: MessagingUiState, vm: MessagingAutomationViewModel) {
    var filter by rememberSaveable { mutableStateOf(HistoryFilter.ALL) }
    var pickChat by remember { mutableStateOf(false) }
    val failedCount = state.history.count { it.status == AutoMessageStatus.FAILED || it.status == AutoMessageStatus.PENDING }
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton("Send menu to…", { pickChat = true }, Modifier.weight(1f), icon = Icons.Default.MenuBook)
            SecondaryButton("Retry failed ($failedCount)", vm::retryAllFailed, Modifier.weight(1f), enabled = failedCount > 0, icon = Icons.Default.Refresh)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            HistoryFilter.entries.forEach { f -> SkChip(f.label, filter == f) { filter = f } }
        }
        val list = state.history.filter {
            when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.FAILED -> it.status != AutoMessageStatus.SENT
                HistoryFilter.SENT -> it.status == AutoMessageStatus.SENT
            }
        }
        if (list.isEmpty()) EmptyState(Icons.Default.History, "No messages", "Automated WhatsApp messages and their delivery results appear here.")
        list.forEach { m -> HistoryCard(m, vm) }
    }
    if (pickChat) {
        SkBottomSheet(onDismiss = { pickChat = false }, title = "Send the active menu to") {
            val chats = state.chats.filter { com.sapnaskitchen.aiagent.core.validation.PhoneValidator.normalizeIndianMobile(it.customerPhone) != null }
            if (chats.isEmpty()) Text("No chats with a known WhatsApp number yet.", style = MaterialTheme.typography.bodyMedium)
            chats.take(50).forEach { c ->
                com.sapnaskitchen.aiagent.coreui.components.SettingsRow(c.customerName, subtitle = c.customerPhone, onClick = { vm.sendMenuTo(c.id); pickChat = false })
            }
            Spacer(Modifier.height(Spacing.xl))
        }
    }
}

@Composable
private fun HistoryCard(m: AutoMessage, vm: MessagingAutomationViewModel) {
    var expanded by remember { mutableStateOf(false) }
    SkCard(onClick = { expanded = !expanded }) {
        Row {
            Text(m.type.name, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
            StatusPill(m.status.name, when (m.status) {
                AutoMessageStatus.SENT, AutoMessageStatus.HANDED_OFF -> StatusTone.Success
                AutoMessageStatus.FAILED -> StatusTone.Danger
                AutoMessageStatus.PENDING, AutoMessageStatus.RETRYING, AutoMessageStatus.READY -> StatusTone.Warning
            })
        }
        Text("${m.customerName} · ${m.customerPhone}${m.orderNumber?.let { " · $it" }.orEmpty()}", style = MaterialTheme.typography.bodyMedium)
        Text(SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault()).format(Date(m.createdAt)) +
            " · retries ${m.retryCount}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        m.error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        if (expanded) {
            Spacer(Modifier.height(Spacing.xs))
            Text(m.content, style = MaterialTheme.typography.bodySmall)
            m.providerMessageId?.let { KeyValueRow("WhatsApp id", it.take(28) + if (it.length > 28) "…" else "") }
        }
        if (m.status != AutoMessageStatus.SENT) {
            Spacer(Modifier.height(Spacing.xs))
            SecondaryButton("Retry", { vm.retry(m.id) }, Modifier.fillMaxWidth(), icon = Icons.Default.Refresh)
        }
    }
}
