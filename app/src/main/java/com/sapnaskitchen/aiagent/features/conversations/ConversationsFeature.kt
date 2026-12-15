package com.sapnaskitchen.aiagent.features.conversations

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.sapnaskitchen.aiagent.app.navigation.Route
import com.sapnaskitchen.aiagent.automation.AgentOutcome
import com.sapnaskitchen.aiagent.automation.ChatActions
import com.sapnaskitchen.aiagent.automation.InboxResult
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.core.validation.PhoneValidator
import com.sapnaskitchen.aiagent.core.validation.TextValidator
import com.sapnaskitchen.aiagent.coreui.components.Avatar
import com.sapnaskitchen.aiagent.coreui.components.Divider
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.icons.SkIcons
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.Conversation
import com.sapnaskitchen.aiagent.domain.model.Message
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageDirection
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.ConversationRepository
import com.sapnaskitchen.aiagent.domain.repository.SettingsRepository
import com.sapnaskitchen.aiagent.domain.usecase.OwnerControlRules
import com.sapnaskitchen.aiagent.features.orders.LoadState
import com.sapnaskitchen.aiagent.integrations.ExternalApps
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject
import com.sapnaskitchen.aiagent.coreui.components.SkCard as Card2

enum class InboxFilter(val label: String, val matches: (Conversation) -> Boolean) {
    ALL("All", { true }),
    NEEDS_REPLY("Needs Reply", { it.unreadCount > 0 || it.manualTakeover }),
    AI_HANDLING("AI Active", { it.aiEnabled && !it.manualTakeover }),
}

data class ConversationsUiState(
    val loading: Boolean = true,
    val query: String = "",
    val filter: InboxFilter = InboxFilter.ALL,
    val all: List<Conversation> = emptyList(),
    val visible: List<Conversation> = emptyList(),
    val counts: Map<InboxFilter, Int> = emptyMap(),
)

