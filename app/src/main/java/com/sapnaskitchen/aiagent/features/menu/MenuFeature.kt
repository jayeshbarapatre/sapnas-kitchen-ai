package com.sapnaskitchen.aiagent.features.menu

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.RestaurantMenu
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.core.format.formatRupees
import com.sapnaskitchen.aiagent.core.format.paiseToInput
import com.sapnaskitchen.aiagent.core.format.parseRupeesToPaise
import com.sapnaskitchen.aiagent.coreui.components.ConfirmDialog
import com.sapnaskitchen.aiagent.coreui.components.EmptyState
import com.sapnaskitchen.aiagent.coreui.components.FilterChipRow
import com.sapnaskitchen.aiagent.coreui.components.InfoBanner
import com.sapnaskitchen.aiagent.coreui.components.LoadingState
import com.sapnaskitchen.aiagent.coreui.components.PrimaryButton
import com.sapnaskitchen.aiagent.coreui.components.SkBottomSheet
import com.sapnaskitchen.aiagent.coreui.components.SkCard
import com.sapnaskitchen.aiagent.coreui.components.SkScreen
import com.sapnaskitchen.aiagent.coreui.components.SkSearchField
import com.sapnaskitchen.aiagent.coreui.components.SkTextField
import com.sapnaskitchen.aiagent.coreui.components.StatusPill
import com.sapnaskitchen.aiagent.coreui.components.StatusTone
import com.sapnaskitchen.aiagent.coreui.components.ToggleRow
import com.sapnaskitchen.aiagent.coreui.theme.Spacing
import com.sapnaskitchen.aiagent.domain.model.AuditCategory
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.repository.AuditRepository
import com.sapnaskitchen.aiagent.domain.repository.MenuRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

private const val ALL = "All"

data class MenuUiState(
    val loading: Boolean = true,
    val query: String = "",
    val category: String = ALL,
    val categories: List<String> = listOf(ALL),
    val items: List<MenuItem> = emptyList(),
    val total: Int = 0,
)

/** Validates the editor; returns null and an error list, or the item. */
object MenuItemValidator {
    fun build(id: Long, name: String, description: String, category: String, price: String, prep: String, veg: Boolean, available: Boolean): Pair<MenuItem?, List<String>> {
        val errors = buildList {
            if (name.isBlank()) add("Name is required")
            if (category.isBlank()) add("Category is required")
            if (parseRupeesToPaise(price)?.takeIf { it > 0 } == null) add("Enter a price greater than ₹0")
            if (prep.toIntOrNull()?.takeIf { it in 1..600 } == null) add("Prep time must be 1–600 minutes")
        }
        if (errors.isNotEmpty()) return null to errors
        return MenuItem(id, name.trim(), description.trim(), category.trim(), parseRupeesToPaise(price)!!, veg, available, prep.toInt()) to emptyList()
    }
}

