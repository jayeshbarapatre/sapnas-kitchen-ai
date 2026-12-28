package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.data.business.CsvExporter
import com.sapnaskitchen.aiagent.data.business.PinHasher
import com.sapnaskitchen.aiagent.domain.business.BizPaymentMethod
import com.sapnaskitchen.aiagent.domain.business.BizPaymentStatus
import com.sapnaskitchen.aiagent.domain.business.BizSettings
import com.sapnaskitchen.aiagent.domain.business.BizStatus
import com.sapnaskitchen.aiagent.domain.business.DateRange
import com.sapnaskitchen.aiagent.domain.business.ExpenseCategory
import com.sapnaskitchen.aiagent.domain.business.FinExpense
import com.sapnaskitchen.aiagent.domain.business.FinItem
import com.sapnaskitchen.aiagent.domain.business.FinOrder
import com.sapnaskitchen.aiagent.domain.business.FinPayment
import com.sapnaskitchen.aiagent.domain.business.FinanceEngine
import com.sapnaskitchen.aiagent.domain.business.Money
import com.sapnaskitchen.aiagent.domain.business.ProfitMode
import com.sapnaskitchen.aiagent.domain.business.SaleRecognition
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

class BusinessEngineTest {
    private val zone = ZoneId.of("Asia/Kolkata")
    private fun at(y: Int, m: Int, d: Int, h: Int = 13) = LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()
    private val dry = 1L
    private val curry = 2L

    private fun order(
        id: Long, customer: String, status: BizStatus, t: Long, dryQty: Int = 0, curryQty: Int = 0, discount: Long = 0,
        delivery: Long = 0, paid: Long = -1, dryCost: Long? = 21_000, curryCost: Long? = 22_000,
    ): FinOrder {
        val items = buildList {
            if (dryQty > 0) add(FinItem(dry, "Chicken Dry", dryQty, 42_000, dryCost))
            if (curryQty > 0) add(FinItem(curry, "Chicken Curry", curryQty, 42_000, curryCost))
        }
        val sub = items.sumOf { it.linePaise }
        val total = Money.orderTotal(sub, discount, delivery)
        return FinOrder(id, "SK-$id", customer, customer, status, t, sub, discount, delivery, total, if (paid < 0) total else paid, false, items,
            BizPaymentMethod.UPI)
    }

    private val dec = DateRange.month(LocalDate.of(2026, 12, 1), zone)

    @Test fun `stored lifecycle statuses map onto the six business statuses`() {
        assertEquals(BizStatus.RECEIVED, BizStatus.of(OrderStatus.AWAITING_CONFIRMATION))
        assertEquals(BizStatus.CONFIRMED, BizStatus.of(OrderStatus.SENT_TO_KITCHEN))
        assertEquals(BizStatus.READY, BizStatus.of(OrderStatus.BOOKED))
        assertEquals(BizStatus.DELIVERED, BizStatus.of(OrderStatus.DELIVERED))
        BizStatus.entries.forEach { assertEquals(it, BizStatus.of(it.stored)) }
    }

    @Test fun `revenue excludes cancelled and unconfirmed orders and delivery charges`() {
        val e = FinanceEngine(
            listOf(
                order(1, "A", BizStatus.DELIVERED, at(2026, 12, 2), dryQty = 1, delivery = 4_000),
                order(2, "B", BizStatus.CANCELLED, at(2026, 12, 2), curryQty = 2),
                order(3, "C", BizStatus.RECEIVED, at(2026, 12, 3), dryQty = 1),
                order(4, "D", BizStatus.PREPARING, at(2026, 12, 3), curryQty = 1),
            ),
            emptyList(), emptyList(), BizSettings(), zone,
        )
        val s = e.summary(dec)
        assertEquals(4, s.ordersReceived)
        assertEquals(2, s.saleOrders)
        assertEquals(1, s.cancelledOrders)
        assertEquals(84_000, s.productRevenuePaise)
        assertEquals(4_000, s.deliveryCollectedPaise)
        assertEquals(43_000, s.productCostPaise)
        assertEquals(41_000, s.grossProfitPaise)
        assertEquals(48.8, s.grossMarginPct, 0.001)
    }

