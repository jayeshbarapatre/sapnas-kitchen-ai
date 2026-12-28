package com.sapnaskitchen.aiagent.data.business

import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * CSV files for spreadsheets. Amounts are plain rupees with two decimals (no ₹ sign or grouping) so Excel and Google
 * Sheets read them as numbers. A UTF-8 byte-order mark is added by the caller so Excel shows names correctly.
 */
class CsvExporter(private val zone: ZoneId = ZoneId.systemDefault()) {
    private val dateTime = DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm", Locale.US)
    private val date = DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.US)

    private fun dt(t: Long?) = t?.let { Instant.ofEpochMilli(it).atZone(zone).format(dateTime) }.orEmpty()
    private fun d(t: Long?) = t?.let { Instant.ofEpochMilli(it).atZone(zone).format(date) }.orEmpty()
    private fun rs(paise: Long) = String.format(Locale.US, "%.2f", paise / 100.0)

    fun cell(v: Any?): String {
        val s = v?.toString().orEmpty()
        val safe = if (s.isNotEmpty() && s[0] in "=+-@" && s.toDoubleOrNull() == null) "'$s" else s // no formula injection
        return if (safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    private fun rows(header: List<String>, data: List<List<Any?>>): String =
        (listOf(header) + data).joinToString("\r\n") { r -> r.joinToString(",") { cell(it) } } + "\r\n"

    fun orders(orders: List<OrderView>): String = rows(
        listOf("Order ID", "Order date", "Customer", "Mobile", "Area", "Address", "Items", "Quantity", "Subtotal (Rs)", "Discount (Rs)",
            "Delivery charge (Rs)", "Total payable (Rs)", "Paid (Rs)", "Balance (Rs)", "Payment method", "Payment status", "Order status",
            "Product cost (Rs)", "Gross profit (Rs)", "Cost recorded", "Notes", "Source"),
        orders.sortedBy { it.orderAt }.map { o ->
            listOf(o.orderNumber, dt(o.orderAt), o.customerName, o.phone, o.area, o.address, o.itemSummary, o.itemCount, rs(o.subtotalPaise),
                rs(o.discountPaise), rs(o.deliveryFeePaise), rs(o.totalPaise), rs(o.paidPaise), rs(o.balancePaise), o.paymentMethod?.label,
                o.paymentStatus.label, o.status.label, rs(o.productCostPaise), rs(o.grossProfitPaise), if (o.hasMissingCost) "No" else "Yes",
                o.notes, o.source.label)
        },
    )

    fun customers(customers: List<CustomerView>): String = rows(
        listOf("Name", "Mobile", "Area", "Address", "First order", "Last order", "Total orders", "Delivered", "Cancelled",
            "Total spent (Rs)", "Pending balance (Rs)", "Repeat customer", "Favourite products", "Notes"),
        customers.map { c ->
            listOf(c.name, c.phone, c.area, c.address, d(c.firstOrderAt), d(c.lastOrderAt), c.totalOrders, c.deliveredOrders,
                c.cancelledOrders, rs(c.totalSpentPaise), rs(c.pendingBalancePaise), if (c.isRepeat) "Yes" else "No",
                c.favourites.joinToString("; ") { "${it.first} x${it.second}" }, c.notes)
        },
    )

    fun expenses(expenses: List<ExpenseView>): String = rows(
        listOf("Date", "Category", "Description", "Amount (Rs)", "Order ID", "Counted in product cost", "Notes"),
        expenses.sortedBy { it.spentAt }.map { e ->
            listOf(d(e.spentAt), e.category.label, e.description, rs(e.amountPaise), e.orderNumber,
                if (e.category.ingredient) "Yes" else "No", e.notes)
        },
    )

    /** One row per day of [range] plus a total row: the same figures as the in-app reports. */
    fun financialReport(engine: FinanceEngine, range: DateRange): String {
        val days = engine.trend(range, FinanceEngine.Bucket.DAY)
        val header = listOf("Date", "Orders", "Product revenue (Rs)", "Delivery collected (Rs)", "Product cost (Rs)", "Gross profit (Rs)",
            "Operating expenses (Rs)", "Net profit (Rs)", "Gross margin %", "Net margin %", "Payments collected (Rs)")
        val data = days.map { p ->
            val nextDay = Instant.ofEpochMilli(p.start).atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val s = engine.summary(DateRange(p.start, minOf(nextDay, range.end)))
            listOf(d(p.start), s.saleOrders, rs(s.productRevenuePaise), rs(s.deliveryCollectedPaise), rs(s.productCostPaise),
                rs(s.grossProfitPaise), rs(s.operatingExpensesPaise), rs(s.netProfitPaise), s.grossMarginPct, s.netMarginPct,
                rs(s.paymentsCollectedPaise))
        }
        val t = engine.summary(range)
        val total = listOf("TOTAL", t.saleOrders, rs(t.productRevenuePaise), rs(t.deliveryCollectedPaise), rs(t.productCostPaise),
            rs(t.grossProfitPaise), rs(t.operatingExpensesPaise), rs(t.netProfitPaise), t.grossMarginPct, t.netMarginPct,
            rs(t.paymentsCollectedPaise))
        return rows(header, data + listOf(total))
    }

    companion object {
        val BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    }
}
