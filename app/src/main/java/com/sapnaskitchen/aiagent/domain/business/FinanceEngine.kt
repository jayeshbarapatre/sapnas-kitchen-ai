package com.sapnaskitchen.aiagent.domain.business

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Half-open time range [start, end) in epoch millis, aligned to local days. */
data class DateRange(val start: Long, val end: Long) {
    operator fun contains(t: Long): Boolean = t in start until end

    companion object {
        fun days(from: LocalDate, toInclusive: LocalDate, zone: ZoneId): DateRange =
            DateRange(from.atStartOfDay(zone).toInstant().toEpochMilli(), toInclusive.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())

        fun day(date: LocalDate, zone: ZoneId) = days(date, date, zone)

        fun month(anyDay: LocalDate, zone: ZoneId) =
            days(anyDay.withDayOfMonth(1), anyDay.with(TemporalAdjusters.lastDayOfMonth()), zone)

        fun week(anyDay: LocalDate, zone: ZoneId): DateRange {
            val monday = anyDay.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            return days(monday, monday.plusDays(6), zone)
        }
    }
}

data class FinanceSummary(
    /** Every order dated in the range, including cancelled and unconfirmed ones. */
    val ordersReceived: Int,
    /** Orders that count as sales under the recognition rule. */
    val saleOrders: Int,
    val confirmedOrders: Int,
    val unconfirmedOrders: Int,
    val deliveredOrders: Int,
    val cancelledOrders: Int,
    val grossSalesPaise: Long,
    val discountsPaise: Long,
    /** Product sales after discount, excluding delivery charges. */
    val productRevenuePaise: Long,
    val deliveryCollectedPaise: Long,
    val productCostPaise: Long,
    /** Item-level estimate, shown for reference even in actual-purchase mode. */
    val estimatedProductCostPaise: Long,
    val itemsWithoutCost: Int,
    val grossProfitPaise: Long,
    val operatingExpensesPaise: Long,
    val ingredientPurchasesPaise: Long,
    val totalExpensesPaise: Long,
    val netProfitPaise: Long,
    val grossMarginPct: Double,
    val netMarginPct: Double,
    val averageOrderValuePaise: Long,
    val averageGrossProfitPerOrderPaise: Long,
    val paymentsCollectedPaise: Long,
    val refundsPaise: Long,
    val collectedByMethod: Map<BizPaymentMethod?, Long>,
    /** Balance still due on this range's committed orders, as of now. */
    val pendingPaymentsPaise: Long,
    val pendingPaymentOrders: Int,
    val newCustomers: Int,
    val repeatCustomers: Int,
    val profitMode: ProfitMode,
)

data class ProductPerformance(
    val productId: Long?,
    val name: String,
    val quantity: Int,
    val revenuePaise: Long,
    val costPaise: Long,
) {
    val profitPaise: Long get() = revenuePaise - costPaise
    val marginPct: Double get() = Money.percent(profitPaise, revenuePaise)
}

data class TrendPoint(
    val label: String,
    val start: Long,
    val orders: Int,
    val revenuePaise: Long,
    val grossProfitPaise: Long,
    val netProfitPaise: Long,
    val expensesPaise: Long = 0,
)

data class TargetProgress(
    val target: Int,
    val achieved: Int,
    val remaining: Int,
    val percent: Double,
    val daysInMonth: Int,
    val daysElapsed: Int,
    val daysRemaining: Int,
    val averagePerDay: Double,
    val requiredPerDay: Double,
    val projectedTotal: Int,
    val previousMonthAchieved: Int?,
)

data class CustomerMix(val active: Int, val new: Int, val repeat: Int, val retentionPct: Double?, val previousActive: Int)

data class DayTypeSplit(val sundayOrders: Int, val sundays: Int, val weekdayOrders: Int, val weekdays: Int) {
    val sundayAverage: Double get() = if (sundays == 0) 0.0 else sundayOrders.toDouble() / sundays
    val weekdayAverage: Double get() = if (weekdays == 0) 0.0 else weekdayOrders.toDouble() / weekdays
}