    @Test fun `discount reduces product revenue and is spread over products`() {
        val e = FinanceEngine(listOf(order(1, "A", BizStatus.DELIVERED, at(2026, 12, 5), dryQty = 1, curryQty = 1, discount = 4_000)),
            emptyList(), emptyList(), BizSettings(), zone)
        val s = e.summary(dec)
        assertEquals(84_000, s.grossSalesPaise)
        assertEquals(80_000, s.productRevenuePaise)
        assertEquals(80_000 - 43_000L, s.grossProfitPaise)
        val products = e.products(dec)
        assertEquals(80_000, products.sumOf { it.revenuePaise })
        assertEquals(40_000, products.first { it.name == "Chicken Dry" }.revenuePaise)
        assertEquals(19_000, products.first { it.name == "Chicken Dry" }.profitPaise)
    }

    @Test fun `net profit subtracts only operating expenses so ingredients are not counted twice`() {
        val orders = listOf(order(1, "A", BizStatus.DELIVERED, at(2026, 12, 5), dryQty = 10))
        val expenses = listOf(
            FinExpense(1, 150_000, at(2026, 12, 4), ExpenseCategory.RAW_CHICKEN, null),
            FinExpense(2, 50_000, at(2026, 12, 4), ExpenseCategory.MARKETING, null),
            FinExpense(3, 20_000, at(2026, 12, 6), ExpenseCategory.DELIVERY_SUBSIDY, 1),
        )
        val s = FinanceEngine(orders, expenses, emptyList(), BizSettings(), zone).summary(dec)
        assertEquals(420_000, s.productRevenuePaise)
        assertEquals(210_000, s.productCostPaise)
        assertEquals(210_000, s.grossProfitPaise)
        assertEquals(70_000, s.operatingExpensesPaise)
        assertEquals(140_000, s.netProfitPaise)
        assertEquals(220_000, s.totalExpensesPaise)
        assertEquals(33.3, s.netMarginPct, 0.001)

        val actual = FinanceEngine(orders, expenses, emptyList(), BizSettings(profitMode = ProfitMode.ACTUAL_PURCHASES), zone).summary(dec)
        assertEquals(150_000, actual.productCostPaise)
        assertEquals(270_000, actual.grossProfitPaise)
        assertEquals(200_000, actual.netProfitPaise)
    }

