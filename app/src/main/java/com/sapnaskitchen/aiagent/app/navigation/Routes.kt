package com.sapnaskitchen.aiagent.app.navigation

import kotlinx.serialization.Serializable

/** Type-safe navigation destinations for Sapna's Kitchen Business Manager. */
sealed interface Route {
    @Serializable data object Splash : Route
    @Serializable data object Home : Route
    @Serializable data class BizOrders(val dueOnly: Boolean = false) : Route
    @Serializable data class BizOrderDetail(val orderId: Long) : Route
    @Serializable data class OrderEditor(val orderId: Long = 0) : Route
    @Serializable data object BizCustomers : Route
    @Serializable data class BizCustomerDetail(val customerId: Long) : Route
    @Serializable data object Products : Route
    @Serializable data class ProductEdit(val productId: Long = 0) : Route
    @Serializable data object Expenses : Route
    @Serializable data class ExpenseEdit(val expenseId: Long = 0, val orderId: Long = 0) : Route
    @Serializable data object BizReports : Route
    @Serializable data object DailyClosing : Route
    @Serializable data object DataBackup : Route
    @Serializable data object BizSettings : Route
    @Serializable data object BizMore : Route
    @Serializable data object Notifications : Route
}