@HiltViewModel
class ConversationsViewModel @Inject constructor(
    private val repository: ConversationRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val filter = MutableStateFlow(InboxFilter.ALL)
    val state = combine(repository.observeConversations(), query, filter) { all, q, f ->
        val n = q.trim().lowercase()
        val visible = all.filter { f.matches(it) }.filter {
            n.isEmpty() || it.customerName.lowercase().contains(n) || it.customerPhone.contains(n)
        }
        val counts = InboxFilter.entries.associateWith { ef -> all.count { ef.matches(it) } }
        ConversationsUiState(false, q, f, all, visible, counts)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ConversationsUiState())

    private val _opened = Channel<Long>(Channel.BUFFERED)
    val opened = _opened.receiveAsFlow()
    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onQuery(q: String) { query.value = q }
    fun onFilter(f: InboxFilter) { filter.value = f }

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
        title = "Inbox",
        subtitle = if (state.loading) null else "${state.all.size} chats · ${state.all.count { it.unreadCount > 0 }} unread",
        messages = vm.messages,
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { showNew = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Customer") },
                shape = RoundedCornerShape(Radius.control),
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            if (state.all.isNotEmpty()) {
                SkSearchField(state.query, vm::onQuery, "Search customers")
                Spacer(Modifier.height(Spacing.sm))
                FilterChipRow(
                    InboxFilter.entries,
                    state.filter,
                    { f ->
                        val c = state.counts[f] ?: 0
                        if (c > 0 && f != InboxFilter.ALL) "${f.label} ($c)" else f.label
                    },
                    vm::onFilter,
                )
            }
            when {
                state.loading -> LoadingState()
                state.all.isEmpty() -> EmptyState(
                    SkIcons.Inbox, "No conversations yet",
                    "Turn on WhatsApp capture in Settings → WhatsApp & Auto-Replies, or tap + Customer to start a chat.",
                )
                state.visible.isEmpty() -> EmptyState(Icons.Default.SearchOff, "No match", "Try another name, number, or filter.")
                else -> LazyColumn(contentPadding = PaddingValues(top = Spacing.sm, bottom = 112.dp)) {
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
    val name = c.customerName.ifBlank { PhoneValidator.display(c.customerPhone) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.tile))
            .clickable(onClick = onClick).padding(vertical = Spacing.md, horizontal = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            Avatar(name, 52.dp)
            if (c.aiEnabled && !c.manualTakeover) {
                Box(Modifier.align(Alignment.BottomEnd).size(20.dp).clip(CircleShape).background(MaterialTheme.colorScheme.background).padding(2.dp)
                    .clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Icon(SkIcons.Sparkle, "AI allowed", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(10.dp))
                }
            }
        }
        Spacer(Modifier.width(Spacing.md))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                Text(formatRelative(c.lastMessageAt), style = MaterialTheme.typography.labelSmall,
                    color = if (c.unreadCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.lastMessagePreview.ifBlank { PhoneValidator.display(c.customerPhone) }, style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                if (c.manualTakeover) StatusPill("Your Turn", StatusTone.Warning)
                else if (c.unreadCount > 0) Box(Modifier.size(22.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary), contentAlignment = Alignment.Center) {
                    Text("${c.unreadCount}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onPrimary)
                }
            }
        }
    }
    Divider(Modifier.padding(start = 68.dp))
}

// ------------------------------------------------------------------ Detail

enum class Composer(val label: String) { REPLY("Reply"), CUSTOMER("Customer said"), NOTE("Note") }

data class ConversationDetailUi(val conversation: Conversation, val messages: List<Message>, val globalAi: AiStatus, val now: Long) {
    val aiWillReply: Boolean get() = globalAi == AiStatus.ACTIVE && conversation.aiEnabled && !conversation.manualTakeover
    val phoneKnown: Boolean get() = PhoneValidator.normalizeIndianMobile(conversation.customerPhone) != null
}

@HiltViewModel
class ConversationDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ConversationRepository,
    settingsRepository: SettingsRepository,
    private val audit: AuditRepository,
    private val actions: ChatActions,
    private val clock: Clock,
) : ViewModel() {
    private val id = savedStateHandle.toRoute<Route.ConversationDetail>().conversationId

    val state = combine(repository.observeConversation(id), repository.observeMessages(id), settingsRepository.settings) { c, m, s ->
        if (c == null) LoadState.Missing else LoadState.Ready(ConversationDetailUi(c, m, s.aiStatus, clock.now()))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LoadState.Loading)

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()
    private val _handoff = Channel<Pair<Long, String>>(Channel.BUFFERED)
    val handoff = _handoff.receiveAsFlow()

    init { viewModelScope.launch { repository.markRead(id) } }

    fun submit(mode: Composer, text: String) = viewModelScope.launch {
        if (text.isBlank()) return@launch
        when (mode) {
            Composer.NOTE -> repository.addNote(id, text)
            Composer.REPLY -> actions.ownerReply(id, text)?.let { _handoff.send(it to text.trim()) }
            Composer.CUSTOMER -> _messages.send(when (val r = actions.addCustomerMessage(id, text)) {
                is InboxResult.Stored -> when (val a = r.agent) {
                    is AgentOutcome.Drafted -> "Saved. AI drafted a reply — review it before sending."
                    is AgentOutcome.Skipped -> "Saved. AI did not reply: ${a.reason}."
                    is AgentOutcome.Failed -> "Saved. AI failed: ${a.reason}"
                }
                else -> "Saved."
            })
        }
    }

    fun say(text: String) = viewModelScope.launch { _messages.send(text) }
    fun ownerTyping() = viewModelScope.launch { actions.ownerTyping(id) }
    fun handedOff(messageId: Long) = viewModelScope.launch { actions.markHandedOff(messageId) }
    fun discard(messageId: Long) = viewModelScope.launch { actions.discard(messageId) }
    fun takeOver() = viewModelScope.launch { actions.takeOver(id) }
    fun resumeAi() = viewModelScope.launch { actions.resumeAi(id) }
    fun assignAgent(name: String) = viewModelScope.launch { actions.assignToAgent(id, name) }
    fun resolve() = viewModelScope.launch { actions.resolveTakeover(id) }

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
    var mode by rememberSaveable { mutableStateOf(Composer.REPLY) }
    var assignDialog by rememberSaveable { mutableStateOf(false) }
    var agentName by rememberSaveable { mutableStateOf("") }
    val ready = (state as? LoadState.Ready<ConversationDetailUi>)?.value
    val listState = rememberLazyListState()
    LaunchedEffect(ready?.messages?.size) { ready?.messages?.size?.takeIf { it > 0 }?.let { listState.animateScrollToItem(it + 1) } }
    fun handOff(messageId: Long, text: String) {
        val phone = ready?.conversation?.customerPhone ?: return
        if (ExternalApps.openWhatsAppChat(context, phone, text)) vm.handedOff(messageId)
        else vm.say("WhatsApp could not be opened on this phone. The draft is kept — nothing was sent.")
    }
    LaunchedEffect(Unit) { vm.handoff.collect { (mid, text) -> handOff(mid, text) } }
    SkScreen(
        title = ready?.conversation?.customerName?.ifBlank { null } ?: "Conversation",
        subtitle = ready?.conversation?.let { if (ready.phoneKnown) PhoneValidator.display(it.customerPhone) else "Number not known" },
        onBack = onBack,
        messages = vm.messages,
        actions = {
            if (ready != null && ready.phoneKnown) {
                IconButton(onClick = { ExternalApps.openWhatsAppChat(context, ready.conversation.customerPhone) }) {
                    Icon(Icons.Default.OpenInNew, "Open in WhatsApp")
                }
            }
        },
        bottomBar = {
            if (ready != null) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(horizontal = Spacing.md, vertical = Spacing.sm)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            Composer.entries.forEach { c -> FilterChip(selected = mode == c, onClick = { mode = c }, label = { Text(c.label) }) }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val hint = when (mode) {
                                Composer.REPLY -> if (ready.phoneKnown) "Your reply (opens WhatsApp to send)" else "Reply (number unknown — copy manually)"
                                Composer.CUSTOMER -> "Paste what the customer wrote"
                                Composer.NOTE -> "Internal note (not sent)"
                            }
                            SkTextField(draft, { if (mode == Composer.REPLY && draft.isEmpty() && it.isNotEmpty()) vm.ownerTyping(); draft = it },
                                hint, modifier = Modifier.weight(1f), singleLine = false)
                            Spacer(Modifier.width(Spacing.sm))
                            FilledIconButton(onClick = { vm.submit(mode, draft); draft = "" }, enabled = draft.isNotBlank()) {
                                Icon(Icons.AutoMirrored.Filled.Send, "Save ${mode.label}")
                            }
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
                val c = s.value.conversation
                item {
                    Card2(contentPadding = PaddingValues(Spacing.sm)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.sm, vertical = Spacing.xs), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("State: ${c.workflowState.label}", style = MaterialTheme.typography.labelLarge)
                            c.assignedAgentName?.let { Text("Agent: $it", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary) }
                        }
                        if (c.takeoverReason.isNotBlank()) {
                            Text("Takeover reason: ${c.takeoverReason}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(horizontal = Spacing.sm))
                        }
                        ToggleRow(
                            "AI for this chat", c.aiEnabled, vm::setChatAi,
                            subtitle = when {
                                s.value.globalAi == AiStatus.PAUSED -> "Global AI is PAUSED — overrides this switch. AI will not reply."
                                c.manualTakeover -> "You have taken over. AI stays silent until you resume it."
                                s.value.aiWillReply -> "AI drafts replies for your review. Nothing is sent automatically."
                                else -> "AI will not reply in this chat."
                            },
                        )
                        Row(Modifier.padding(horizontal = Spacing.sm), horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            if (c.manualTakeover) {
                                SecondaryButton("Resume AI", { vm.resumeAi() })
                                SecondaryButton("Resolve", { vm.resolve() })
                            } else {
                                SecondaryButton("Take over chat", { vm.takeOver() })
                            }
                            SecondaryButton("Assign", { assignDialog = true })
                        }
                    }
                    if (assignDialog) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { assignDialog = false },
                            title = { Text("Assign conversation") },
                            text = { SkTextField(agentName, { agentName = it }, "Agent name") },
                            confirmButton = {
                                TextButton(enabled = agentName.isNotBlank(), onClick = {
                                    vm.assignAgent(agentName)
                                    assignDialog = false
                                }) { Text("Assign") }
                            },
                            dismissButton = { TextButton(onClick = { assignDialog = false }) { Text("Cancel") } },
                        )
                    }
                }
                if (c.lockHeldBy(s.value.now) != SendLockHolder.NONE) item {
                    InfoBanner(if (c.lockHeldBy(s.value.now) == SendLockHolder.OWNER) "You are replying — AI is holding off." else "AI is preparing a draft…", StatusTone.Info)
                }
                if (!s.value.phoneKnown) item {
                    InfoBanner("This chat came from a saved contact name, so the number is unknown. AI will not create orders here.", StatusTone.Warning)
                }
                if (s.value.messages.isEmpty()) {
                    item { EmptyState(Icons.Default.Chat, "No messages yet", "Captured WhatsApp messages appear here. You can also paste what the customer wrote.") }
                }
                items(s.value.messages, key = { it.id }) { m ->
                    MessageBubble(m, onSend = { handOff(m.id, m.body) }.takeIf { s.value.phoneKnown }, onDiscard = { vm.discard(m.id) })
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(m: Message, onSend: (() -> Unit)?, onDiscard: () -> Unit) {
    val outgoing = m.direction != MessageDirection.INCOMING
    val bg = when {
        m.direction == MessageDirection.NOTE -> MaterialTheme.colorScheme.tertiaryContainer
        m.outgoingState == OutgoingState.DISCARDED -> MaterialTheme.colorScheme.surfaceContainer
        m.author == MessageAuthor.AI -> MaterialTheme.colorScheme.secondaryContainer
        m.direction == MessageDirection.OUTGOING -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start) {
        Column(
            Modifier.widthIn(max = 300.dp).clip(RoundedCornerShape(18.dp)).background(bg).padding(horizontal = Spacing.md, vertical = Spacing.sm),
        ) {
            val label = when {
                m.direction == MessageDirection.NOTE -> "Internal note"
                m.direction == MessageDirection.OUTGOING -> "${m.author.label} · ${m.outgoingState.label}"
                m.source != MessageSource.APP -> m.source.label
                else -> null
            }
            if (label != null) Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(m.body, style = MaterialTheme.typography.bodyMedium)
            Text(formatRelative(m.createdAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (m.direction == MessageDirection.OUTGOING && m.outgoingState == OutgoingState.DRAFT) {
                Spacer(Modifier.height(Spacing.xs))
                Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm), verticalAlignment = Alignment.CenterVertically) {
                    if (onSend != null) PrimaryButton("Send on WhatsApp", onSend, Modifier.weight(1f))
                    TextButton(onClick = onDiscard) { Text("Discard") }
                }
            }
        }
    }
}