@HiltViewModel
class MenuViewModel @Inject constructor(
    private val repository: MenuRepository,
    private val audit: AuditRepository,
) : ViewModel() {
    private val query = MutableStateFlow("")
    private val category = MutableStateFlow(ALL)

    val state = combine(repository.observeMenu(), query, category) { all, q, c ->
        val cats = listOf(ALL) + all.map { it.category }.distinct().sorted()
        val cat = if (c in cats) c else ALL
        val n = q.trim().lowercase()
        MenuUiState(false, q, cat, cats,
            all.filter { (cat == ALL || it.category == cat) && (n.isEmpty() || it.name.lowercase().contains(n) || it.description.lowercase().contains(n)) },
            all.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MenuUiState())

    private val _messages = Channel<String>(Channel.BUFFERED)
    val messages = _messages.receiveAsFlow()

    fun onQuery(q: String) { query.value = q }
    fun onCategory(c: String) { category.value = c }

    fun save(item: MenuItem, onDone: () -> Unit) = viewModelScope.launch {
        repository.upsert(item)
        audit.log(AuditCategory.MENU, if (item.id == 0L) "Menu item added" else "Menu item updated", item.name)
        _messages.send("Saved ${item.name}")
        onDone()
    }

    fun toggle(item: MenuItem) = viewModelScope.launch {
        repository.setAvailability(item.id, !item.isAvailable)
        audit.log(AuditCategory.MENU, if (item.isAvailable) "Marked unavailable" else "Marked available", item.name)
    }

    /** Never-ordered dishes are deleted; dishes used in orders are archived so order history stays intact. */
    fun delete(item: MenuItem) = viewModelScope.launch {
        when (repository.deleteOrArchive(item.id)) {
            com.sapnaskitchen.aiagent.domain.repository.MenuRemoval.DELETED -> {
                audit.log(AuditCategory.MENU, "Menu item deleted", item.name); _messages.send("Deleted ${item.name}")
            }
            com.sapnaskitchen.aiagent.domain.repository.MenuRemoval.ARCHIVED -> {
                audit.log(AuditCategory.MENU, "Menu item archived (used in orders)", item.name)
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
    SkScreen(
        title = "Menu",
        subtitle = if (state.total == 1) "1 dish" else "${state.total} dishes",
        onBack = onBack,
        messages = vm.messages,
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
                                com.sapnaskitchen.aiagent.coreui.components.DishThumb(dishIcon(item.name, item.category), size = 64.dp)
                                Spacer(Modifier.padding(start = Spacing.md))
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                                        StatusPill(if (item.isVeg) "Veg" else "Non-veg", if (item.isVeg) StatusTone.Success else StatusTone.Danger)
                                        if (item.isArchived) StatusPill("Archived", StatusTone.Neutral)
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text("${formatRupees(item.pricePaise)} · ${item.prepTimeMinutes} min · ${item.category}",
                                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
}

@Composable
private fun MenuEditorSheet(existing: MenuItem?, onDismiss: () -> Unit, onSave: (MenuItem) -> Unit) {
    var name by rememberSaveable { mutableStateOf(existing?.name.orEmpty()) }
    var description by rememberSaveable { mutableStateOf(existing?.description.orEmpty()) }
    var category by rememberSaveable { mutableStateOf(existing?.category.orEmpty()) }
    var price by rememberSaveable { mutableStateOf(existing?.pricePaise?.let(::paiseToInput).orEmpty()) }
    var prep by rememberSaveable { mutableStateOf(existing?.prepTimeMinutes?.toString() ?: "30") }
    var veg by rememberSaveable { mutableStateOf(existing?.isVeg ?: false) }
    var available by rememberSaveable { mutableStateOf(existing?.isAvailable ?: true) }
    var errors by remember { mutableStateOf(emptyList<String>()) }
    SkBottomSheet(onDismiss = onDismiss, title = if (existing == null) "Add dish" else "Edit dish") {
        if (errors.isNotEmpty()) { InfoBanner(errors.joinToString("\n"), StatusTone.Danger); Spacer(Modifier.height(Spacing.sm)) }
        SkTextField(name, { name = it }, "Dish name")
        SkTextField(category, { category = it }, "Category", supporting = "e.g. Starters, Dry, Curries")
        SkTextField(description, { description = it }, "Description", singleLine = false, minLines = 2)
        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
            SkTextField(price, { price = it }, "Price", keyboardType = KeyboardType.Decimal, prefix = "₹", modifier = Modifier.weight(1f))
            SkTextField(prep, { prep = it.filter(Char::isDigit) }, "Prep time", keyboardType = KeyboardType.Number, suffix = "min", modifier = Modifier.weight(1f))
        }
        ToggleRow("Vegetarian", veg, { veg = it })
        ToggleRow("Available to order", available, { available = it })
        Spacer(Modifier.height(Spacing.md))
        PrimaryButton("Save", {
            val (item, errs) = MenuItemValidator.build(existing?.id ?: 0, name, description, category, price, prep, veg, available)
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