data class CustomerStats(
    val customerKey: String,
    val firstOrderAt: Long?,
    val lastOrderAt: Long?,
    val totalOrders: Int,
    val deliveredOrders: Int,
    val cancelledOrders: Int,
    val totalSpentPaise: Long,
    val pendingBalancePaise: Long,
    val favourites: List<Pair<String, Int>>,
) {
    val isRepeat: Boolean get() = totalOrders >= 2
}

/**
 * All business maths. Inputs are plain snapshots of the database, so every figure on screen is recalculated from real
 * records and can be unit-tested. Nothing here is cached or hard-coded.
 */
class FinanceEngine(
    private val orders: List<FinOrder>,
    private val expenses: List<FinExpense>,
    private val payments: List<FinPayment>,
    private val settings: BizSettings,
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private fun counts(o: FinOrder) = settings.recognition.counts(o.status)

    /** First committed order per customer, across all time. */
    private val firstOrderAt: Map<String, Long> by lazy {
        orders.filter { it.status.isCommitted }.groupBy { it.customerKey }.mapValues { e -> e.value.minOf { it.orderAt } }
    }

    fun summary(range: DateRange): FinanceSummary {
        val inRange = orders.filter { it.orderAt in range }
        val sales = inRange.filter(::counts)
        val committed = inRange.filter { it.status.isCommitted }
        val gross = sales.sumOf { it.subtotalPaise }
        val discounts = sales.sumOf { minOf(it.discountPaise, it.subtotalPaise) }
        val revenue = sales.sumOf { it.productRevenuePaise }
        val estimatedCost = sales.sumOf { it.productCostPaise }
        val rangeExpenses = expenses.filter { it.at in range }
        val ingredient = rangeExpenses.filter { it.category.ingredient }.sumOf { it.amountPaise }
        val nonIngredient = rangeExpenses.filterNot { it.category.ingredient }.sumOf { it.amountPaise }
        val productCost = when (settings.profitMode) {
            ProfitMode.ESTIMATED_COSTS -> estimatedCost
            ProfitMode.ACTUAL_PURCHASES -> ingredient
        }
        val grossProfit = revenue - productCost
        // Ingredient purchases are inside product cost in both modes, so only the remaining categories are operating.
        val operating = nonIngredient
        val net = grossProfit - operating
        val rangePayments = payments.filter { it.at in range }
        val customers = committed.map { it.customerKey }.toSet()
        val newOnes = customers.count { k -> firstOrderAt[k]?.let { it in range } == true }
        return FinanceSummary(
            ordersReceived = inRange.size,
            saleOrders = sales.size,
            confirmedOrders = committed.size,
            unconfirmedOrders = inRange.count { it.status == BizStatus.RECEIVED },
            deliveredOrders = inRange.count { it.status == BizStatus.DELIVERED },
            cancelledOrders = inRange.count { it.status == BizStatus.CANCELLED },
            grossSalesPaise = gross,
            discountsPaise = discounts,
            productRevenuePaise = revenue,
            deliveryCollectedPaise = sales.sumOf { it.deliveryFeePaise },
            productCostPaise = productCost,
            estimatedProductCostPaise = estimatedCost,
            itemsWithoutCost = sales.sumOf { it.itemsWithoutCost },
            grossProfitPaise = grossProfit,
            operatingExpensesPaise = operating,
            ingredientPurchasesPaise = ingredient,
            totalExpensesPaise = ingredient + nonIngredient,
            netProfitPaise = net,
            grossMarginPct = Money.percent(grossProfit, revenue),
            netMarginPct = Money.percent(net, revenue),
            averageOrderValuePaise = if (sales.isEmpty()) 0 else sales.sumOf { it.totalPaise } / sales.size,
            averageGrossProfitPerOrderPaise = if (sales.isEmpty()) 0 else grossProfit / sales.size,
            paymentsCollectedPaise = rangePayments.filter { it.amountPaise > 0 }.sumOf { it.amountPaise },
            refundsPaise = -rangePayments.filter { it.amountPaise < 0 }.sumOf { it.amountPaise },
            collectedByMethod = rangePayments.groupBy { it.method }.mapValues { e -> e.value.sumOf { it.amountPaise } },
            pendingPaymentsPaise = committed.sumOf { it.balancePaise },
            pendingPaymentOrders = committed.count { it.balancePaise > 0 },
            newCustomers = newOnes,
            repeatCustomers = customers.size - newOnes,
            profitMode = settings.profitMode,
        )
    }

    /** Balance due on every committed order (all dates). */
    fun outstandingPaise(): Long = orders.filter { it.status.isCommitted }.sumOf { it.balancePaise }

    fun outstandingOrders(): List<FinOrder> = orders.filter { it.status.isCommitted && it.balancePaise > 0 }.sortedBy { it.orderAt }

    /** Cancelled orders that still hold the customer's money. */
    fun refundsDue(): List<FinOrder> = orders.filter { it.status == BizStatus.CANCELLED && it.paidPaise > 0 }

    /** Revenue and profit per product. Order discounts are spread across lines in proportion to line value. */
    fun products(range: DateRange): List<ProductPerformance> {
        val lines = orders.filter { it.orderAt in range && counts(it) }.flatMap { o ->
            val factor = if (o.subtotalPaise == 0L) 0.0 else o.productRevenuePaise.toDouble() / o.subtotalPaise
            o.items.map { Triple(it, Math.round(it.linePaise * factor), it.lineCostPaise) }
        }
        return lines.groupBy { it.first.productId ?: -it.first.name.lowercase().hashCode().toLong() }
            .map { (_, ls) ->
                ProductPerformance(
                    productId = ls.first().first.productId,
                    name = ls.maxBy { it.first.quantity }.first.name,
                    quantity = ls.sumOf { it.first.quantity },
                    revenuePaise = ls.sumOf { it.second },
                    costPaise = ls.sumOf { it.third },
                )
            }
            .sortedByDescending { it.revenuePaise }
    }

    enum class Bucket { DAY, WEEK, MONTH }

    fun trend(range: DateRange, bucket: Bucket): List<TrendPoint> {
        val startDate = date(range.start)
        val endDate = date(range.end - 1)
        val starts = generateSequence(align(startDate, bucket)) { next(it, bucket) }.takeWhile { !it.isAfter(endDate) }.toList()
        return starts.map { s ->
            val e = next(s, bucket)
            val r = DateRange(maxOf(range.start, millis(s)), minOf(range.end, millis(e)))
            val sum = summary(r)
            TrendPoint(label(s, bucket), r.start, sum.saleOrders, sum.productRevenuePaise, sum.grossProfitPaise, sum.netProfitPaise, sum.totalExpensesPaise)
        }
    }

    fun target(month: LocalDate, today: LocalDate): TargetProgress {
        val first = month.withDayOfMonth(1)
        val daysInMonth = first.lengthOfMonth()
        val achieved = countSales(DateRange.month(first, zone))
        val daysElapsed = when {
            today.isBefore(first) -> 0
            today.isAfter(first.plusDays(daysInMonth - 1L)) -> daysInMonth
            else -> today.dayOfMonth
        }
        // Remaining days include today, because today's orders can still be taken.
        val daysRemaining = when {
            today.isBefore(first) -> daysInMonth
            daysElapsed >= daysInMonth && today.isAfter(first.plusDays(daysInMonth - 1L)) -> 0
            else -> daysInMonth - today.dayOfMonth + 1
        }
        val remaining = (settings.monthlyTarget - achieved).coerceAtLeast(0)
        val avg = if (daysElapsed == 0) 0.0 else achieved.toDouble() / daysElapsed
        val prevRange = DateRange.month(first.minusMonths(1), zone)
        val hasHistory = orders.any { it.orderAt < millis(first) }
        return TargetProgress(
            target = settings.monthlyTarget,
            achieved = achieved,
            remaining = remaining,
            percent = if (settings.monthlyTarget == 0) 0.0 else Math.round(achieved * 1000.0 / settings.monthlyTarget) / 10.0,
            daysInMonth = daysInMonth,
            daysElapsed = daysElapsed,
            daysRemaining = daysRemaining,
            averagePerDay = Math.round(avg * 10) / 10.0,
            requiredPerDay = if (daysRemaining == 0) 0.0 else ceil(remaining * 10.0 / daysRemaining) / 10.0,
            projectedTotal = if (daysElapsed == 0) achieved else (avg * daysInMonth).roundToInt(),
            previousMonthAchieved = if (hasHistory) countSales(prevRange) else null,
        )
    }

    fun countSales(range: DateRange): Int = orders.count { it.orderAt in range && counts(it) }

    fun customerMix(range: DateRange): CustomerMix {
        val active = activeCustomers(range)
        val length = range.end - range.start
        val previous = activeCustomers(DateRange(range.start - length, range.start))
        val newOnes = active.count { k -> firstOrderAt[k]?.let { it in range } == true }
        val retained = previous.count { it in active }
        return CustomerMix(
            active = active.size, new = newOnes, repeat = active.size - newOnes,
            retentionPct = if (previous.isEmpty()) null else Math.round(retained * 1000.0 / previous.size) / 10.0,
            previousActive = previous.size,
        )
    }

    private fun activeCustomers(range: DateRange): Set<String> =
        orders.filter { it.orderAt in range && it.status.isCommitted }.map { it.customerKey }.toSet()

    fun dayTypes(range: DateRange): DayTypeSplit {
        val sales = orders.filter { it.orderAt in range && counts(it) }
        val sundayOrders = sales.count { date(it.orderAt).dayOfWeek == DayOfWeek.SUNDAY }
        val days = generateSequence(date(range.start)) { it.plusDays(1) }.takeWhile { millis(it) < range.end }.toList()
        val sundays = days.count { it.dayOfWeek == DayOfWeek.SUNDAY }
        return DayTypeSplit(sundayOrders, sundays, sales.size - sundayOrders, days.size - sundays)
    }

    fun cancellationRatePct(range: DateRange): Double {
        val inRange = orders.filter { it.orderAt in range }
        return Money.percent(inRange.count { it.status == BizStatus.CANCELLED }.toLong(), inRange.size.toLong())
    }

    fun customerStats(): Map<String, CustomerStats> = orders.groupBy { it.customerKey }.mapValues { (key, list) ->
        val committed = list.filter { it.status.isCommitted }
        CustomerStats(
            customerKey = key,
            firstOrderAt = list.minOfOrNull { it.orderAt },
            lastOrderAt = list.maxOfOrNull { it.orderAt },
            totalOrders = committed.size,
            deliveredOrders = list.count { it.status == BizStatus.DELIVERED },
            cancelledOrders = list.count { it.status == BizStatus.CANCELLED },
            totalSpentPaise = committed.sumOf { it.totalPaise },
            pendingBalancePaise = committed.sumOf { it.balancePaise },
            favourites = committed.flatMap { it.items }.groupBy { it.name }.map { it.key to it.value.sumOf { i -> i.quantity } }
                .sortedByDescending { it.second }.take(3),
        )
    }

    // ---------------------------------------------------------------------------------------------------- helpers
    private fun date(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
    private fun millis(d: LocalDate): Long = d.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun align(d: LocalDate, b: Bucket): LocalDate = when (b) {
        Bucket.DAY -> d
        Bucket.WEEK -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        Bucket.MONTH -> d.withDayOfMonth(1)
    }

    private fun next(d: LocalDate, b: Bucket): LocalDate = when (b) {
        Bucket.DAY -> d.plusDays(1)
        Bucket.WEEK -> d.plusWeeks(1)
        Bucket.MONTH -> d.plusMonths(1)
    }

    private fun label(d: LocalDate, b: Bucket): String = when (b) {
        Bucket.DAY -> "${d.dayOfMonth}/${d.monthValue}"
        Bucket.WEEK -> "${d.dayOfMonth}/${d.monthValue}"
        Bucket.MONTH -> d.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() } + " " + (d.year % 100)
    }

    companion object {
        fun daysBetween(range: DateRange, zone: ZoneId): Long {
            val a = Instant.ofEpochMilli(range.start).atZone(zone).toLocalDate()
            val b = Instant.ofEpochMilli(range.end).atZone(zone).toLocalDate()
            return ChronoUnit.DAYS.between(a, b)
        }
    }
}
