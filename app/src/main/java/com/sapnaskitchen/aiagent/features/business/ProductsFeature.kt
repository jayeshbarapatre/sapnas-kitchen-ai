package com.sapnaskitchen.aiagent.features.business

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import java.io.ByteArrayOutputStream
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.coreui.theme.SkBrand
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessValidationException
import com.sapnaskitchen.aiagent.data.business.ProductInput
import com.sapnaskitchen.aiagent.data.business.ProductView
import com.sapnaskitchen.aiagent.domain.business.CostMode
import com.sapnaskitchen.aiagent.domain.business.Money
import com.sapnaskitchen.aiagent.domain.business.PackagingReference
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class ProductsViewModel @Inject constructor(private val repo: BusinessRepository) : ViewModel() {
    val products = repo.products.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val itemsWithoutCost = repo.itemsWithoutCost.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    fun toggle(p: ProductView) = viewModelScope.launch { repo.setProductAvailable(p.id, !p.isAvailable) }
    fun restore(p: ProductView) = viewModelScope.launch { repo.restoreProduct(p.id) }
    fun fillCosts() = viewModelScope.launch {
        val n = repo.applyCurrentCostToItemsWithoutCost()
        msg.send("Cost recorded for $n older order items")
    }
}

@Composable
fun ProductsScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, vm: ProductsViewModel = hiltViewModel()) {
    val list by vm.products.collectAsStateWithLifecycle()
    val missing by vm.itemsWithoutCost.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    var confirmFill by remember { mutableStateOf(false) }
    BizScaffold(
        title = "Menu items",
        subtitle = list?.let { l -> "${l.count { !it.isArchived }} items" },
        onBack = onBack,
        messages = vm.messages,
        floating = {
            ExtendedFloatingActionButton(onClick = { onEdit(0) }, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Add item") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
        },
    ) { pad ->
        val l = list ?: return@BizScaffold
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(Biz.pad, 4.dp, Biz.pad, 96.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (missing > 0) item {
                Notice("$missing order item(s) saved before costing existed have no cost, so their profit is overstated. " +
                    "You can apply today's product cost to them (newer orders are not affected).", Tone.Warning,
                    action = { TextButton(onClick = { confirmFill = true }) { Text("Apply", fontWeight = FontWeight.Bold) } })
            }
            item {
                val menuUrl = "https://sapnas-kitchen-ai-backend.onrender.com/menu"
                val qrPngUrl = "https://sapnas-kitchen-ai-backend.onrender.com/api/public/menu-qr.png?url=${Uri.encode(menuUrl)}"
                Panel(title = "Share Menu & QR with Customers (No Profit Shown)") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Share Menu Link", {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_TEXT, "Order fresh home-style food from Sapna's Kitchen: $menuUrl")
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share Sapna's Kitchen Menu"))
                        }, Modifier.weight(1f))
                        ActionButton("Open Menu QR", {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(qrPngUrl)))
                        }, Modifier.weight(1f), primary = false)
                    }
                }
            }
            item {
                Notice("Changing a price or cost only affects new orders. Every saved order keeps the price and cost it was saved with.", Tone.Info)
            }
            items(l, key = { it.id }) { p ->
                Panel(onClick = { onEdit(p.id) }, contentPadding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val thumbBmp = remember(p.photoUrl) { decodeDataUriBitmap(p.photoUrl) }
                        if (thumbBmp != null) {
                            Image(
                                bitmap = thumbBmp.asImageBitmap(),
                                contentDescription = p.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
                            )
                            Spacer(Modifier.padding(start = 10.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.padding(start = 6.dp))
                                Pill("${p.category} · ${p.unit}", Tone.Neutral)
                                Spacer(Modifier.padding(start = 4.dp))
                                when {
                                    p.isArchived -> Pill("Archived", Tone.Neutral)
                                    !p.isAvailable -> Pill("Unavailable", Tone.Warning)
                                }
                            }
                            if (p.description.isNotBlank() || p.portion.isNotBlank()) {
                                Text("#${p.id} · ${p.description.ifBlank { p.portion }}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        if (p.isArchived) TextButton(onClick = { vm.restore(p) }) { Text("Restore") }
                        else Switch(p.isAvailable, { vm.toggle(p) })
                    }
                    Spacer(Modifier.height(4.dp))
                    StatGrid(
                        listOf(
                            { m -> Stat("Selling price", rupees(p.sellingPricePaise), m) },
                            { m -> Stat("Unit cost", p.unitCostPaise?.let(::rupees) ?: "Not set", m,
                                valueColor = if (p.unitCostPaise == null) SkBrand.status.danger else androidx.compose.ui.graphics.Color.Unspecified,
                                sub = p.costMode.label.substringBefore(" (")) },
                            { m -> Stat("Margin", p.marginPaise?.let(::rupees) ?: "—", m, valueColor = p.marginPaise?.let { profitColor(it) }
                                ?: androidx.compose.ui.graphics.Color.Unspecified, sub = p.marginPct?.let(::pct)) },
                        ),
                    )
                }
            }
        }
    }
    if (confirmFill) Confirm("Apply current cost?", "$missing older order item(s) will get today's unit cost as their cost snapshot. " +
        "This changes the profit shown for those older orders. Orders that already have a cost are not touched.", "Apply", vm::fillCosts,
        { confirmFill = false })
}

