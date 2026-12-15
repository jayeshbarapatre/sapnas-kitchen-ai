package com.sapnaskitchen.aiagent.app.navigation

import kotlinx.serialization.Serializable

/** Type-safe navigation destinations. */
sealed interface Route {
    @Serializable data object Splash : Route
    @Serializable data object Setup : Route
    @Serializable data object Dashboard : Route
    @Serializable data object Orders : Route
    @Serializable data class OrderDetail(val orderId: Long) : Route
    @Serializable data object NewOrder : Route
    @Serializable data class EditOrder(val orderId: Long) : Route
    @Serializable data object Conversations : Route
    @Serializable data class ConversationDetail(val conversationId: Long) : Route
    @Serializable data object Kitchen : Route
    @Serializable data object More : Route
    @Serializable data object Porter : Route
    @Serializable data object Menu : Route
    @Serializable data object Reports : Route
    @Serializable data object Settings : Route
    @Serializable data object BusinessProfile : Route
    @Serializable data object ApiConfiguration : Route
    @Serializable data class ApiConfigDetail(val integration: String) : Route
    @Serializable data object IntegrationHealth : Route
    @Serializable data object Permissions : Route
    @Serializable data object Backup : Route
    @Serializable data object AuditLog : Route
    @Serializable data object About : Route
    @Serializable data object Customers : Route
    @Serializable data class CustomerDetail(val customerId: Long) : Route
    @Serializable data object AiSimulator : Route
    @Serializable data object AutomationSettings : Route
    @Serializable data object AiAgent : Route
    @Serializable data object AiProvider : Route
    @Serializable data object MessagingAutomation : Route
    @Serializable data object NotificationCenter : Route
    @Serializable data object NotificationSettings : Route
    @Serializable data object HumanIntervention : Route
    @Serializable data object WorkflowSimulator : Route
    @Serializable data object CloudSetup : Route
}
