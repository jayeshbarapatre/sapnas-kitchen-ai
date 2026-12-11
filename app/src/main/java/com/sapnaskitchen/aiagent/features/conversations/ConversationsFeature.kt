package com.sapnaskitchen.aiagent.features.conversations

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Chat
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.app.navigation.Route
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.TextValidator
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.Message
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.components.SkCard as Card2
import com.sapnaskitchen.aiagent.features.orders.LoadState
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConversationsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val all: List<Conversation> = emptyList(),
    val visible: List<Conversation> = emptyList(),
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val repository: ConversationRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    private val query = MutableStateFlow("")
    val state = combine(repository.observeConversations(), query) { all, q ->
        val n = q.trim().lowercase()
        ConversationsUiState(false, q, all, all.filter { n.isEmpty() || it.customerName.lowercase().contains(n) || it.customerPhone.contains(n) })
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationsUiState())

    private val _opened = Channel<Long>(Channel.BUFFERED)
    val opened = _opened.receiveAsFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onQuery(q: String) { query.value = q }

    fun create(name: String, phone: String) = viewModelScope.launch {
        val normalized = PhoneValidator.normalizeIndianMobile(phone)
        when {
            TextValidator.required(name, "Name").error != null -> _messages.send("Enter the customer's name")
            normalized == null -> _messages.send("Enter a valid 10-digit mobile number")
            else -> {
                val id = repository.findOrCreate(normalized, name)
                audit.log(AuditCategory.CONVERSATION, "Customer thread opened", PhoneValidator.display(normalized))
                _opened.send(id)
            }
        }
    }
}

