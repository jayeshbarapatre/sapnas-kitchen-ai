package com.sapnaskitchen.aiagent.features.menu

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRelative
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.paiseToInput
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.RoundIconButton
import com.sapnaskitchen.aiagent.coreui.components.SecondaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Radius
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.AuditEntry
import com.sapnaskitchen.aiagent.domain.model.MenuAddon
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.MenuVariant
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import com.sapnaskitchen.aiagent.integrations.backend.BackendSyncEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

private const val ALL = "All"

data class MenuUiState(
    val loading: Boolean = true,
    val query: String = "",
    val category: String = ALL,
    val categories: List<String> = listOf(ALL),
    val items: List<MenuItem> = emptyList(),
    val total: Int = 0,
    val history: List<AuditEntry> = emptyList(),
)

/** Validates the editor; returns null and an error list, or the item. */
object MenuItemValidator {
    fun build(
        id: Long,
        name: String,
        description: String,
        category: String,
        price: String,
        prep: String,
        veg: Boolean,
        available: Boolean,
        photoUri: String = "",
        variants: List<MenuVariant> = emptyList(),
        addons: List<MenuAddon> = emptyList(),
        availableUntil: Long? = null,
    ): Pair<MenuItem?, List<String>> {
        val errors = buildList {
            if (name.isBlank()) add("Name is required")
            if (category.isBlank()) add("Category is required")
            if (parseRupeesToPaise(price)?.takeIf { it > 0 } == null) add("Enter a price greater than ₹0")
            if (prep.toIntOrNull()?.takeIf { it in 1..600 } == null) add("Prep time must be 1–600 minutes")
        }
        if (errors.isNotEmpty()) return null to errors
        return MenuItem(
            id = id,
            name = name.trim(),
            description = description.trim(),
            category = category.trim(),
            pricePaise = parseRupeesToPaise(price)!!,
            isVeg = veg,
            isAvailable = available,
            prepTimeMinutes = prep.toInt(),
            photoUri = photoUri,
            variants = variants,
            addons = addons,
            availableUntil = availableUntil,
        ) to emptyList()
    }
}

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val repository: MenuRepository,
    private val audit: AuditRepository,
    private val syncEngine: BackendSyncEngine,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val category = MutableStateFlow(ALL)

    val state = combine(repository.observeMenu(), audit.observeRecent(100), query, category) { all, audits, q, c ->
        val cats = listOf(ALL) + all.map { it.category }.distinct().sorted()
        val cat = if (c in cats) c else ALL
        val n = q.trim().lowercase()
        MenuUiState(
            loading = false,
            query = q,
            category = cat,
            categories = cats,
            items = all.filter { (cat == ALL || it.category == cat) && (n.isEmpty() || it.name.lowercase().contains(n) || it.description.lowercase().contains(n)) },
            total = all.size,
            history = audits.filter { it.category == AuditCategory.MENU },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MenuUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onQuery(q: String) { query.value = q }
    fun onCategory(c: String) { category.value = c }

    fun save(item: MenuItem, onDone: () -> Unit) = viewModelScope.launch {
        val savedId = repository.upsert(item)
        val saved = item.copy(id = savedId)
        val detail = "${saved.name} · ${formatRupees(saved.pricePaise)}${if (saved.variants.isNotEmpty()) " (${saved.variants.size} sizes)" else ""}"
        audit.log(AuditCategory.MENU, if (item.id == 0L) "Menu item added" else "Menu item updated", detail)
        val cloudOk = syncEngine.pushMenuItemIfConfigured(saved)
        _messages.send(if (cloudOk) "Saved ${saved.name} & synced to WhatsApp AI" else "Saved ${saved.name}")
        onDone()
    }

    fun toggle(item: MenuItem) = viewModelScope.launch {
        val next = !item.isAvailable
        repository.setAvailability(item.id, next)
        audit.log(AuditCategory.MENU, if (next) "Marked available" else "Marked unavailable", item.name)
        syncEngine.pushMenuItemIfConfigured(item.copy(isAvailable = next))
    }

    /** Never-ordered dishes are deleted; dishes used in orders are archived so order history stays intact. */
    fun delete(item: MenuItem) = viewModelScope.launch {
        when (repository.deleteOrArchive(item.id)) {
            com.sapnaskitchen.aiagent.domain.repository.MenuRemoval.DELETED -> {
                audit.log(AuditCategory.MENU, "Menu item deleted", item.name)
                syncEngine.pushMenuItemIfConfigured(item.copy(isArchived = true, isAvailable = false))
                _messages.send("Deleted ${item.name}")
            }
            com.sapnaskitchen.aiagent.domain.repository.MenuRemoval.ARCHIVED -> {
                audit.log(AuditCategory.MENU, "Menu item archived (used in orders)", item.name)
                syncEngine.pushMenuItemIfConfigured(item.copy(isArchived = true, isAvailable = false))
                _messages.send("${item.name} is used in past orders, so it was archived instead of deleted")
            }
            com.sapnaskitchen.aiagent.domain.repository.MenuRemoval.NOT_FOUND -> _messages.send("Dish not found")
        }
    }

    fun restore(item: MenuItem) = viewModelScope.launch {
        repository.setArchived(item.id, false)
        audit.log(AuditCategory.MENU, "Menu item restored from archive", item.name)
        _messages.send("Restored ${item.name} (marked unavailable — switch it on when ready)")
    }
}

@Composable
fun MenuScreen(onBack: () -> Unit, vm: MenuViewModel = hiltViewModel()) {
    val state by vm.state.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<MenuItem?>(null) }
    var creating by rememberSaveable { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<MenuItem?>(null) }
    var showHistory by rememberSaveable { mutableStateOf(false) }
    SkScreen(
        title = "Menu",
        subtitle = if (state.total == 1) "1 dish" else "${state.total} dishes",
        onBack = onBack,
        messages = vm.messages,
        actions = {
            RoundIconButton(Icons.Default.History, "Price & menu history", onClick = { showHistory = true })
            Spacer(Modifier.width(Spacing.sm))
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Default.Add, null) }, text = { Text("Add dish") })
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = Spacing.screen)) {
            if (state.total > 0) {
                SkSearchField(state.query, vm::onQuery, "Search dishes")
                FilterChipRow(state.categories, state.category, { it }, vm::onCategory)
            }
            when {
                state.loading -> LoadingState()
                state.total == 0 -> EmptyState(Icons.Default.RestaurantMenu, "Your menu is empty",
                    "Add the dishes you sell, with prices and prep times. They are used when creating orders.",
                    actionLabel = "Add first dish", onAction = { creating = true })
                state.items.isEmpty() -> EmptyState(Icons.Default.SearchOff, "No dishes match", "Try another search or category.")
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(Spacing.sm), contentPadding = PaddingValues(top = Spacing.sm, bottom = 96.dp)) {
                    items(state.items, key = { it.id }) { item ->
                        SkCard(onClick = { editing = item }, contentPadding = PaddingValues(Spacing.md)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                DishPhotoOrIcon(item)
                                Spacer(Modifier.padding(start = Spacing.md))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        StatusPill(if (item.isVeg) "Veg" else "Non-veg", if (item.isVeg) StatusTone.Success else StatusTone.Danger)
                                        if (item.availableUntil != null) StatusPill("Temporary", StatusTone.Warning)
                                        if (item.isArchived) StatusPill("Archived", StatusTone.Neutral)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    val priceDisplay = if (item.variants.isNotEmpty()) {
                                        item.variants.joinToString(" / ") { "${it.name} ${formatRupees(it.pricePaise)}" }
                                    } else {
                                        formatRupees(item.pricePaise)
                                    }
                                    Text("$priceDisplay · ${item.prepTimeMinutes} min · ${item.category}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (item.addons.isNotEmpty()) {
                                        Text("Add-ons: ${item.addons.joinToString(", ") { "${it.name} (+${formatRupees(it.pricePaise)})" }}",
                                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                    if (item.description.isNotBlank()) {
                                        Text(item.description, style = MaterialTheme.typography.bodySmall, maxLines = 2)
                                    }
                                }
                                if (item.isArchived) {
                                    androidx.compose.material3.TextButton(onClick = { vm.restore(item) }) { Text("Restore") }
                                } else {
                                    Switch(checked = item.isAvailable, onCheckedChange = { vm.toggle(item) })
                                    IconButton(onClick = { deleting = item }) { Icon(Icons.Default.Delete, "Remove ${item.name}", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if (creating || editing != null) {
        MenuEditorSheet(editing, onDismiss = { creating = false; editing = null }) { item ->
            vm.save(item) { creating = false; editing = null }
        }
    }
    deleting?.let { item ->
        ConfirmDialog("Remove ${item.name}?",
            "If this dish was never ordered it is deleted. If past orders include it, it is archived instead: hidden from new " +
                "orders, while old orders keep their original name and price.", "Remove",
            { vm.delete(item) }, { deleting = null }, destructive = true)
    }
    if (showHistory) {
        SkBottomSheet(onDismiss = { showHistory = false }, title = "Price & menu history") {
            if (state.history.isEmpty()) {
                EmptyState(Icons.Default.History, "No menu changes yet", "Every new dish, price update, and availability toggle is recorded here.")
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                    state.history.take(30).forEach { entry ->
                        SkCard(contentPadding = PaddingValues(Spacing.md)) {
                            Text(entry.action, style = MaterialTheme.typography.titleSmall)
                            Text(entry.details, style = MaterialTheme.typography.bodySmall)
                            Text(formatRelative(entry.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DishPhotoOrIcon(item: MenuItem) {
    val context = LocalContext.current
    val bmp by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null, item.photoUri) {
        value = if (item.photoUri.isBlank()) null else withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(Uri.parse(item.photoUri))?.use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull()
        }
    }
    if (bmp != null) {
        Image(
            bitmap = bmp!!,
            contentDescription = item.name,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(Radius.control)),
        )
    } else {
        com.sapnaskitchen.aiagent.coreui.components.DishThumb(dishIcon(item.name, item.category), size = 64.dp)
    }
}

@Composable
private fun MenuEditorSheet(existing: MenuItem?, onDismiss: () -> Unit, onSave: (MenuItem) -> Unit) {
    val context = LocalContext.current
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(existing?.description.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(existing?.category.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(existing?.pricePaise?.let(::paiseToInput).orEmpty()) }
    var prep by rememberSaveable { mutableStateOf(existing?.prepTimeMinutes?.toString() ?: "30") }
    var veg by rememberSaveable { mutableStateOf(existing?.isVeg ?: false) }
    var available by rememberSaveable { mutableStateOf(existing?.isAvailable ?: true) }
    var photoUri by rememberSaveable { mutableStateOf(existing?.photoUri.orEmpty()) }
    var tempMode by rememberSaveable { mutableStateOf(if (existing?.availableUntil != null) "4H" else "ALWAYS") }
    var variants by remember { mutableStateOf(existing?.variants.orEmpty()) }
    var newVariantName by rememberSaveable { mutableStateOf("") }
    var newVariantPrice by rememberSaveable { mutableStateOf("") }
    var addons by remember { mutableStateOf(existing?.addons.orEmpty()) }
    var newAddonName by rememberSaveable { mutableStateOf("") }
    var newAddonPrice by rememberSaveable { mutableStateOf("") }
    var errors by remember { mutableStateOf(emptyList<String>()) }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            photoUri = uri.toString()
        }
    }

    SkBottomSheet(onDismiss = onDismiss, title = if (existing == null) "Add dish" else "Edit dish") {
        if (errors.isNotEmpty()) { InfoBanner(errors.joinToString("\n"), StatusTone.Danger); Spacer(Modifier.height(Spacing.sm)) }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SecondaryButton(
                text = if (photoUri.isBlank()) "Upload food photo" else "Change photo",
                onClick = { photoPicker.launch(arrayOf("image/*")) },
                icon = Icons.Default.AddAPhoto,
                modifier = Modifier.weight(1f),
            )
            if (photoUri.isNotBlank()) {
                TextButton(onClick = { photoUri = "" }) { Text("Remove") }
            }
        }
        Spacer(Modifier.height(Spacing.xs))

        SkTextField(name, { name = it }, "Dish name")
        SkTextField(category, { category = it }, "Category", supporting = "e.g. Chicken, Starters, Curries, Biryani")
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            listOf("Chicken", "Starters", "Curries", "Biryani", "Veg", "Combos").forEach { cat ->
                FilterChip(selected = category.equals(cat, ignoreCase = true), onClick = { category = cat }, label = { Text(cat) })
            }
        }
        SkTextField(description, { description = it }, "Description", singleLine = false, minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkTextField(price, { price = it }, "Price", keyboardType = KeyboardType.Decimal, prefix = "₹", modifier = Modifier.weight(1f))
            SkTextField(prep, { prep = it.filter(Char::isDigit) }, "Prep time", keyboardType = KeyboardType.Number, suffix = "min", modifier = Modifier.weight(1f))
        }
        ToggleRow("Vegetarian", veg, { veg = it })
        ToggleRow("Available to order", available, { available = it })

        Spacer(Modifier.height(Spacing.xs))
        Text("Availability window", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            listOf("ALWAYS" to "Always", "4H" to "Next 4 hrs", "TODAY" to "Today only").forEach { (key, label) ->
                FilterChip(selected = tempMode == key, onClick = { tempMode = key }, label = { Text(label) })
            }
        }

        Spacer(Modifier.height(Spacing.sm))
        Text("Portion sizes / variants (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        variants.forEachIndexed { idx, v ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${v.name} — ${formatRupees(v.pricePaise)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = { variants = variants.filterIndexed { i, _ -> i != idx } }) {
                    Icon(Icons.Default.Close, "Remove variant", Modifier.size(18.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            SkTextField(newVariantName, { newVariantName = it }, "Size (e.g. Half)", modifier = Modifier.weight(1f))
            SkTextField(newVariantPrice, { newVariantPrice = it }, "₹ Price", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val vp = parseRupeesToPaise(newVariantPrice)
                if (newVariantName.isNotBlank() && vp != null && vp > 0) {
                    variants = variants + MenuVariant(newVariantName.trim(), vp)
                    newVariantName = ""; newVariantPrice = ""
                }
            }) { Text("Add") }
        }

        Spacer(Modifier.height(Spacing.sm))
        Text("Extra ingredients / add-ons (optional)", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
        addons.forEachIndexed { idx, a ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${a.name} — +${formatRupees(a.pricePaise)}", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                IconButton(onClick = { addons = addons.filterIndexed { i, _ -> i != idx } }) {
                    Icon(Icons.Default.Close, "Remove add-on", Modifier.size(18.dp))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.xs), verticalAlignment = Alignment.CenterVertically) {
            SkTextField(newAddonName, { newAddonName = it }, "Add-on (e.g. Gravy)", modifier = Modifier.weight(1f))
            SkTextField(newAddonPrice, { newAddonPrice = it }, "₹ Price", keyboardType = KeyboardType.Decimal, modifier = Modifier.weight(1f))
            TextButton(onClick = {
                val ap = parseRupeesToPaise(newAddonPrice)
                if (newAddonName.isNotBlank() && ap != null && ap >= 0) {
                    addons = addons + MenuAddon(newAddonName.trim(), ap)
                    newAddonName = ""; newAddonPrice = ""
                }
            }) { Text("Add") }
        }

        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save", {
            val now = System.currentTimeMillis()
            val until = when (tempMode) {
                "4H" -> now + 4L * 3_600_000L
                "TODAY" -> now + 12L * 3_600_000L
                else -> null
            }
            val (item, errs) = MenuItemValidator.build(
                id = existing?.id ?: 0,
                name = name,
                description = description,
                category = category,
                price = price,
                prep = prep,
                veg = veg,
                available = available,
                photoUri = photoUri,
                variants = variants,
                addons = addons,
                availableUntil = until,
            )
            errors = errs
            item?.copy(isArchived = existing?.isArchived ?: false)?.let(onSave)
        }, Modifier.fillMaxWidth())
    }
}


/** Image placeholder: picks a dish glyph from the item's own name/category. Display only; no data is changed. */
internal fun dishIcon(name: String, category: String): androidx.compose.ui.graphics.vector.ImageVector {
    val n = (name + " " + category).lowercase()
    val i = com.sapnaskitchen.aiagent.coreui.icons.SkIcons
    return when {
        "wing" in n -> i.Wings
        "thali" in n || "combo" in n -> i.Restaurant
        "rice" in n || "biryani" in n || "pulao" in n -> i.CookingPot
        "gym" in n || "breast" in n || "grill" in n || "protein" in n -> i.ChickenBreast
        "gravy" in n || "curry" in n || "masala" in n || "rassa" in n || "kolhapuri" in n -> i.CurryBowl
        "dry" in n || "fry" in n || "leg" in n || "tandoor" in n -> i.ChickenLeg
        else -> i.Drumstick
    }
}