// ------------------------------------------------------------------------------------------------------ editor

data class ProductForm(
    val id: Long? = null,
    val name: String = "",
    val category: String = "Chicken",
    val unit: String = "plate",
    val description: String = "",
    val photoUrl: String = "",
    val price: String = "",
    val portion: String = "",
    val mode: CostMode = CostMode.TOTAL,
    val total: String = "",
    val raw: String = "",
    val packaging: String = "",
    val masala: String = "",
    val oil: String = "",
    val gas: String = "",
    val other: String = "",
    val available: Boolean = true,
    val note: String = "",
) {
    fun p(s: String) = parsePaise(s) ?: 0
    val components: Long get() = p(raw) + p(packaging) + p(masala) + p(oil) + p(gas) + p(other)
    val unitCost: Long get() = if (mode == CostMode.TOTAL) p(total) else components
}

@HiltViewModel
class ProductEditViewModel @Inject constructor(private val repo: BusinessRepository, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("productId") ?: 0L
    val form = MutableStateFlow<ProductForm?>(null)
    val errors = MutableStateFlow<List<String>>(emptyList())
    val history = (if (id > 0) repo.observeCostHistory(id) else emptyFlow()).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val done = Channel<Unit>(Channel.BUFFERED)
    var removedMessage = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            val p = repo.products.first().firstOrNull { it.id == id }
            form.value = if (p == null) ProductForm() else ProductForm(
                id = p.id, name = p.name, category = p.category, unit = p.unit, description = p.description, photoUrl = p.photoUrl,
                price = paiseInput(p.sellingPricePaise), portion = p.portion, mode = p.costMode,
                total = p.unitCostPaise?.let(::paiseInput).orEmpty(), raw = paiseInput(p.rawMaterialPaise), packaging = paiseInput(p.packagingPaise),
                masala = paiseInput(p.masalaPaise), oil = paiseInput(p.oilPaise), gas = paiseInput(p.gasPaise), other = paiseInput(p.otherPaise),
                available = p.isAvailable,
            )
        }
    }

    fun update(f: (ProductForm) -> ProductForm) { form.value = form.value?.let(f); errors.value = emptyList() }

    fun save() = viewModelScope.launch {
        val f = form.value ?: return@launch
        val bad = listOf(f.price, f.total, f.raw, f.packaging, f.masala, f.oil, f.gas, f.other).any { parsePaise(it) == null }
        if (bad) { errors.value = listOf("Enter amounts as numbers, e.g. 210 or 7.50"); return@launch }
        try {
            repo.saveProduct(
                ProductInput(
                    id = f.id, name = f.name, sellingPricePaise = f.p(f.price), portion = f.portion, costMode = f.mode,
                    estimatedTotalPaise = f.p(f.total), rawMaterialPaise = f.p(f.raw), packagingPaise = f.p(f.packaging),
                    masalaPaise = f.p(f.masala), oilPaise = f.p(f.oil), gasPaise = f.p(f.gas), otherPaise = f.p(f.other),
                    isAvailable = f.available, note = f.note, unit = f.unit, category = f.category, description = f.description, photoUrl = f.photoUrl,
                ),
            )
            done.send(Unit)
        } catch (e: BusinessValidationException) { errors.value = e.errors }
    }

    fun remove() = viewModelScope.launch {
        val deleted = repo.removeProduct(id)
        removedMessage.value = if (deleted) "deleted" else "archived"
        done.send(Unit)
    }
}