    @Test fun `adding a general expense lowers net profit by exactly that amount`() {
        val orders = listOf(order(1, "A", BizStatus.DELIVERED, at(2026, 12, 5), dryQty = 2))
        val before = FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone).summary(dec)
        val after = FinanceEngine(orders, listOf(FinExpense(1, 30_000, at(2026, 12, 10), ExpenseCategory.ELECTRICITY, null)),
            emptyList(), BizSettings(), zone).summary(dec)
        assertEquals(before.grossProfitPaise, after.grossProfitPaise)
        assertEquals(before.netProfitPaise - 30_000, after.netProfitPaise)
    }

    @Test fun `profit uses each order's own cost snapshot`() {
        // Same product, old order saved at ₹210 cost, new order at ₹250: old profit must not change.
        val old = order(1, "A", BizStatus.DELIVERED, at(2026, 12, 1), dryQty = 1, dryCost = 21_000)
        val new = order(2, "A", BizStatus.DELIVERED, at(2026, 12, 20), dryQty = 1, dryCost = 25_000)
        val e = FinanceEngine(listOf(old, new), emptyList(), emptyList(), BizSettings(), zone)
        assertEquals(21_000, e.summary(DateRange.day(LocalDate.of(2026, 12, 1), zone)).grossProfitPaise)
        assertEquals(17_000, e.summary(DateRange.day(LocalDate.of(2026, 12, 20), zone)).grossProfitPaise)
    }

    @Test fun `partial payment leaves the right balance and status`() {
        val o = order(1, "A", BizStatus.CONFIRMED, at(2026, 12, 5), dryQty = 2, paid = 50_000)
        assertEquals(34_000, o.balancePaise)
        assertEquals(BizPaymentStatus.PARTIALLY_PAID, o.paymentStatus)
        val e = FinanceEngine(listOf(o), emptyList(), listOf(FinPayment(1, 50_000, at(2026, 12, 5), BizPaymentMethod.CASH)), BizSettings(), zone)
        val s = e.summary(dec)
        assertEquals(34_000, s.pendingPaymentsPaise)
        assertEquals(1, s.pendingPaymentOrders)
        assertEquals(50_000, s.paymentsCollectedPaise)
        assertEquals(34_000, e.outstandingPaise())
    }

    @Test fun `payment status rules`() {
        assertEquals(BizPaymentStatus.PENDING, Money.paymentStatus(42_000, 0, false))
        assertEquals(BizPaymentStatus.PARTIALLY_PAID, Money.paymentStatus(42_000, 10_000, false))
        assertEquals(BizPaymentStatus.PAID, Money.paymentStatus(42_000, 42_000, false))
        assertEquals(BizPaymentStatus.REFUNDED, Money.paymentStatus(42_000, 0, true))
        assertEquals(BizPaymentStatus.PARTIALLY_PAID, Money.paymentStatus(42_000, 20_000, true))
    }

    @Test fun `cancelled order with money received appears as refund due, not as a sale`() {
        val c = order(1, "A", BizStatus.CANCELLED, at(2026, 12, 5), dryQty = 1)
        val e = FinanceEngine(listOf(c), emptyList(), emptyList(), BizSettings(), zone)
        assertEquals(0, e.summary(dec).productRevenuePaise)
        assertEquals(0, e.outstandingPaise())
        assertEquals(listOf(1L), e.refundsDue().map { it.id })
    }

    @Test fun `delivered-only recognition ignores orders still in progress`() {
        val orders = listOf(
            order(1, "A", BizStatus.DELIVERED, at(2026, 12, 5), dryQty = 1),
            order(2, "B", BizStatus.READY, at(2026, 12, 5), dryQty = 1),
        )
        assertEquals(2, FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone).summary(dec).saleOrders)
        assertEquals(1, FinanceEngine(orders, emptyList(), emptyList(), BizSettings(recognition = SaleRecognition.DELIVERED_ONLY), zone)
            .summary(dec).saleOrders)
    }

    @Test fun `monthly target uses calendar days and remaining days including today`() {
        val orders = (1..60).map { order(it.toLong(), "C$it", BizStatus.DELIVERED, at(2026, 12, 1 + (it % 23)), dryQty = 1) }
        val t = FinanceEngine(orders, emptyList(), emptyList(), BizSettings(monthlyTarget = 150), zone)
            .target(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 24))
        assertEquals(60, t.achieved)
        assertEquals(90, t.remaining)
        assertEquals(40.0, t.percent, 0.001)
        assertEquals(31, t.daysInMonth)
        assertEquals(24, t.daysElapsed)
        assertEquals(8, t.daysRemaining) // 24th..31st
        assertEquals(2.5, t.averagePerDay, 0.001)
        assertEquals(11.3, t.requiredPerDay, 0.001) // 90 / 8 = 11.25, rounded up to one decimal
        assertEquals(78, t.projectedTotal) // 2.5 × 31
        assertNull(t.previousMonthAchieved)
    }

    @Test fun `target compares with previous month when history exists`() {
        val orders = listOf(
            order(1, "A", BizStatus.DELIVERED, at(2026, 11, 10), dryQty = 1),
            order(2, "B", BizStatus.DELIVERED, at(2026, 11, 11), dryQty = 1),
            order(3, "A", BizStatus.DELIVERED, at(2026, 12, 2), dryQty = 1),
        )
        val t = FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone).target(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 2))
        assertEquals(2, t.previousMonthAchieved)
        assertEquals(1, t.achieved)
    }

    @Test fun `new versus repeat customers and retention`() {
        val orders = listOf(
            order(1, "A", BizStatus.DELIVERED, at(2026, 11, 10), dryQty = 1),
            order(2, "B", BizStatus.DELIVERED, at(2026, 11, 12), dryQty = 1),
            order(3, "A", BizStatus.DELIVERED, at(2026, 12, 3), dryQty = 1),
            order(4, "C", BizStatus.DELIVERED, at(2026, 12, 4), dryQty = 1),
            order(5, "C", BizStatus.DELIVERED, at(2026, 12, 9), dryQty = 1),
        )
        val e = FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone)
        val s = e.summary(dec)
        assertEquals(1, s.newCustomers) // C
        assertEquals(1, s.repeatCustomers) // A
        val mix = e.customerMix(dec)
        assertEquals(2, mix.active)
        assertEquals(50.0, mix.retentionPct!!, 0.001) // of A, B only A came back
        val stats = e.customerStats()
        assertTrue(stats.getValue("C").isRepeat)
        assertFalse(stats.getValue("B").isRepeat)
        assertEquals(listOf("Chicken Dry" to 2), stats.getValue("A").favourites)
    }

    @Test fun `weekday versus sunday split counts calendar days`() {
        // 6 Dec 2026 is a Sunday.
        val orders = listOf(
            order(1, "A", BizStatus.DELIVERED, at(2026, 12, 6), dryQty = 1),
            order(2, "B", BizStatus.DELIVERED, at(2026, 12, 6), dryQty = 1),
            order(3, "C", BizStatus.DELIVERED, at(2026, 12, 7), dryQty = 1),
        )
        val split = FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone)
            .dayTypes(DateRange.days(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7), zone))
        assertEquals(2, split.sundayOrders)
        assertEquals(1, split.sundays)
        assertEquals(1, split.weekdayOrders)
        assertEquals(6, split.weekdays)
    }

    @Test fun `daily weekly and monthly trends add up to the period total`() {
        val orders = (1..31).map { d -> order(d.toLong(), "C$d", BizStatus.DELIVERED, at(2026, 12, d), dryQty = 1 + d % 2) }
        val e = FinanceEngine(orders, listOf(FinExpense(1, 10_000, at(2026, 12, 15), ExpenseCategory.MARKETING, null)), emptyList(),
            BizSettings(), zone)
        val total = e.summary(dec)
        val daily = e.trend(dec, FinanceEngine.Bucket.DAY)
        val weekly = e.trend(dec, FinanceEngine.Bucket.WEEK)
        val monthly = e.trend(dec, FinanceEngine.Bucket.MONTH)
        assertEquals(31, daily.size)
        assertEquals(total.productRevenuePaise, daily.sumOf { it.revenuePaise })
        assertEquals(total.productRevenuePaise, weekly.sumOf { it.revenuePaise })
        assertEquals(total.netProfitPaise, weekly.sumOf { it.netProfitPaise })
        assertEquals(1, monthly.size)
        assertEquals(total.netProfitPaise, monthly.single().netProfitPaise)
    }

    @Test fun `cancellation rate`() {
        val orders = listOf(
            order(1, "A", BizStatus.DELIVERED, at(2026, 12, 2), dryQty = 1),
            order(2, "B", BizStatus.CANCELLED, at(2026, 12, 2), dryQty = 1),
            order(3, "C", BizStatus.DELIVERED, at(2026, 12, 2), dryQty = 1),
            order(4, "D", BizStatus.DELIVERED, at(2026, 12, 2), dryQty = 1),
        )
        assertEquals(25.0, FinanceEngine(orders, emptyList(), emptyList(), BizSettings(), zone).cancellationRatePct(dec), 0.001)
    }

    @Test fun `csv cells are escaped and protected from formula injection`() {
        val csv = CsvExporter(zone)
        assertEquals("\"B-12, Shanti Society\"", csv.cell("B-12, Shanti Society"))
        assertEquals("\"Say \"\"hi\"\"\"", csv.cell("Say \"hi\""))
        assertEquals("'=SUM(A1)", csv.cell("=SUM(A1)"))
        assertEquals("-120.50", csv.cell("-120.50"))
    }

    @Test fun `pin hashing never stores the pin and verifies correctly`() {
        val salt = PinHasher.newSalt()
        val h = PinHasher.hash("4321", salt)
        assertFalse(h.contains("4321"))
        assertTrue(PinHasher.matches("4321", salt, h))
        assertFalse(PinHasher.matches("1234", salt, h))
        assertTrue(PinHasher.isValidPin("1234"))
        assertFalse(PinHasher.isValidPin("12a4"))
        assertFalse(PinHasher.isValidPin("123"))
    }
}
