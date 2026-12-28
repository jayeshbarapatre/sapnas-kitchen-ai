package com.sapnaskitchen.aiagent.features.business

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.sapnaskitchen.aiagent.data.backup.BackupPayload
import com.sapnaskitchen.aiagent.data.business.BusinessRepository
import com.sapnaskitchen.aiagent.data.business.CsvExporter
import com.sapnaskitchen.aiagent.database.entity.BackupMetadataEntity
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.repository.BackupRepository
import com.sapnaskitchen.aiagent.domain.repository.BackupStats
import com.sapnaskitchen.aiagent.security.BackupCrypto
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.inject.Inject

enum class CsvKind(val label: String, val file: String) {
    ORDERS("Orders", "orders"), CUSTOMERS("Customers", "customers"), EXPENSES("Expenses", "expenses"),
    REPORT_MONTH("P&L – this month", "financial-report-month"), REPORT_ALL("P&L – all time", "financial-report-all"),
}

data class PendingRestore(val uri: Uri, val name: String, val bytes: ByteArray, val stats: BackupStats)

@HiltViewModel
class DataBackupViewModel @Inject constructor(
    private val repo: BusinessRepository,
    private val backup: BackupRepository,
) : ViewModel() {
    val log = repo.backupLog.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val working = MutableStateFlow(false)
    val pending = MutableStateFlow<PendingRestore?>(null)
    private val msg = Channel<String>(Channel.BUFFERED)
    val messages = msg.receiveAsFlow()

    fun backupName(): String = "sapnas-kitchen-" + LocalDate.now(Biz.zone).format(DateTimeFormatter.BASIC_ISO_DATE) + ".skbak"
    fun csvName(k: CsvKind): String = "sapnas-kitchen-${k.file}-" + LocalDate.now(Biz.zone).format(DateTimeFormatter.BASIC_ISO_DATE) + ".csv"

    private suspend fun <T> busy(block: suspend () -> T): Result<T> {
        working.value = true
        return try { runCatching { block() } } finally { working.value = false }
    }

    fun export(context: Context, uri: Uri, password: String) = viewModelScope.launch {
        busy {
            withContext(Dispatchers.IO) {
                backup.export(password.toCharArray()) { bytes ->
                    context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                }
            }
        }.onSuccess {
            repo.logBackup("BACKUP", displayName(context, uri), BackupPayload.CURRENT_FORMAT, it.orders, it.customers, it.expenses, "Encrypted backup")
            msg.send("Backup saved: ${it.orders} orders, ${it.customers} customers, ${it.expenses} expenses (verified)")
        }.onFailure { msg.send("Backup failed: ${it.message}") }
    }

    fun inspect(context: Context, uri: Uri, password: String) = viewModelScope.launch {
        busy {
            val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)!!.use { it.readBytes() } }
            PendingRestore(uri, displayName(context, uri), bytes, backup.inspect(bytes, password.toCharArray()))
        }.onSuccess { pending.value = it }.onFailure { msg.send(errorText(it)) }
    }

    fun restore(password: String) = viewModelScope.launch {
        val p = pending.value ?: return@launch
        pending.value = null
        busy { backup.restore(p.bytes, password.toCharArray()) }
            .onSuccess {
                repo.logBackup("RESTORE", p.name, it.formatVersion, it.orders, it.customers, it.expenses, "Restored backup of ${fmtDateTime(it.createdAt)}")
                msg.send("Restored ${it.orders} orders, ${it.customers} customers, ${it.expenses} expenses")
            }.onFailure { msg.send(errorText(it)) }
    }

    fun exportCsv(context: Context, uri: Uri, kind: CsvKind) = viewModelScope.launch {
        busy {
            val snap = repo.snapshot.first()
            val csv = CsvExporter(Biz.zone)
            val today = LocalDate.now(Biz.zone)
            val text = when (kind) {
                CsvKind.ORDERS -> csv.orders(snap.orders)
                CsvKind.CUSTOMERS -> csv.customers(snap.customers)
                CsvKind.EXPENSES -> csv.expenses(snap.expenses)
                CsvKind.REPORT_MONTH -> csv.financialReport(snap.engine, DateRange.days(today.withDayOfMonth(1), today, Biz.zone))
                CsvKind.REPORT_ALL -> {
                    val first = (snap.orders.map { it.orderAt } + snap.expenses.map { it.spentAt }).minOrNull()?.toLocalDate() ?: today
                    csv.financialReport(snap.engine, DateRange.days(first, today, Biz.zone))
                }
            }
            withContext(Dispatchers.IO) {
                context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(CsvExporter.BOM); it.write(text.toByteArray()) }
            }
            snap
        }.onSuccess {
            repo.logBackup("CSV", displayName(context, uri), 0, it.orders.size, it.customers.size, it.expenses.size, kind.label)
            msg.send("${kind.label} exported")
        }.onFailure { msg.send("Export failed: ${it.message}") }
    }

    private fun errorText(t: Throwable) = when (t) {
        is BackupCrypto.WrongPasswordException -> "Wrong password or damaged file."
        is BackupCrypto.InvalidBackupException -> t.message ?: "This is not a valid Sapna's Kitchen backup."
        else -> "Could not read backup: ${t.message}"
    }

    fun importCustomersCsv(context: Context, uri: Uri) = viewModelScope.launch {
        busy {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            }
            var added = 0
            var skipped = 0
            text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.forEachIndexed { idx, line ->
                val cols = parseCsvRow(line)
                if (idx == 0 && cols.firstOrNull()?.equals("name", true) == true) return@forEachIndexed
                val name = cols.getOrNull(0).orEmpty()
                val phone = cols.getOrNull(1).orEmpty()
                val area = cols.getOrNull(2).orEmpty()
                val address = cols.getOrNull(3).orEmpty()
                val notes = cols.getOrNull(4).orEmpty()
                if (name.isBlank() || phone.isBlank()) { skipped++; return@forEachIndexed }
                runCatching { repo.createCustomer(name, phone, area, address, notes) }
                    .onSuccess { added++ }
                    .onFailure { skipped++ }
            }
            added to skipped
        }.onSuccess { (a, s) -> msg.send("Imported $a customer(s), skipped $s") }
            .onFailure { msg.send("Import failed: ${it.message}") }
    }

    fun importMenuCsv(context: Context, uri: Uri) = viewModelScope.launch {
        busy {
            val text = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            }
            var added = 0
            var skipped = 0
            text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.forEachIndexed { idx, line ->
                val cols = parseCsvRow(line)
                if (idx == 0 && cols.firstOrNull()?.equals("name", true) == true) return@forEachIndexed
                val name = cols.getOrNull(0).orEmpty()
                val category = cols.getOrNull(1).orEmpty().ifBlank { "Chicken" }
                val unit = cols.getOrNull(2).orEmpty().ifBlank { "plate" }
                val price = parsePaise(cols.getOrNull(3).orEmpty(), blankIsZero = false) ?: 0L
                val cost = parsePaise(cols.getOrNull(4).orEmpty()) ?: 0L
                val desc = cols.getOrNull(5).orEmpty()
                if (name.isBlank() || price <= 0L) { skipped++; return@forEachIndexed }
                runCatching {
                    repo.saveProduct(
                        com.sapnaskitchen.aiagent.data.business.ProductInput(
                            name = name,
                            sellingPricePaise = price,
                            portion = unit,
                            costMode = com.sapnaskitchen.aiagent.domain.business.CostMode.TOTAL,
                            estimatedTotalPaise = cost,
                            rawMaterialPaise = 0,
                            packagingPaise = 0,
                            masalaPaise = 0,
                            oilPaise = 0,
                            gasPaise = 0,
                            otherPaise = 0,
                            unit = unit,
                            category = category,
                            description = desc,
                        ),
                    )
                }.onSuccess { added++ }.onFailure { skipped++ }
            }
            added to skipped
        }.onSuccess { (a, s) -> msg.send("Imported $a menu item(s), skipped $s") }
            .onFailure { msg.send("Import failed: ${it.message}") }
    }

    private fun parseCsvRow(line: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        for (ch in line) {
            when {
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> { out += cur.toString().trim(); cur.clear() }
                else -> cur.append(ch)
            }
        }
        out += cur.toString().trim()
        return out
    }

    private fun displayName(context: Context, uri: Uri): String = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()
}