@Composable
fun ProductEditScreen(onBack: () -> Unit, vm: ProductEditViewModel = hiltViewModel()) {
    val f by vm.form.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.done.receiveAsFlow().collect { onBack() } }
    var confirmRemove by remember { mutableStateOf(false) }
    BizScaffold(
        title = if (f?.id == null) "New menu item" else "Edit item #${f?.id}",
        onBack = onBack,
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Biz.pad)) {
                if (errors.isNotEmpty()) { Notice(errors.joinToString("\n"), Tone.Danger); Spacer(Modifier.height(6.dp)) }
                ActionButton("Save item", vm::save, Modifier.fillMaxWidth(), icon = Icons.Filled.Check)
            }
        },
    ) { pad ->
        val form = f ?: return@BizScaffold
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = Biz.pad),
            verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
            Panel(title = "Menu item") {
                Field(form.name, { v -> vm.update { it.copy(name = v) } }, "Item name *")
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    MoneyField(form.price, { v -> vm.update { it.copy(price = v) } }, "Selling price *", Modifier.weight(1f))
                    Row(Modifier.weight(1f).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Available", Modifier.weight(1f), fontSize = 13.sp)
                        Switch(form.available, { v -> vm.update { it.copy(available = v) } })
                    }
                }
                Spacer(Modifier.height(4.dp))
                Field(form.category, { v -> vm.update { it.copy(category = v) } }, "Category")
                ChipRow(Modifier.padding(top = 4.dp)) {
                    listOf("Chicken", "Mutton", "Starters", "Rice & Biryani", "Combos", "Beverages").forEach { cat ->
                        Chip(cat, form.category.equals(cat, true), { vm.update { it.copy(category = cat) } })
                    }
                }
                Spacer(Modifier.height(4.dp))
                Field(form.unit, { v -> vm.update { it.copy(unit = v) } }, "Unit", placeholder = "e.g. plate, 1 kg, 500 gm")
                ChipRow(Modifier.padding(top = 4.dp)) {
                    listOf("plate", "1 kg", "500 gm", "250 gm", "piece", "bowl").forEach { u ->
                        Chip(u, form.unit.equals(u, true), { vm.update { it.copy(unit = u) } })
                    }
                }
                Spacer(Modifier.height(4.dp))
                Field(form.description, { v -> vm.update { it.copy(description = v) } }, "Description (optional)", singleLine = false)
                Spacer(Modifier.height(6.dp))
                val ctxEdit = LocalContext.current
                val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
                    if (uri != null) {
                        runCatching {
                            ctxEdit.contentResolver.openInputStream(uri)?.use { stream ->
                                val bmp = BitmapFactory.decodeStream(stream) ?: return@use
                                val maxDim = 360f
                                val scale = (maxDim / maxOf(bmp.width, bmp.height)).coerceAtMost(1f)
                                val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 78, out)
                                val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                                vm.update { it.copy(photoUrl = "data:image/jpeg;base64,$b64") }
                            }
                        }
                    }
                }
                val previewBmp = remember(form.photoUrl) { decodeDataUriBitmap(form.photoUrl) }
                if (previewBmp != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Image(
                            bitmap = previewBmp.asImageBitmap(),
                            contentDescription = form.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(64.dp).clip(RoundedCornerShape(12.dp)),
                        )
                        ActionButton("Change Photo", { pickPhoto.launch("image/*") }, Modifier.weight(1f), primary = false)
                        TextButton(onClick = { vm.update { it.copy(photoUrl = "") } }) { Text("Remove") }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Field(
                        if (form.photoUrl.startsWith("data:")) "(Photo attached)" else form.photoUrl,
                        { v -> if (!v.startsWith("(Photo")) vm.update { it.copy(photoUrl = v) } },
                        "Dish image URL (optional)",
                        Modifier.weight(1f),
                    )
                    if (previewBmp == null) {
                        ActionButton("Pick Photo", { pickPhoto.launch("image/*") }, primary = false)
                        if (form.photoUrl.isNotBlank()) {
                            TextButton(onClick = { vm.update { it.copy(photoUrl = "") } }) { Text("Clear") }
                        }
                    }
                }
            }
            Panel(title = "Cost per unit") {
                Segmented(CostMode.entries, form.mode, { if (it == CostMode.TOTAL) "Estimated total" else "Sum of components" },
                    { m -> vm.update { it.copy(mode = m) } })
                Spacer(Modifier.height(6.dp))
                if (form.mode == CostMode.TOTAL) {
                    MoneyField(form.total, { v -> vm.update { it.copy(total = v) } }, "Total cost per unit (all-inclusive)")
                    Text("Use this when your estimate already includes packaging, masala, oil and gas. The breakdown below is then for " +
                        "reference only and is NOT added again.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text("Unit cost = sum of the components below.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(6.dp))
                SectionLabel(if (form.mode == CostMode.TOTAL) "Breakdown (optional, included in total)" else "Components")
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    MoneyField(form.raw, { v -> vm.update { it.copy(raw = v) } }, "Raw material", Modifier.weight(1f))
                    MoneyField(form.packaging, { v -> vm.update { it.copy(packaging = v) } }, "Packaging", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    MoneyField(form.masala, { v -> vm.update { it.copy(masala = v) } }, "Masala", Modifier.weight(1f))
                    MoneyField(form.oil, { v -> vm.update { it.copy(oil = v) } }, "Oil", Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap)) {
                    MoneyField(form.gas, { v -> vm.update { it.copy(gas = v) } }, "Gas allocation", Modifier.weight(1f))
                    MoneyField(form.other, { v -> vm.update { it.copy(other = v) } }, "Other variable", Modifier.weight(1f))
                }
                Text("Packaging reference: container ₹7.50 · small bag ₹1 · large bag ₹1–1.50", fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                ChipRow(Modifier.padding(top = 4.dp)) {
                    Chip("Container + small bag ₹8.50", false, { vm.update { it.copy(packaging = paiseInput(PackagingReference.STANDARD_PACK_PAISE)) } })
                    Chip("Container + both bags ₹10", false, { vm.update { it.copy(packaging = paiseInput(PackagingReference.STANDARD_PACK_PAISE + PackagingReference.LARGE_BAG_MAX_PAISE)) } })
                }
                HDivider()
                KV("Components total", rupees(form.components))
                if (form.mode == CostMode.TOTAL && form.components > form.unitCost && form.unitCost > 0) {
                    Notice("The breakdown (${rupees(form.components)}) is more than the total estimate (${rupees(form.unitCost)}). " +
                        "Check the numbers — profit uses the total only.", Tone.Warning)
                }
                val price = form.p(form.price)
                KV("Unit cost used for profit", rupees(form.unitCost), strong = true)
                KV("Margin per unit", rupees(price - form.unitCost) + "  (" + pct(Money.percent(price - form.unitCost, price)) + ")", strong = true,
                    valueColor = profitColor(price - form.unitCost))
                Field(form.note, { v -> vm.update { it.copy(note = v) } }, "Reason for change (optional, saved in history)")
            }
            if (history.isNotEmpty()) {
                Panel(title = "Price & cost history") {
                    DataTable(
                        listOf("Date", "Price", "Cost", "Note"),
                        history.map { listOf(fmtDate(it.changedAt), rupees(it.sellingPricePaise), rupees(it.unitCostPaise), it.note) },
                        weights = listOf(1.2f, 0.9f, 0.9f, 1.4f),
                    )
                }
            }
            if (form.id != null) {
                ActionButton("Remove product", { confirmRemove = true }, Modifier.fillMaxWidth(), primary = false, danger = true)
            }
            Spacer(Modifier.height(16.dp))
        }
    }
    if (confirmRemove) Confirm("Remove product?", "If this product was used in any order it will be archived (hidden from new orders, " +
        "history kept). Otherwise it is deleted.", "Remove", vm::remove, { confirmRemove = false }, danger = true)
}

private fun decodeDataUriBitmap(url: String): Bitmap? {
    if (!url.startsWith("data:image/")) return null
    val comma = url.indexOf(',')
    if (comma <= 0) return null
    return runCatching {
        val bytes = Base64.decode(url.substring(comma + 1), Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}
