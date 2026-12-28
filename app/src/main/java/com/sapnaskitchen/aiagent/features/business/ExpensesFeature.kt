package com.sapnaskitchen.aiagent.features.business

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.BusinessValidationException
import com.sapnaskitchen.aiagent.data.business.ExpenseInput
import com.sapnaskitchen.aiagent.data.business.ExpenseView
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.ExpenseCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import javax.inject.Inject

data class ExpensesState(val list: List<ExpenseView>, val total: Long, val byCategory: List<Pair<ExpenseCategory, Long>>, val ingredient: Long)

@HiltViewModel
class ExpensesViewModel @Inject constructor(repo: BusinessRepository) : ViewModel() {
    val period = MutableStateFlow(Period.MONTH)
    val category = MutableStateFlow<ExpenseCategory?>(null)
    val custom = MutableStateFlow<Pair<LocalDate, LocalDate>?>(null)

    val state = combine(repo.live, period, category, custom) { snap, p, c, cu ->
        snap ?: return@combine null
        val today = LocalDate.now(Biz.zone)
        val (from, to) = when (p) {
            Period.ALL -> null to null
            Period.TODAY -> today to today
            Period.YESTERDAY -> today.minusDays(1) to today.minusDays(1)
            Period.WEEK -> today.with(java.time.DayOfWeek.MONDAY) to today
            Period.MONTH -> today.withDayOfMonth(1) to today.withDayOfMonth(today.lengthOfMonth())
            Period.LAST_MONTH -> today.minusMonths(1).withDayOfMonth(1) to today.withDayOfMonth(1).minusDays(1)
            Period.CUSTOM -> cu?.first to cu?.second
        }
        val inRange = snap.expenses.filter { e ->
            val d = e.spentAt.toLocalDate()
            (from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to))
        }
        val shown = inRange.filter { c == null || it.category == c }
        ExpensesState(
            list = shown.sortedByDescending { it.spentAt },
            total = shown.sumOf { it.amountPaise },
            byCategory = inRange.groupBy { it.category }.map { it.key to it.value.sumOf { e -> e.amountPaise } }.sortedByDescending { it.second },
            ingredient = shown.filter { it.category.ingredient }.sumOf { it.amountPaise },
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@Composable
fun ExpensesScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, onAdd: () -> Unit, vm: ExpensesViewModel = hiltViewModel()) {
    val st by vm.state.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val cat by vm.category.collectAsStateWithLifecycle()
    var pickRange by remember { mutableStateOf(false) }
    BizScaffold(
        title = "Expenses",
        subtitle = st?.let { "${it.list.size} entries · ${rupees(it.total)}" },
        onBack = onBack,
        floating = {
            ExtendedFloatingActionButton(onClick = onAdd, icon = { Icon(Icons.Filled.Add, null) }, text = { Text("Expense") },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Column(Modifier.padding(horizontal = Biz.pad), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipRow { Period.entries.forEach { p -> Chip(p.label, period == p, { if (p == Period.CUSTOM) pickRange = true else vm.period.value = p }) } }
                ChipRow {
                    Chip("All categories", cat == null, { vm.category.value = null })
                    ExpenseCategory.entries.forEach { c -> Chip(c.label, cat == c, { vm.category.value = c }) }
                }
            }
            val s = st ?: return@Column
            LazyColumn(contentPadding = PaddingValues(Biz.pad, 6.dp, Biz.pad, 96.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s.byCategory.isNotEmpty()) item {
                    Panel(title = "By category") {
                        val max = s.byCategory.maxOf { it.second }.coerceAtLeast(1)
                        s.byCategory.forEach { (c, v) ->
                            RankRow(c.label, rupees(v), v.toFloat() / max, sub = if (c.ingredient) "in product cost" else "operating")
                        }
                        Text("Ingredient purchases are already represented in product cost estimates, so they are not subtracted again from " +
                            "net profit (see Settings → Profit method).", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
                if (s.list.isEmpty()) item { EmptyNote("No expenses in this period.") }
                items(s.list, key = { it.id }) { e ->
                    Panel(onClick = { onEdit(e.id) }, contentPadding = 10.dp) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(e.description, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOfNotNull("#${e.id}", fmtDate(e.spentAt), e.displayCategory, e.paymentMethod.label, e.orderNumber?.let { "Order $it" }).joinToString(" · "),
                                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                            }
                            Text(rupees(e.amountPaise), style = Biz.num, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    if (pickRange) DateRangePickDialog({ pickRange = false }, { a, b -> vm.custom.value = a to b; vm.period.value = Period.CUSTOM })
}

// ------------------------------------------------------------------------------------------------------ editor

data class ExpenseForm(
    val id: Long? = null,
    val amount: String = "",
    val date: LocalDate = LocalDate.now(Biz.zone),
    val category: ExpenseCategory = ExpenseCategory.RAW_CHICKEN,
    val customCategory: String = "",
    val paymentMethod: BizPaymentMethod = BizPaymentMethod.CASH,
    val description: String = "",
    val orderId: Long? = null,
    val notes: String = "",
)

@HiltViewModel
class ExpenseEditViewModel @Inject constructor(private val repo: BusinessRepository, handle: SavedStateHandle) : ViewModel() {
    private val id: Long = handle.get<Long>("expenseId") ?: 0L
    private val presetOrder: Long = handle.get<Long>("orderId") ?: 0L
    val form = MutableStateFlow<ExpenseForm?>(null)
    val errors = MutableStateFlow<List<String>>(emptyList())
    val done = Channel<Unit>(Channel.BUFFERED)
    val customCategories = repo.customExpenseCategories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentOrders = repo.live.filterNotNull().map { s -> s.orders.sortedByDescending { it.orderAt }.take(40) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    init {
        viewModelScope.launch {
            val e = if (id > 0) repo.expense(id) else null
            form.value = if (e == null) ExpenseForm(
                orderId = presetOrder.takeIf { it > 0 },
                category = if (presetOrder > 0) ExpenseCategory.DELIVERY_SUBSIDY else ExpenseCategory.RAW_CHICKEN,
            ) else {
                val known = ExpenseCategory.entries.firstOrNull { it.name == e.category }
                ExpenseForm(
                    id = e.id,
                    amount = paiseInput(e.amountPaise),
                    date = e.spentAt.toLocalDate(),
                    category = known ?: ExpenseCategory.MISCELLANEOUS,
                    customCategory = if (known == null) e.category else "",
                    paymentMethod = BizPaymentMethod.fromStored(e.paymentMethod) ?: BizPaymentMethod.CASH,
                    description = e.description,
                    orderId = e.orderId,
                    notes = e.notes,
                )
            }
        }
    }

    fun update(f: (ExpenseForm) -> ExpenseForm) { form.value = form.value?.let(f); errors.value = emptyList() }

    fun addCustomCategory(name: String) = viewModelScope.launch {
        val clean = name.trim()
        if (clean.isNotBlank()) {
            repo.addCustomExpenseCategory(clean)
            update { it.copy(customCategory = clean, category = ExpenseCategory.MISCELLANEOUS) }
        }
    }

    fun save() = viewModelScope.launch {
        val f = form.value ?: return@launch
        val amt = parsePaise(f.amount, blankIsZero = false)
        if (amt == null) { errors.value = listOf("Enter the amount"); return@launch }
        val at = if (f.date == LocalDate.now(Biz.zone)) System.currentTimeMillis() else f.date.atTime(LocalTime.NOON).millis()
        val label = f.customCategory.ifBlank { f.category.label }
        try {
            repo.saveExpense(
                ExpenseInput(
                    id = f.id,
                    amountPaise = amt,
                    spentAt = at,
                    category = f.category,
                    description = f.description.ifBlank { label },
                    orderId = f.orderId,
                    notes = f.notes,
                    customCategory = f.customCategory,
                    paymentMethod = f.paymentMethod,
                ),
            )
            done.send(Unit)
        } catch (e: BusinessValidationException) { errors.value = e.errors }
    }

    fun delete() = viewModelScope.launch { if (id > 0) repo.deleteExpense(id); done.send(Unit) }
}

@Composable
fun ExpenseEditScreen(onBack: () -> Unit, vm: ExpenseEditViewModel = hiltViewModel()) {
    val f by vm.form.collectAsStateWithLifecycle()
    val errors by vm.errors.collectAsStateWithLifecycle()
    val orders by vm.recentOrders.collectAsStateWithLifecycle()
    val customCats by vm.customCategories.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.done.receiveAsFlow().collect { onBack() } }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var pickOrder by remember { mutableStateOf(false) }
    var addCategoryDialog by remember { mutableStateOf(false) }
    BizScaffold(
        title = if (f?.id == null) "Add expense" else "Edit expense #${f?.id}",
        onBack = onBack,
        actions = { if (f?.id != null) IconButton(onClick = { confirmDelete = true }) { Icon(Icons.Filled.Delete, "Delete expense") } },
        bottomBar = {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(Biz.pad)) {
                if (errors.isNotEmpty()) { Notice(errors.joinToString("\n"), Tone.Danger); Spacer(Modifier.height(6.dp)) }
                ActionButton("Save expense", vm::save, Modifier.fillMaxWidth(), icon = Icons.Filled.Check)
            }
        },
    ) { pad ->
        val form = f ?: return@BizScaffold
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = Biz.pad),
            verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(Biz.gap), verticalAlignment = Alignment.CenterVertically) {
                    MoneyField(form.amount, { v -> vm.update { it.copy(amount = v) } }, "Amount *", Modifier.weight(1f))
                    DateButton(fmtDayDate(form.date), { pickDate = true }, Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
                Field(form.description, { v -> vm.update { it.copy(description = v) } }, "Expense name *",
                    placeholder = form.customCategory.ifBlank { form.category.label })
                Spacer(Modifier.height(6.dp))
                SectionLabel("Category")
                ChipRow {
                    ExpenseCategory.entries.forEach { c ->
                        Chip(c.label, form.customCategory.isBlank() && form.category == c,
                            { vm.update { it.copy(category = c, customCategory = "") } })
                    }
                    customCats.forEach { cc ->
                        Chip(cc, form.customCategory.equals(cc, true),
                            { vm.update { it.copy(customCategory = cc, category = ExpenseCategory.MISCELLANEOUS) } })
                    }
                    Chip("+ Custom", false, { addCategoryDialog = true })
                }
                Spacer(Modifier.height(6.dp))
                SectionLabel("Payment method")
                ChipRow {
                    BizPaymentMethod.entries.forEach { pm ->
                        Chip(pm.label, form.paymentMethod == pm, { vm.update { it.copy(paymentMethod = pm) } })
                    }
                }
                Spacer(Modifier.height(6.dp))
                val linked = orders.firstOrNull { it.id == form.orderId }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(linked?.let { "Linked to ${it.orderNumber} · ${it.customerName}" } ?: (if (form.orderId != null) "Linked to order #${form.orderId}" else "General business expense"),
                        Modifier.weight(1f), fontSize = 13.sp)
                    if (form.orderId != null) androidx.compose.material3.TextButton(onClick = { vm.update { it.copy(orderId = null) } }) { Text("Unlink") }
                    androidx.compose.material3.TextButton(onClick = { pickOrder = true }) { Text(if (form.orderId == null) "Link order" else "Change") }
                }
                Field(form.notes, { v -> vm.update { it.copy(notes = v) } }, "Notes", singleLine = false)
            }
        }
        if (pickDate) DatePickDialog(form.date, { pickDate = false }, { d -> vm.update { it.copy(date = d) } })
        if (addCategoryDialog) {
            var newCat by remember { mutableStateOf("") }
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { addCategoryDialog = false },
                title = { Text("New expense category") },
                text = { Field(newCat, { newCat = it }, "Category name", placeholder = "e.g. Mutton Purchase, Vegetables") },
                confirmButton = {
                    androidx.compose.material3.TextButton(
                        enabled = newCat.isNotBlank(),
                        onClick = { vm.addCustomCategory(newCat); addCategoryDialog = false },
                    ) { Text("Add") }
                },
                dismissButton = { androidx.compose.material3.TextButton(onClick = { addCategoryDialog = false }) { Text("Cancel") } },
            )
        }
        if (pickOrder) androidx.compose.material3.AlertDialog(
            onDismissRequest = { pickOrder = false },
            title = { Text("Link to order", fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(Modifier.height(360.dp)) {
                    items(orders, key = { it.id }) { o ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            androidx.compose.material3.TextButton(onClick = { vm.update { it.copy(orderId = o.id) }; pickOrder = false }, Modifier.fillMaxWidth()) {
                                Text("${o.orderNumber} · ${o.customerName} · ${rupees(o.totalPaise)}", fontSize = 13.sp, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { pickOrder = false }) { Text("Close") } },
        )
        if (confirmDelete) Confirm("Delete expense?", "This removes ${rupees(parsePaise(form.amount) ?: 0)} from your records.", "Delete",
            vm::delete, { confirmDelete = false }, danger = true)
    }
}