@Composable
fun DataBackupScreen(onBack: () -> Unit, vm: DataBackupViewModel = hiltViewModel()) {
    val ctx = LocalContext.current
    val log by vm.log.collectAsStateWithLifecycle()
    val working by vm.working.collectAsStateWithLifecycle()
    val pending by vm.pending.collectAsStateWithLifecycle()
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    var restorePw by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }
    var csvKind by remember { mutableStateOf(CsvKind.ORDERS) }
    val pwError = when {
        pw.isEmpty() -> null
        pw.length < BackupCrypto.MIN_PASSWORD_LENGTH -> "At least ${BackupCrypto.MIN_PASSWORD_LENGTH} characters"
        pw2.isNotEmpty() && pw != pw2 -> "Passwords do not match"
        else -> null
    }
    val saveBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) { vm.export(ctx, uri, pw); pw = ""; pw2 = "" }
    }
    val openBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> restoreUri = uri }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> if (uri != null) vm.exportCsv(ctx, uri, csvKind) }
    val importCustCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importCustomersCsv(ctx, uri) }
    val importMenuCsv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importMenuCsv(ctx, uri) }
    val lastBackup = log.firstOrNull { it.kind == "BACKUP" }

    BizScaffold(title = "Data & backup", onBack = onBack, messages = vm.messages) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(contentPadding = PaddingValues(Biz.pad, 4.dp, Biz.pad, 32.dp), verticalArrangement = Arrangement.spacedBy(Biz.gap)) {
                item {
                    Notice(
                        "All data lives only on this phone. Uninstalling the app or clearing its storage deletes it permanently. " +
                            "Keep a recent backup file somewhere safe (e.g. Drive or a computer).",
                        if (lastBackup == null || System.currentTimeMillis() - lastBackup.at > 7L * 86_400_000) Tone.Warning else Tone.Info,
                    )
                }
                item {
                    Panel(title = "Encrypted backup", trailing = {
                        Text(lastBackup?.let { "Last: ${fmtWhen(it.at)}" } ?: "Never backed up", fontSize = 12.sp,
                            color = if (lastBackup == null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    }) {
                        Text("Includes orders, items, payments, customers, products, cost history, expenses, closings and settings. " +
                            "App lock PIN and API keys are never included.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        PasswordField(pw, { pw = it }, "Backup password", pwError)
                        PasswordField(pw2, { pw2 = it }, "Confirm password", null)
                        Spacer(Modifier.height(6.dp))
                        ActionButton("Save backup file", { saveBackup.launch(vm.backupName()) }, Modifier.fillMaxWidth(), icon = Icons.Filled.Backup,
                            enabled = !working && pw.length >= BackupCrypto.MIN_PASSWORD_LENGTH && pw == pw2)
                    }
                }
                item {
                    Panel(title = "Restore from backup") {
                        Text("The file is decrypted and checked first; you will see what it contains before anything is replaced.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        ActionButton("Choose backup file", { openBackup.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), icon = Icons.Filled.Restore,
                            primary = false, enabled = !working)
                    }
                }
                item {
                    Panel(title = "Export CSV (opens in Excel / Sheets)") {
                        CsvKind.entries.chunked(2).forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 3.dp)) {
                                row.forEach { k ->
                                    ActionButton(k.label, { csvKind = k; saveCsv.launch(vm.csvName(k)) }, Modifier.weight(1f), icon = Icons.Filled.TableChart,
                                        primary = false, enabled = !working)
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                item {
                    Panel(title = "Bulk import from CSV") {
                        Text("Import existing customers (Name,Mobile,Area,Address,Notes) or menu items (Name,Category,Unit,Price,Cost,Description). Duplicates are skipped safely.",
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton("Import Customers", { importCustCsv.launch(arrayOf("text/*", "application/csv", "*/*")) }, Modifier.weight(1f), primary = false, enabled = !working)
                            ActionButton("Import Menu", { importMenuCsv.launch(arrayOf("text/*", "application/csv", "*/*")) }, Modifier.weight(1f), primary = false, enabled = !working)
                        }
                    }
                }
                if (log.isNotEmpty()) {
                    item { SectionLabel("History") }
                    items(log.take(30), key = { it.id }) { LogRow(it) }
                }
            }
        }
    }

    restoreUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { restoreUri = null; restorePw = "" },
            title = { Text("Backup password") },
            text = { PasswordField(restorePw, { restorePw = it }, "Password used when the backup was made", null) },
            confirmButton = { TextButton({ vm.inspect(ctx, uri, restorePw); restoreUri = null }, enabled = restorePw.isNotEmpty()) { Text("Check file") } },
            dismissButton = { TextButton({ restoreUri = null; restorePw = "" }) { Text("Cancel") } },
        )
    }
    pending?.let { p ->
        AlertDialog(
            onDismissRequest = { vm.pending.value = null; restorePw = "" },
            title = { Text("Replace all data with this backup?") },
            text = {
                Column {
                    KV("File", p.name)
                    KV("Created", fmtDateTime(p.stats.createdAt))
                    KV("Format / schema", "v${p.stats.formatVersion} / v${p.stats.schemaVersion}")
                    KV("Orders", p.stats.orders.toString())
                    KV("Customers", p.stats.customers.toString())
                    KV("Payments", p.stats.payments.toString())
                    KV("Expenses", p.stats.expenses.toString())
                    KV("Products", p.stats.menuItems.toString())
                    Spacer(Modifier.height(6.dp))
                    Text("Everything currently on this phone will be replaced. Make a backup of the current data first if unsure.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton({ vm.restore(restorePw); restorePw = "" }) { Text("Restore", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold) } },
            dismissButton = { TextButton({ vm.pending.value = null; restorePw = "" }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PasswordField(value: String, onChange: (String) -> Unit, label: String, error: String?) {
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label, fontSize = 13.sp) }, singleLine = true,
        visualTransformation = PasswordVisualTransformation(), isError = error != null,
        supportingText = error?.let { { Text(it, fontSize = 11.sp) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), shape = Biz.small,
    )
}

@Composable
private fun LogRow(e: BackupMetadataEntity) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Pill(e.kind.lowercase().replaceFirstChar { it.uppercase() }, when (e.kind) { "BACKUP" -> Tone.Success; "RESTORE" -> Tone.Warning; else -> Tone.Neutral })
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(e.fileName.ifBlank { e.note }, fontSize = 13.sp, maxLines = 1)
            Text("${fmtDateTime(e.at)} · ${e.orders} orders · ${e.customers} customers · ${e.expenses} expenses", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}
