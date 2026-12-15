package com.sapnaskitchen.aiagent.tests

import android.content.Context
import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.AiIntent
import com.sapnaskitchen.aiagent.ai.AiUnderstanding
import com.sapnaskitchen.aiagent.ai.Lang
import com.sapnaskitchen.aiagent.ai.LanguageModel
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.SimulatedLanguageModel
import com.sapnaskitchen.aiagent.automation.AgentOutcome
import com.sapnaskitchen.aiagent.automation.AgentRunner
import com.sapnaskitchen.aiagent.automation.AutoBookOutcome
import com.sapnaskitchen.aiagent.automation.AutoPorterBooker
import com.sapnaskitchen.aiagent.automation.InboxProcessor
import com.sapnaskitchen.aiagent.automation.IncomingMessage
import com.sapnaskitchen.aiagent.automation.OwnerNotifier
import com.sapnaskitchen.aiagent.automation.notifications.FcmDiagnostics
import com.sapnaskitchen.aiagent.automation.notifications.LocalNotificationPoster
import com.sapnaskitchen.aiagent.automation.notifications.OwnerNotificationEngine
import com.sapnaskitchen.aiagent.automation.notifications.PushDispatchResult
import com.sapnaskitchen.aiagent.automation.notifications.PushTransport
import com.sapnaskitchen.aiagent.automation.notifications.WorkflowWatchdogRunner
import com.sapnaskitchen.aiagent.automation.takeover.TakeoverCoordinator
import com.sapnaskitchen.aiagent.automation.whatsapp.WhatsAppWebhookProcessor
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.ConversationWorkflowState
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.NotificationDeliveryStatus
import com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerNotification
import com.sapnaskitchen.aiagent.domain.model.OwnerNotificationType
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.PaymentMethod
import com.sapnaskitchen.aiagent.domain.model.PaymentRecordStatus
import com.sapnaskitchen.aiagent.domain.model.TakeoverReason
import com.sapnaskitchen.aiagent.domain.usecase.AdvanceToDeliveryUseCase
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.OrderRules
import com.sapnaskitchen.aiagent.domain.usecase.PaymentWorkflowUseCases
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.maps.GeocodingClient
import com.sapnaskitchen.aiagent.integrations.porter.PorterBookingClient
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppCloudClient
import com.sapnaskitchen.aiagent.automation.whatsapp.ChefCommandHandler
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

class WhatsAppWorkflowTakeoverNotificationTest {