@Composable
fun ConversationsScreen(onOpen: (Long) -> Unit, vm: ConversationsViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showNew by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.opened.collect { showNew = false; onOpen(it) } }
    SkScreen(
        title = "Conversations",
        messages = vm.messages,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showNew = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Customer") })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            InfoBanner(
                "WhatsApp messages are not synced yet. Use threads to keep internal notes and open chats in WhatsApp.",
                StatusTone.Info, icon = Icons.Default.Chat,
            )
            Spacer(Modifier.size(Spacing.sm))
            if (state.all.isNotEmpty()) SkSearchField(state.query, vm::onQuery, "Search customers")
            when {
                state.loading -> LoadingState()
                state.all.isEmpty() -> EmptyState(
                    Icons.Default.Forum, "No conversations yet",
                    "Customer threads are created from orders or with the + Customer button. Automatic WhatsApp sync arrives in a later phase.",
                )
                state.visible.isEmpty() -> EmptyState(Icons.Default.SearchOff, "No match", "Try another name or number.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm), contentPadding = PaddingValues(top = Spacing.sm, bottom = 96.dp)) {
                    items(state.visible, key = { it.id }) { c -> ConversationRow(c) { onOpen(c.id) } }
                }
            }
        }
    }
    if (showNew) {
        var name by rememberSaveable { mutableStateOf("") }
        var phone by rememberSaveable { mutableStateOf("") }
        SkBottomSheet(onDismiss = { showNew = false }, title = "Open customer thread") {
            SkTextField(name, { name = it }, "Customer name")
            SkTextField(phone, { phone = it }, "Mobile number", keyboardType = KeyboardType.Phone)
            Spacer(Modifier.size(Spacing.md))
            PrimaryButton("Open thread", { vm.create(name, phone) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun ConversationRow(c: Conversation, onClick: () -> Unit) {
    SkCard(onClick = onClick, contentPadding = PaddingValues(Spacing.md)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer), contentAlignment = Alignment.Center) {
                Text(c.customerName.take(1).uppercase().ifBlank { "#" }, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Spacer(Modifier.width(Spacing.md))
            Column(Modifier.weight(1f)) {
                Text(c.customerName.ifBlank { PhoneValidator.display(c.customerPhone) }, style = MaterialTheme.typography.titleSmall)
                Text(c.lastMessagePreview.ifBlank { PhoneValidator.display(c.customerPhone) }, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            Text(formatRelative(c.lastMessageAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ------------------------------------------------------------------ Detail

data class ConversationDetailUi(val conversation: Conversation, val messages: List<Message>, val globalAi: AiStatus) {
    val aiWillReply: Boolean get() = globalAi == AiStatus.ACTIVE && conversation.aiEnabled
}

@HiltViewModel
class ConversationDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ConversationRepository,
    settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<Route.ConversationDetail>().conversationId

    val state = combine(repository.observeConversation(id), repository.observeMessages(id), settingsRepository.settings) { c, m, s ->
        if (c == null) LoadState.Missing else LoadState.Ready(ConversationDetailUi(c, m, s.aiStatus))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    init { viewModelScope.launch { repository.markRead(id) } }

    fun addNote(text: String) = viewModelScope.launch { if (text.isNotBlank()) repository.addNote(id, text) }

    fun setChatAi(enabled: Boolean) = viewModelScope.launch {
        repository.setAiEnabled(id, enabled)
        audit.log(AuditCategory.CONVERSATION, "AI ${if (enabled) "allowed" else "disabled"} for a chat")
    }
}

@Composable
fun ConversationDetailScreen(onBack: () -> Unit, vm: ConversationDetailViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var draft by rememberSaveable { mutableStateOf("") }
    val ready = (state as? LoadState.Ready<ConversationDetailUi>)?.value
    val listState = rememberLazyListState()
    LaunchedEffect(ready?.messages?.size) { ready?.messages?.size?.takeIf { it > 0 }?.let { listState.animateScrollToItem(it - 1) } }
    SkScreen(
        title = ready?.conversation?.customerName?.ifBlank { null } ?: "Conversation",
        subtitle = ready?.conversation?.customerPhone?.let(PhoneValidator::display),
        onBack = onBack,
        actions = {
            if (ready != null) {
                IconButton(onClick = { ExternalApps.openWhatsAppChat(context, ready.conversation.customerPhone) }) {
                    Icon(Icons.Default.OpenInNew, "Open in WhatsApp")
                }
            }
        },
        bottomBar = {
            if (ready != null) {
                Surface(tonalElevation = 3.dp) {
                    Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Spacing.md), verticalAlignment = Alignment.CenterVertically) {
                        SkTextField(draft, { draft = it }, "Internal note (not sent)", modifier = Modifier.weight(1f), singleLine = false)
                        Spacer(Modifier.width(Spacing.sm))
                        FilledIconButton(onClick = { vm.addNote(draft); draft = "" }, enabled = draft.isNotBlank()) {
                            Icon(Icons.AutoMirrored.Filled.Send, "Save note")
                        }
                    }
                }
            }
        },
    ) { padding ->
        when (val s = state) {
            LoadState.Loading -> LoadingState(Modifier.padding(padding))
            LoadState.Missing -> EmptyState(Icons.Default.SearchOff, "Conversation not found", "It may have been removed.", Modifier.padding(padding))
            is LoadState.Ready -> LazyColumn(
                Modifier.fillMaxSize().padding(padding),
                state = listState,
                contentPadding = PaddingValues(Spacing.screen),
                verticalArrangement = Arrangement.spacedBy(Spacing.sm),
            ) {
                item {
                    Card2(contentPadding = PaddingValues(Spacing.sm)) {
                        ToggleRow(
                            "AI for this chat", s.value.conversation.aiEnabled, vm::setChatAi,
                            subtitle = when {
                                s.value.globalAi == AiStatus.PAUSED -> "Global AI is PAUSED — overrides this switch. AI will not reply."
                                s.value.aiWillReply -> "AI may reply here (reply engine arrives in a later phase)."
                                else -> "AI will not reply in this chat."
                            },
                        )
                    }
                }
                item {
                    InfoBanner(
                        "Notes stay on this phone. Tap the open icon to message the customer in WhatsApp yourself.",
                        StatusTone.Info,
                    )
                }
                if (s.value.messages.isEmpty()) {
                    item { EmptyState(Icons.Default.Chat, "No notes yet", "Add an internal note below, e.g. delivery instructions or preferences.") }
                }
                items(s.value.messages, key = { it.id }) { MessageBubble(it) }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: Message) {
    val outgoing = m.direction != MessageDirection.INCOMING
    val bg = when (m.direction) {
        MessageDirection.NOTE -> MaterialTheme.colorScheme.tertiaryContainer
        MessageDirection.OUTGOING -> MaterialTheme.colorScheme.primaryContainer
        MessageDirection.INCOMING -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = Spacing.md, vertical = Spacing.sm),
        ) {
            if (m.direction == MessageDirection.NOTE) {
                Text("Internal note", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Text(m.body, style = MaterialTheme.typography.bodyMedium)
            Text(formatRelative(m.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