    private inner class Harness(
        var modelOverride: LanguageModel? = null,
        menuItems: List<MenuItem> = listOf(THALI, KHICHDI),
        tweak: (OwnerSettings) -> OwnerSettings = { it },
        val creds: FakeCredentials = FakeCredentials(),
    ) {
        val clock = TestClock()
        val settings = FakeSettingsRepository(
            tweak(OwnerSettings(
                setupCompleted = true,
                businessAddress = "Plot 12, Navrangpura, Ahmedabad 380009",
                pickupLatitude = 23.0365,
                pickupLongitude = 72.5611,
                operatorNumber = "+917490070723",
                kitchenStatus = KitchenStatus.OPEN,
                aiStatus = AiStatus.ACTIVE,
                porterAutomationEnabled = true,
                approvals = ApprovalPreferences(approveEveryOrder = false),
            )),
        )
        val orders = FakeOrders(clock)
        val conversations = FakeConversations(clock)
        val events = FakeEvents()
        val audit = FakeAudit()
        val menu = FakeMenu(*menuItems.toTypedArray())
        val notificationsRepo = FakeNotificationRepository(clock)
        val takeoverRepo = FakeTakeoverRepository()
        val paymentRepo = FakePaymentRepository(orders, clock)
        val messagingRepo = FakeMessagingRepo(clock)
        val legacyNotifier = object : OwnerNotifier { override fun alert(title: String, text: String) {} }
        val postedLocal = mutableListOf<OwnerNotification>()
        val localPoster = object : LocalNotificationPoster {
            override fun ensureChannels() {}
            override fun post(notification: OwnerNotification, prefs: com.sapnaskitchen.aiagent.domain.model.NotificationPreferences): Boolean {
                postedLocal += notification
                return true
            }
        }
        val pushTransport = object : PushTransport {
            override fun diagnostics() = FcmDiagnostics(false, null, "Not configured in test")
            override suspend fun send(notification: OwnerNotification) = PushDispatchResult.NotConfigured
        }
        val notificationEngine = OwnerNotificationEngine(localPoster, notificationsRepo, settings, audit, clock, pushTransport)
        val lifecycle = OrderLifecycle(orders, audit, clock, notificationEngine)
        val takeover = TakeoverCoordinator(conversations, takeoverRepo, orders, notificationEngine, audit, clock)
        val paymentWorkflow = PaymentWorkflowUseCases(paymentRepo, orders, messagingRepo, settings, audit, clock, notificationEngine, takeover)
        val createOrder = CreateManualOrderUseCase(orders, settings, audit, menu, clock)
        val http = HttpExecutor(OkHttpClient())
        val endpoints = IntegrationEndpoints()
        val geocoder = GeocodingClient(http, creds, endpoints)
        val porterClient = PorterBookingClient(http, creds, settings)
        val autoPorter = AutoPorterBooker(settings, orders, AdvanceToDeliveryUseCase(orders, settings, lifecycle), geocoder, porterClient, lifecycle, audit, legacyNotifier, clock, takeover, paymentWorkflow)
        val model = object : LanguageModel {
            override val name = "harness"
            override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession) =
                modelOverride?.understand(message, menu, session) ?: ModelResult.Understood(SimulatedLanguageModel.analyze(message, menu, session))
        }
        val agentRunner = AgentRunner(settings, conversations, menu, model, createOrder, SetPriorityRequestUseCase(orders, audit, clock), audit, legacyNotifier, clock, orders, takeover, notificationEngine)
        val chefCommands = ChefCommandHandler(settings, orders, lifecycle, events, audit, notificationEngine, takeover, autoPorter, paymentWorkflow, clock)
        val inbox = InboxProcessor(settings, conversations, orders, events, audit, lifecycle, agentRunner, legacyNotifier, null, autoPorter, chefCommands)
        val cloudClient = WhatsAppCloudClient(http, creds, settings, endpoints)
        val webhook = WhatsAppWebhookProcessor(settings, inbox, orders, conversations, lifecycle, events, audit, notificationEngine, takeover, autoPorter, paymentWorkflow, cloudClient, clock, chefCommands)
        val watchdog = WorkflowWatchdogRunner(orders, conversations, settings, notificationEngine, takeover, audit, clock)
    }

    @Test fun `payment screenshot never marks order Paid - gateway webhook required for Verified Turnover`() = runTest {
        val h = Harness()
        val created = h.createOrder(
            NewOrderRequest(
                customerName = "Asha",
                customerPhone = "+919876543210",
                deliveryAddress = "45 Satellite Road, Ahmedabad",
                items = listOf(line(THALI, 2)),
                deliveryFeePaise = 0,
                notes = "",
                customerConfirmed = true,
            ),
        ) as CreateManualOrderUseCase.Result.Created

        // 1. Screenshot submitted -> stays SCREENSHOT_SUBMITTED, NOT paid, turnover = 0
        assertEquals(ActionResult.Success, h.paymentWorkflow.submitScreenshotForReview(created.orderId, "UPI ref attached"))
        val afterShot = h.orders.getOrder(created.orderId)!!
        assertEquals(OrderPaymentStatus.SCREENSHOT_SUBMITTED, afterShot.paymentStatus)
        assertEquals(0L, afterShot.paidAmountPaise)
        assertEquals(0L, OrderRules.summarize(com.sapnaskitchen.aiagent.domain.model.ReportRange.TODAY, h.orders.orders.value).verifiedTurnoverPaise)

        // 2. Official gateway webhook verifies payment -> PAID_VERIFIED & counted in Verified Turnover
        val ordNum = afterShot.orderNumber
        val webhookJson = """{"event":"payment.captured","order_number":"$ordNum","transaction_id":"PAY_TX_9001","amount_paise":50000,"status":"CAPTURED"}"""
        assertEquals(ActionResult.Success, h.paymentWorkflow.processGatewayWebhookJson(webhookJson))
        val afterVerify = h.orders.getOrder(created.orderId)!!
        assertEquals(OrderPaymentStatus.PAID_VERIFIED, afterVerify.paymentStatus)
        assertEquals(50_000L, afterVerify.paidAmountPaise)
        assertEquals("PAY_TX_9001", afterVerify.paymentReference)
        assertEquals(50_000L, OrderRules.summarize(com.sapnaskitchen.aiagent.domain.model.ReportRange.TODAY, h.orders.orders.value).verifiedTurnoverPaise)
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.PAYMENT_RECEIVED_VERIFIED })

        // 3. Duplicate transaction ID is rejected
        val secondOrder = h.createOrder(
            NewOrderRequest(
                customerName = "Ravi",
                customerPhone = "+919825012345",
                deliveryAddress = "12 Vastrapur Road",
                items = listOf(line(THALI, 2)),
                deliveryFeePaise = 0,
                notes = "",
                customerConfirmed = true,
            ),
        ) as CreateManualOrderUseCase.Result.Created
        val dupResult = h.paymentWorkflow.verifyPayment(secondOrder.orderId, "PAY_TX_9001", 50_000L)
        assertTrue(dupResult is ActionResult.Blocked)
    }

    @Test fun `payment failure triggers PAYMENT_FAILED notification and AI Takeover incident`() = runTest {
        val h = Harness()
        val cid = h.conversations.findOrCreate("+919876543210", "Asha")
        val created = h.createOrder(
            NewOrderRequest("Asha", "+919876543210", "45 Satellite Road", listOf(line(THALI, 1)), 0, "", true, conversationId = cid),
        ) as CreateManualOrderUseCase.Result.Created
        h.paymentWorkflow.markPaymentFailed(created.orderId, "UPI timeout")
        assertEquals(OrderPaymentStatus.PAYMENT_FAILED, h.orders.getOrder(created.orderId)!!.paymentStatus)
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.PAYMENT_FAILED })
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.AI_TAKEOVER_ALERT })
        assertEquals(ConversationWorkflowState.NEEDS_HUMAN, h.conversations.getConversation(cid)!!.workflowState)
    }

    @Test fun `WhatsApp webhook dedupe, Chef ACCEPT-PREPARING-READY transitions, and notifications`() = runTest {
        val h = Harness()
        val created = h.createOrder(
            NewOrderRequest("Asha", "+919876543210", "45 Satellite Road, Ahmedabad", listOf(line(THALI, 1)), 0, "", true),
        ) as CreateManualOrderUseCase.Result.Created
        val num = h.orders.getOrder(created.orderId)!!.orderNumber

        fun chefPayload(wamid: String, body: String) = """
            {"object":"whatsapp_business_account","entry":[{"changes":[{"value":{
              "contacts":[{"wa_id":"917490070723","profile":{"name":"Chef"}}],
              "messages":[{"from":"917490070723","id":"$wamid","timestamp":"1765780000","type":"text","text":{"body":"$body"}}]
            }}]}]}
        """.trimIndent()

        // Duplicate wamid ignored cleanly
        val r1 = h.webhook.processWebhookPayload(chefPayload("wamid.chef.1", "ACCEPT $num"))
        val r1Dup = h.webhook.processWebhookPayload(chefPayload("wamid.chef.1", "ACCEPT $num"))
        assertTrue(r1 is WhatsAppWebhookProcessor.WebhookProcessResult.Processed)
        assertTrue(r1Dup is WhatsAppWebhookProcessor.WebhookProcessResult.DuplicateIgnored)
        assertEquals(OrderStatus.SENT_TO_KITCHEN, h.orders.getOrder(created.orderId)!!.status)
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF })

        // PREPARING
        h.webhook.processWebhookPayload(chefPayload("wamid.chef.2", "PREPARING $num"))
        assertEquals(OrderStatus.PREPARING, h.orders.getOrder(created.orderId)!!.status)
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.ORDER_PREPARATION_STARTED })

        // READY (Porter API unconfigured -> BOOKING_FAILED + notification, ORDER_READY emitted)
        h.webhook.processWebhookPayload(chefPayload("wamid.chef.3", "READY $num"))
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.ORDER_READY })
    }

    @Test fun `Human-in-the-loop takeover - 2 failed AI attempts locks AI until explicit resumeAi`() = runTest {
        val h = Harness(object : LanguageModel {
            override val name = "uncertain"
            override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession) =
                ModelResult.Understood(AiUnderstanding(AiIntent.OTHER, Lang.EN, confidence = 0.2))
        })
        val cid = h.conversations.findOrCreate("+919876543210", "Asha")
        val m1 = h.conversations.addMessage(cid, com.sapnaskitchen.aiagent.domain.model.MessageDirection.INCOMING, com.sapnaskitchen.aiagent.domain.model.MessageAuthor.CUSTOMER, MessageSource.MANUAL, "gibberish one")!!
        val out1 = h.agentRunner.onCustomerMessage(cid, "gibberish one", m1)
        assertTrue(out1 is AgentOutcome.Drafted) // Attempt #1 -> AI_UNCERTAIN

        val m2 = h.conversations.addMessage(cid, com.sapnaskitchen.aiagent.domain.model.MessageDirection.INCOMING, com.sapnaskitchen.aiagent.domain.model.MessageAuthor.CUSTOMER, MessageSource.MANUAL, "gibberish two")!!
        val out2 = h.agentRunner.onCustomerMessage(cid, "gibberish two", m2)
        assertTrue(out2 is AgentOutcome.Drafted)

        // Attempt #2 triggered NEEDS_HUMAN takeover + paused AI
        val convAfter = h.conversations.getConversation(cid)!!
        assertEquals(ConversationWorkflowState.NEEDS_HUMAN, convAfter.workflowState)
        assertTrue(convAfter.manualTakeover)
        assertEquals(1, h.takeoverRepo.items.value.size)

        // While human controls chat, AI is strictly blocked from responding
        val m3 = h.conversations.addMessage(cid, com.sapnaskitchen.aiagent.domain.model.MessageDirection.INCOMING, com.sapnaskitchen.aiagent.domain.model.MessageAuthor.CUSTOMER, MessageSource.MANUAL, "hello again")!!
        val out3 = h.agentRunner.onCustomerMessage(cid, "hello again", m3)
        assertTrue(out3 is AgentOutcome.Skipped)

        // Assign -> Take Over -> Waiting -> Resolve -> Explicit Resume AI
        assertEquals(ActionResult.Success, h.takeover.assignToAgent(cid, "Sapna"))
        assertEquals(ConversationWorkflowState.HUMAN_ASSIGNED, h.conversations.getConversation(cid)!!.workflowState)
        assertEquals(ActionResult.Success, h.takeover.takeOver(cid, "Owner"))
        assertEquals(ConversationWorkflowState.HUMAN_HANDLING, h.conversations.getConversation(cid)!!.workflowState)
        assertEquals(ActionResult.Success, h.takeover.markWaitingForCustomer(cid, "Owner"))
        assertEquals(ConversationWorkflowState.WAITING_FOR_CUSTOMER, h.conversations.getConversation(cid)!!.workflowState)
        assertEquals(ActionResult.Success, h.takeover.resolve(cid, "Owner"))
        assertEquals(ConversationWorkflowState.RESOLVED, h.takeoverRepo.items.value.single().state)
        assertEquals(ActionResult.Success, h.takeover.resumeAi(cid, "Owner"))
        val resumed = h.conversations.getConversation(cid)!!
        assertEquals(ConversationWorkflowState.AI_RESUMED, resumed.workflowState)
        assertTrue(resumed.canAiRespond)
    }

    @Test fun `duplicate takeover alerts suppressed and quiet hours only mute normal alerts`() = runTest {
        val h = Harness()
        val cid = h.conversations.findOrCreate("+919876543210", "Asha")
        val inc1 = h.takeover.triggerTakeover(cid, TakeoverReason.CUSTOMER_REQUESTED_HUMAN, "speak to owner", "get manager", "Greeting", "Call customer", incidentKey = "k1")
        val inc2 = h.takeover.triggerTakeover(cid, TakeoverReason.CUSTOMER_REQUESTED_HUMAN, "speak to owner", "get manager", "Greeting", "Call customer", incidentKey = "k1")
        assertEquals(inc1, inc2)
        assertEquals(1, h.takeoverRepo.items.value.size)
        assertEquals(2, h.takeoverRepo.items.value.single().escalatedCount)
        assertEquals(1, h.notificationsRepo.items.value.count { it.eventType == OwnerNotificationType.AI_TAKEOVER_ALERT })

        // Quiet hours spanning all day -> ordinary order alert is suppressed, CRITICAL takeover bypasses quiet hours
        h.settings.update {
            it.copy(notifications = it.notifications.copy(quietHoursEnabled = true, quietStartHour = 0, quietEndHour = 23, criticalBypassesQuietHours = true))
        }
        val created = h.createOrder(NewOrderRequest("Asha", "+919876543210", "45 Satellite Road", listOf(line(THALI, 1)), 0, "", true)) as CreateManualOrderUseCase.Result.Created
        h.lifecycle.transition(created.orderId, OrderStatus.SENT_TO_KITCHEN, "OPERATOR", "accepted")
        val acceptedNotif = h.notificationsRepo.items.value.first { it.eventType == OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF }
        assertEquals(NotificationDeliveryStatus.LOCAL_SUPPRESSED_QUIET, acceptedNotif.deliveryStatus)
    }

    @Test fun `watchdog flags delayed chef order and stuck AI_PROCESSING lock`() = runTest {
        val h = Harness()
        val cid = h.conversations.findOrCreate("+919876543210", "Asha")
        val created = h.createOrder(NewOrderRequest("Asha", "+919876543210", "45 Satellite Road", listOf(line(THALI, 1)), 0, "", true, conversationId = cid)) as CreateManualOrderUseCase.Result.Created
        h.conversations.setWorkflowStateOnly(cid, ConversationWorkflowState.AI_PROCESSING)
        h.clock.advanceMinutes(20) // Past 15m chef timeout & 2m AI timeout
        val summary = h.watchdog.runOnce()
        assertTrue(summary.delayedOrdersFlagged >= 1)
        assertTrue(summary.timedOutWorkflowsFlagged >= 1)
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.ORDER_PENDING_DELAYED })
        assertTrue(h.notificationsRepo.items.value.any { it.eventType == OwnerNotificationType.AI_TAKEOVER_ALERT })
    }

    @Test fun `chef commands never update the wrong customer's order`() = runTest {
        val h = Harness()
        val a = h.createOrder(NewOrderRequest("Asha", "+919876543210", "45 Satellite Road", listOf(line(THALI, 1)), 0, "", true)) as CreateManualOrderUseCase.Result.Created
        val b = h.createOrder(NewOrderRequest("Ravi", "+919825012345", "12 Vastrapur Road", listOf(line(KHICHDI, 2)), 0, "", true)) as CreateManualOrderUseCase.Result.Created
        val numA = h.orders.getOrder(a.orderId)!!.orderNumber

        // Two orders are waiting: a bare "ACCEPT" is ambiguous and must change nothing.
        val bare = h.webhook.handleChefWebhookCommand("ACCEPT")
        assertTrue(bare, bare.contains("not applied"))
        assertEquals(OrderStatus.CONFIRMED, h.orders.getOrder(a.orderId)!!.status)
        assertEquals(OrderStatus.CONFIRMED, h.orders.getOrder(b.orderId)!!.status)

        // "READY 9876543210" targets only Asha's order.
        h.webhook.handleChefWebhookCommand("ACCEPT 9876543210")
        h.webhook.handleChefWebhookCommand("PREPARING 9876543210")
        h.webhook.handleChefWebhookCommand("READY 9876543210")
        assertNotNull(h.orders.getOrder(a.orderId)!!.readyAt) // READY then on to the delivery step
        assertEquals(OrderStatus.CONFIRMED, h.orders.getOrder(b.orderId)!!.status)

        // Repeating READY for Asha's order (already past READY's eligible states) must not fall through to Ravi's.
        val again = h.webhook.handleChefWebhookCommand("ACCEPT $numA")
        assertTrue(again, again.contains("not applied"))
        assertEquals(OrderStatus.CONFIRMED, h.orders.getOrder(b.orderId)!!.status)
        assertTrue(h.notificationsRepo.items.value.any { it.title == "Chef reply needs you" })
    }

    /**
     * PART 9 end-to-end on the real production classes (in-memory storage). Every outside service is a clearly
     * labelled stand-in: WhatsApp = webhook payloads in sandbox mode, AI = offline simulator model,
     * Porter = local MockWebServer, payment = sandbox gateway webhook. Menu prices are TEST prices.
     */
    @Test fun `PART 9 end to end - WhatsApp order for 9876543210 through chef, Porter, payment and dashboard`() = runTest {
        val chickenDry = MenuItem(11, "Chicken Dry", "TEST PRICE", "Chicken", 10_000, isVeg = false, isAvailable = true, prepTimeMinutes = 30)
        val chickenTikka = MenuItem(12, "Chicken Tikka", "TEST PRICE", "Chicken", 20_000, isVeg = false, isAvailable = true, prepTimeMinutes = 30)
        val porter = MockWebServer().apply { start() }
        val h = Harness(
            menuItems = listOf(chickenDry, chickenTikka),
            tweak = { it.copy(
                businessAddress = OwnerSettings.OFFICIAL_ADDRESS,
                approvals = ApprovalPreferences(approveEveryOrder = false, approvePorterBooking = false),
            ) },
            creds = FakeCredentials(com.sapnaskitchen.aiagent.domain.model.CredentialKey.PORTER_API_KEY to "sandbox-key"),
        )
        h.settings.updateIntegrationConfig { it.copy(porterBaseUrl = porter.url("/").toString()) }
        h.messagingRepo.qrs.value = listOf(
            com.sapnaskitchen.aiagent.domain.model.PaymentQr(1, "Test UPI", "sapnaskitchen@testupi", "Sapna's Kitchen", "", "qr.png", "image/png", true, null, 0, 0),
        )
        val log = StringBuilder()
        fun customer(wamid: String, text: String) = """{"object":"whatsapp_business_account","entry":[{"changes":[{"value":{
            "contacts":[{"wa_id":"919876543210","profile":{"name":"Test Customer"}}],
            "messages":[{"from":"919876543210","id":"$wamid","timestamp":"1765780000","type":"text","text":{"body":"$text"}}]}}]}]}"""
        fun chef(wamid: String, text: String) = """{"object":"whatsapp_business_account","entry":[{"changes":[{"value":{
            "contacts":[{"wa_id":"917490070723","profile":{"name":"Chef"}}],
            "messages":[{"from":"917490070723","id":"$wamid","timestamp":"1765780000","type":"text","text":{"body":"$text"}}]}}]}]}"""
        suspend fun say(n: Int, text: String): String {
            h.webhook.processWebhookPayload(customer("wamid.cust.$n", text))
            val conv = h.conversations.findByPhone("+919876543210")!!
            val reply = h.conversations.getMessages(conv.id).last { it.direction == com.sapnaskitchen.aiagent.domain.model.MessageDirection.OUTGOING }.body
            log.append("CUSTOMER: $text\nAI: ${reply.replace("\n", " / ")}\n")
            return reply
        }

        // STEP 1-2: conversation
        assertTrue(say(1, "Hello").contains("Welcome to Sapna's Kitchen"))
        val menuReply = say(2, "Which chicken dishes do you have?")
        assertTrue(menuReply, menuReply.contains("Chicken Dry — ₹100") && menuReply.contains("Chicken Tikka — ₹200"))
        assertTrue("a question must not start an order", h.orders.orders.value.isEmpty())
        say(3, "I want 2 chicken dry and 1 chicken tikka")
        say(4, "make it 3 chicken dry")                       // quantity change
        say(5, "My name is Test Customer")
        val summary = say(6, "Address: 12 Test Street, Maninagar, Ahmedabad 380008")
        assertTrue(summary, summary.contains("3") && summary.contains("Chicken Dry") && summary.contains("₹500"))
        val confirmation = say(7, "yes")
        val order = h.orders.orders.value.single()
        log.append("ORDER: ${order.orderNumber} ${order.customerPhone} ${order.items.map { "${it.quantity}x ${it.name}" }} total=${order.totalPaise}\n")
        assertEquals("+919876543210", order.customerPhone)
        assertEquals(mapOf("Chicken Dry" to 3, "Chicken Tikka" to 1), order.items.associate { it.name to it.quantity })
        assertEquals(50_000L, order.totalPaise) // 3 × ₹100 + 1 × ₹200 (test prices)
        assertEquals(OrderStatus.CONFIRMED, order.status)
        assertTrue(confirmation, confirmation.isNotBlank())

        // STEP 3: chef ticket content
        val ticket = com.sapnaskitchen.aiagent.automation.messaging.ChefOrderTicket.format(order, h.settings.settings.first())
        log.append("CHEF TICKET:\n$ticket\n")
        listOf(order.orderNumber, "+91 98765 43210", "3× Chicken Dry", "1× Chicken Tikka", "Ordered:", "ACCEPT ${order.orderNumber}", "READY ${order.orderNumber}")
            .forEach { assertTrue("ticket misses $it", ticket.contains(it)) }

        // STEP 4-5: chef replies by WhatsApp, the READY one by the customer's number
        h.webhook.processWebhookPayload(chef("wamid.chef.a", "ACCEPT ${order.orderNumber}"))
        h.webhook.processWebhookPayload(chef("wamid.chef.p", "PREPARING ${order.orderNumber}"))
        assertEquals(OrderStatus.PREPARING, h.orders.getOrder(order.id)!!.status)
        porter.enqueue(okhttp3.mockwebserver.MockResponse().setResponseCode(200)
            .setBody("""{"order_id":"CRN-SANDBOX-1","tracking_url":"https://sandbox.invalid/track/CRN-SANDBOX-1"}"""))
        h.webhook.processWebhookPayload(chef("wamid.chef.r", "READY 9876543210"))
        val afterReady = h.orders.getOrder(order.id)!!
        assertNotNull(afterReady.readyAt)
        // STEP 6-7: no drop coordinates yet → waits for the agent to confirm the customer's location
        assertEquals(OrderStatus.LOCATION_VALIDATION, afterReady.status)
        assertEquals(ActionResult.Success, com.sapnaskitchen.aiagent.domain.usecase.ConfirmDropLocationUseCase(h.orders, h.settings, h.lifecycle)(order.id, 23.0, 72.6))

        // STEP 8: Porter booking through the (mock) API
        val booked = h.autoPorter.bookOnReady(order.id)
        assertTrue(booked.toString(), booked is AutoBookOutcome.Booked)
        val req = porter.takeRequest()
        assertTrue(req.body.readUtf8().contains("Maninagar East"))
        val afterBook = h.orders.getOrder(order.id)!!
        assertEquals(OrderStatus.BOOKED, afterBook.status)
        assertEquals("CRN-SANDBOX-1", afterBook.delivery!!.porterReference)
        assertEquals("https://sandbox.invalid/track/CRN-SANDBOX-1", afterBook.delivery!!.trackingUrl)

        // STEP 9: payment request tied to this order and amount
        val qr = h.paymentRepo.records.value.single { it.orderId == order.id }
        log.append("PAYMENT QR: ${qr.qrPayload}\n")
        assertTrue(qr.qrPayload!!.contains("am=500.00") && qr.qrPayload!!.contains("tr=${order.orderNumber}"))
        assertEquals(com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.QR_SENT, afterBook.paymentStatus)
        assertEquals(0L, OrderRules.summarize(com.sapnaskitchen.aiagent.domain.model.ReportRange.TODAY, h.orders.orders.value).verifiedTurnoverPaise)

        // STEP 10-12: sandbox gateway confirms payment
        val pay = """{"order_number":"${order.orderNumber}","transaction_id":"SANDBOX_TX_1","amount_paise":50000,"status":"CAPTURED"}"""
        assertEquals(ActionResult.Success, h.paymentWorkflow.processGatewayWebhookJson(pay, com.sapnaskitchen.aiagent.domain.model.PaymentMethod.SANDBOX_SIMULATED, "SANDBOX_TEST"))
        val paid = h.orders.getOrder(order.id)!!
        assertEquals(com.sapnaskitchen.aiagent.domain.model.OrderPaymentStatus.PAID_VERIFIED, paid.paymentStatus)
        assertEquals("SANDBOX_TX_1", paid.paymentReference)
        // Duplicate webhook delivery of the same transaction is refused.
        assertTrue(h.paymentWorkflow.processGatewayWebhookJson(pay) is ActionResult.Blocked)

        // STEP 13: dashboard numbers
        val today = OrderRules.summarize(com.sapnaskitchen.aiagent.domain.model.ReportRange.TODAY, h.orders.orders.value)
        assertEquals(50_000L, today.verifiedTurnoverPaise)
        assertEquals(1, today.paidOrders)

        // STEP 14 / Part 6: owner notifications carry order ID and customer number
        val types = h.notificationsRepo.items.value.map { it.eventType }.toSet()
        listOf(OwnerNotificationType.ORDER_ACCEPTED_BY_CHEF, OwnerNotificationType.ORDER_PREPARATION_STARTED, OwnerNotificationType.ORDER_READY,
            OwnerNotificationType.PORTER_BOOKING_CONFIRMED, OwnerNotificationType.PAYMENT_RECEIVED_VERIFIED)
            .forEach { assertTrue("missing notification $it in $types", it in types) }
        h.notificationsRepo.items.value.filter { it.orderNumber == order.orderNumber }.forEach {
            assertEquals("+919876543210", it.customerPhone)
        }
        log.append("NOTIFICATIONS: " + h.notificationsRepo.items.value.joinToString { "${it.eventType}(${it.orderNumber},${it.customerPhone})" } + "\n")
        println("=== PART 9 E2E TRANSCRIPT ===\n$log=== END ===")
        porter.shutdown()
    }

    @Test fun `PART 2 and 7 - unavailable dish, unknown dish, human request, takeover and explicit resume`() = runTest {
        val chickenDry = MenuItem(11, "Chicken Dry", "TEST PRICE", "Chicken", 10_000, isVeg = false, isAvailable = true, prepTimeMinutes = 30)
        val chickenTikka = MenuItem(12, "Chicken Tikka", "TEST PRICE", "Chicken", 20_000, isVeg = false, isAvailable = false, prepTimeMinutes = 30)
        val h = Harness(menuItems = listOf(chickenDry, chickenTikka))
        val cid = h.conversations.findOrCreate("+919876543210", "Test Customer")
        suspend fun say(text: String): AgentOutcome {
            val mid = h.conversations.addMessage(cid, com.sapnaskitchen.aiagent.domain.model.MessageDirection.INCOMING,
                com.sapnaskitchen.aiagent.domain.model.MessageAuthor.CUSTOMER, MessageSource.MANUAL, text)!!
            return h.agentRunner.onCustomerMessage(cid, text, mid)
        }
        fun lastReply() = h.conversations.messages.value.last { it.direction == com.sapnaskitchen.aiagent.domain.model.MessageDirection.OUTGOING }.body

        say("I want 1 chicken tikka")
        assertTrue(lastReply(), lastReply().contains("Chicken Tikka is not available"))
        say("I want 2 mutton biryani")
        assertTrue(lastReply(), lastReply().contains("not on our menu") || lastReply().contains("didn't quite understand"))
        assertTrue(h.orders.orders.value.isEmpty())

        // Customer asks for a person → NEEDS_HUMAN, AI paused, critical alert with full context.
        say("Please let me talk to the owner")
        val conv = h.conversations.getConversation(cid)!!
        assertEquals(ConversationWorkflowState.NEEDS_HUMAN, conv.workflowState)
        val alert = h.notificationsRepo.items.value.last { it.eventType == OwnerNotificationType.AI_TAKEOVER_ALERT }
        assertEquals("+919876543210", alert.customerPhone)
        assertEquals("Please let me talk to the owner", alert.lastCustomerMessage)
        assertTrue(alert.takeoverReason.orEmpty().isNotBlank())
        assertTrue(alert.lastCompletedStep.orEmpty().isNotBlank())
        val incident = h.takeoverRepo.items.value.single()
        assertEquals(TakeoverReason.CUSTOMER_REQUESTED_HUMAN, incident.reason)

        // While a human handles it, the AI stays silent.
        assertEquals(ActionResult.Success, h.takeover.takeOver(cid, "Owner"))
        assertTrue(say("hello?") is AgentOutcome.Skipped)
        assertEquals(ActionResult.Success, h.takeover.resolve(cid, "Owner"))
        assertTrue("resolving alone must not resume the AI", say("thanks") is AgentOutcome.Skipped)
        assertEquals(ActionResult.Success, h.takeover.resumeAi(cid, "Owner"))
        assertTrue(say("I want 1 chicken dry") is AgentOutcome.Drafted)
        assertTrue(lastReply(), lastReply().contains("1 × Chicken Dry"))
    }

    @Test fun `PART 7 - human request is not swallowed while AI is paused`() = runTest {
        val h = Harness(tweak = { it.copy(aiStatus = AiStatus.PAUSED) })
        val cid = h.conversations.findOrCreate("+919876543210", "Test Customer")
        suspend fun say(text: String): AgentOutcome {
            val mid = h.conversations.addMessage(cid, com.sapnaskitchen.aiagent.domain.model.MessageDirection.INCOMING,
                com.sapnaskitchen.aiagent.domain.model.MessageAuthor.CUSTOMER, MessageSource.MANUAL, text)!!
            return h.agentRunner.onCustomerMessage(cid, text, mid)
        }
        // An ordinary message while AI is paused: nothing is drafted and no incident is opened.
        assertTrue(say("hello") is AgentOutcome.Skipped)
        assertTrue(h.takeoverRepo.items.value.isEmpty())

        // An explicit request for a person opens an incident and alerts the owner, with no AI reply.
        val out = say("I want to speak to a human please")
        assertTrue(out is AgentOutcome.Skipped)
        assertEquals(TakeoverReason.CUSTOMER_REQUESTED_HUMAN, h.takeoverRepo.items.value.single().reason)
        assertEquals(ConversationWorkflowState.NEEDS_HUMAN, h.conversations.getConversation(cid)!!.workflowState)
        val alert = h.notificationsRepo.items.value.last { it.eventType == OwnerNotificationType.AI_TAKEOVER_ALERT }
        assertEquals("+919876543210", alert.customerPhone)
        assertTrue(h.conversations.messages.value.none { it.direction == com.sapnaskitchen.aiagent.domain.model.MessageDirection.OUTGOING })

        // Asking again while a human already holds the chat does not open a second incident.
        assertEquals(ActionResult.Success, h.takeover.takeOver(cid, "Owner"))
        say("hello? human please")
        assertEquals(1, h.takeoverRepo.items.value.size)
    }
}
