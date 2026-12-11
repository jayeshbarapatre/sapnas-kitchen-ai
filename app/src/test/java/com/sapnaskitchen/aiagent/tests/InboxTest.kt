package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.AgentStage
import com.sapnaskitchen.aiagent.ai.LanguageModel
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.SimulatedLanguageModel
import com.sapnaskitchen.aiagent.automation.AgentOutcome
import com.sapnaskitchen.aiagent.automation.AgentRunner
import com.sapnaskitchen.aiagent.automation.ChatActions
import com.sapnaskitchen.aiagent.automation.InboxProcessor
import com.sapnaskitchen.aiagent.automation.InboxResult
import com.sapnaskitchen.aiagent.automation.IncomingMessage
import com.sapnaskitchen.aiagent.automation.KitchenCommandParser
import com.sapnaskitchen.aiagent.automation.OwnerNotifier
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.AutomationEventStatus
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.MessageAuthor
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderSource
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OutgoingState
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.SendLockHolder
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InboxTest {
    private val base = OwnerSettings(
        setupCompleted = true, businessAddress = "Sapna's Kitchen, Navrangpura, Ahmedabad 380009",
        kitchenStatus = KitchenStatus.OPEN, aiStatus = AiStatus.ACTIVE, whatsAppCaptureEnabled = true,
        approvals = ApprovalPreferences(approveEveryOrder = false), operatorNumber = "+919999900000",
        kitchenCommandsEnabled = true,
    )

    private class Env(s: OwnerSettings, model: LanguageModel = SimModel()) {
        val clock = TestClock()
        val settings = FakeSettingsRepository(s)
        val conversations = FakeConversations(clock)
        val orders = FakeOrders(clock)
        val events = FakeEvents()
        val audit = FakeAudit()
        val menu = FakeMenu(THALI, KHICHDI, DHOKLA)
        val alerts = mutableListOf<String>()
        val notifier = object : OwnerNotifier { override fun alert(title: String, text: String) { alerts += "$title: $text" } }
        val lifecycle = OrderLifecycle(orders, audit, clock)
        val create = CreateManualOrderUseCase(orders, settings, audit, menu, clock)
        val runner = AgentRunner(settings, conversations, menu, model, create, SetPriorityRequestUseCase(orders, audit, clock), audit, notifier, clock)
        val inbox = InboxProcessor(settings, conversations, orders, events, audit, lifecycle, runner, notifier)
        val chat = ChatActions(conversations, audit, inbox, clock)
        var t = 1L
        suspend fun msg(title: String, text: String) = inbox.process(IncomingMessage(title, text, t++, MessageSource.NOTIFICATION))
        fun drafts() = conversations.messages.value.filter { it.author == MessageAuthor.AI }
    }

    private class SimModel : LanguageModel {
        override val name = "sim"
        override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession) =
            ModelResult.Understood(SimulatedLanguageModel.analyze(message, menu, session))
    }

    private val customer = "+91 98765 43210"

    @Test fun `capture off means nothing is stored`() = runTest {
        val e = Env(base.copy(whatsAppCaptureEnabled = false))
        assertEquals(InboxResult.CaptureDisabled, e.msg(customer, "Hi"))
        assertTrue(e.conversations.conversations.value.isEmpty())
    }

    @Test fun `repeated notification is stored once`() = runTest {
        val e = Env(base)
        val m = IncomingMessage(customer, "Hi", 5, MessageSource.NOTIFICATION)
        assertTrue(e.inbox.process(m) is InboxResult.Stored)
        assertEquals(InboxResult.Duplicate, e.inbox.process(m))
        assertEquals(1, e.conversations.messages.value.count { it.author == MessageAuthor.CUSTOMER })
    }

    @Test fun `full whatsapp conversation creates one order only after yes and replies stay drafts`() = runTest {
        val e = Env(base)
        e.msg(customer, "Hi")
        e.msg(customer, "mujhe 2 thali chahiye")
        e.msg(customer, "Asha")
        e.msg(customer, "45 Satellite Road, Ahmedabad 380015")
        assertTrue(e.orders.orders.value.isEmpty())
        e.msg(customer, "haan")
        val order = e.orders.orders.value.single()
        assertEquals(OrderSource.WHATSAPP, order.source)
        assertEquals(50_000L, order.items.sumOf { it.lineTotalPaise })
        assertEquals(OrderStatus.CONFIRMED, order.status)
        assertTrue(e.drafts().all { it.outgoingState == OutgoingState.DRAFT })
        assertEquals(5, e.drafts().size)
        // A repeated "yes" does not create a second order.
        e.msg(customer, "yes")
        assertEquals(1, e.orders.orders.value.size)
    }

    @Test fun `gates - paused AI, takeover and owner lock all stop the agent`() = runTest {
        val paused = Env(base.copy(aiStatus = AiStatus.PAUSED))
        val r = paused.msg(customer, "Hi") as InboxResult.Stored
        assertTrue(r.agent is AgentOutcome.Skipped)
        assertTrue(paused.drafts().isEmpty())

        val e = Env(base)
        val id = (e.msg(customer, "Hi") as InboxResult.Stored).conversationId
        e.chat.takeOver(id)
        assertEquals(AgentOutcome.Skipped("Owner has taken over this chat"), (e.msg(customer, "2 thali") as InboxResult.Stored).agent)
        e.chat.resumeAi(id)
        e.chat.ownerTyping(id)
        assertEquals(AgentOutcome.Skipped("Owner is replying"), (e.msg(customer, "2 thali") as InboxResult.Stored).agent)
        e.clock.time += ChatActions.OWNER_LOCK_MS + 1
        assertTrue((e.msg(customer, "2 thali") as InboxResult.Stored).agent is AgentOutcome.Drafted)
        assertEquals(SendLockHolder.NONE, e.conversations.getConversation(id)!!.lockHeldBy(e.clock.now()))
    }

    @Test fun `owner reply takes over and is a draft until handed to whatsapp`() = runTest {
        val e = Env(base)
        val id = (e.msg(customer, "Hi") as InboxResult.Stored).conversationId
        val mid = e.chat.ownerReply(id, "Hello from Sapna")!!
        assertTrue(e.conversations.getConversation(id)!!.manualTakeover)
        e.chat.markHandedOff(mid)
        assertEquals(OutgoingState.HANDED_TO_WHATSAPP, e.conversations.messages.value.first { it.id == mid }.outgoingState)
    }

    @Test fun `complaint escalates and alerts owner`() = runTest {
        val e = Env(base)
        val id = (e.msg(customer, "food was cold, worst") as InboxResult.Stored).conversationId
        assertTrue(e.conversations.getConversation(id)!!.manualTakeover)
        assertTrue(e.alerts.isNotEmpty())
    }

    @Test fun `model failure produces no reply`() = runTest {
        val failing = object : LanguageModel {
            override val name = "x"
            override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession) = ModelResult.Failed("HTTP 500")
        }
        val e = Env(base, failing)
        val r = e.msg(customer, "Hi") as InboxResult.Stored
        assertTrue(r.agent is AgentOutcome.Failed)
        assertTrue(e.drafts().isEmpty())
        assertTrue(e.alerts.isNotEmpty())
    }

    @Test fun `unknown-number contact never gets an order`() = runTest {
        val e = Env(base)
        listOf("2 thali", "Asha", "45 Satellite Road, Ahmedabad 380015", "yes").forEach { e.msg("Asha Ben", it) }
        assertTrue(e.orders.orders.value.isEmpty())
        assertTrue(e.conversations.conversations.value.single().manualTakeover)
    }

    // ---------- Kitchen READY commands ----------

    private suspend fun Env.confirmedOrder(phone: String = "9876543210"): Long {
        val r = create(NewOrderRequest("Asha", phone, "45 Satellite Road, Ahmedabad 380015", listOf(line(THALI, 1)), 0, ""))
        return (r as CreateManualOrderUseCase.Result.Created).orderId
    }

    @Test fun `parser`() {
        assertEquals(KitchenCommandParser.Command.ReadyByPhone("+919876543210"), KitchenCommandParser.parse("98765 43210 READY"))
        assertEquals(KitchenCommandParser.Command.ReadyByPhone("+919876543210"), KitchenCommandParser.parse("ready +91 9876543210"))
        assertEquals(KitchenCommandParser.Command.ReadyByOrderNumber("SK-0012"), KitchenCommandParser.parse("SK-0012 ready"))
        assertNull(KitchenCommandParser.parse("is the thali ready?"))
        assertNull(KitchenCommandParser.parse("12345 READY"))
    }

    @Test fun `operator READY marks the single matching order and never books delivery`() = runTest {
        val e = Env(base)
        val id = e.confirmedOrder()
        val r = e.msg("+91 99999 00000", "9876543210 READY") as InboxResult.CommandHandled
        assertEquals(AutomationEventStatus.PROCESSED, r.status)
        assertEquals(OrderStatus.READY, e.orders.getOrder(id)!!.status)
        assertTrue(e.orders.orders.value.single().deliveries.isEmpty())
        // operator messages are not stored as customer chats
        assertTrue(e.conversations.conversations.value.isEmpty())
        // the same notification again is ignored
        assertEquals(InboxResult.Duplicate, e.inbox.process(IncomingMessage("+91 99999 00000", "9876543210 READY", 1, MessageSource.NOTIFICATION)))
    }

    @Test fun `READY from a non-operator is just a customer message`() = runTest {
        val e = Env(base)
        val id = e.confirmedOrder()
        assertTrue(e.msg(customer, "9876543210 READY") is InboxResult.Stored)
        assertEquals(OrderStatus.CONFIRMED, e.orders.getOrder(id)!!.status)
    }

    @Test fun `ambiguous or unmatched READY changes nothing and alerts`() = runTest {
        val e = Env(base)
        e.confirmedOrder(); e.clock.time += 3_600_000; e.create(NewOrderRequest("Asha", "9876543210", "45 Satellite Road, Ahmedabad 380015",
            listOf(line(KHICHDI, 1)), 0, ""))
        val r = e.msg("+91 99999 00000", "9876543210 READY") as InboxResult.CommandHandled
        assertEquals(AutomationEventStatus.NEEDS_REVIEW, r.status)
        assertTrue(e.orders.orders.value.none { it.status == OrderStatus.READY })
        val r2 = e.msg("+91 99999 00000", "9123456789 READY") as InboxResult.CommandHandled
        assertEquals(AutomationEventStatus.REJECTED, r2.status)
        assertEquals(2, e.alerts.size)
    }

    @Test fun `commands disabled are ignored`() = runTest {
        val e = Env(base.copy(kitchenCommandsEnabled = false))
        val id = e.confirmedOrder()
        val r = e.msg("+91 99999 00000", "9876543210 READY") as InboxResult.CommandHandled
        assertEquals(AutomationEventStatus.IGNORED, r.status)
        assertEquals(OrderStatus.CONFIRMED, e.orders.getOrder(id)!!.status)
    }

    @Test fun `operator by contact name`() = runTest {
        val e = Env(base.copy(operatorDisplayName = "Kitchen Raju"))
        val id = e.confirmedOrder()
        e.msg("Kitchen Raju", "9876543210 ready")
        assertEquals(OrderStatus.READY, e.orders.getOrder(id)!!.status)
        assertEquals(AgentStage.IDLE, AgentSession().stage)
    }
}

class RecoveryTest {
    @org.junit.Test fun `reboot pauses AI, flags uncertain bookings, never opens kitchen`() = kotlinx.coroutines.test.runTest {
        val clock = TestClock()
        val orders = FakeOrders(clock)
        val audit = FakeAudit()
        val settings = FakeSettingsRepository(OwnerSettings(setupCompleted = true, kitchenStatus = KitchenStatus.CLOSED, aiStatus = AiStatus.ACTIVE,
            approvals = ApprovalPreferences(approveEveryOrder = false)))
        val lifecycle = OrderLifecycle(orders, audit, clock)
        val create = CreateManualOrderUseCase(orders, settings, audit, FakeMenu(THALI), clock)
        settings.update { it.copy(kitchenStatus = KitchenStatus.OPEN) }
        create(NewOrderRequest("Asha", "9876543210", "45 Satellite Road, Ahmedabad 380015", listOf(line(THALI, 1)), 0, ""))
        settings.update { it.copy(kitchenStatus = KitchenStatus.CLOSED) }
        val o = orders.orders.value.single()
        orders.saveOrder(o.copy(status = OrderStatus.BOOKING_IN_PROGRESS))
        val alerts = mutableListOf<String>()
        val r = com.sapnaskitchen.aiagent.automation.StartupRecovery(settings, orders, lifecycle, audit,
            object : OwnerNotifier { override fun alert(title: String, text: String) { alerts += text } }).run(afterReboot = true)
        assertTrue(r.aiPaused)
        assertEquals(AiStatus.PAUSED, settings.state.value.aiStatus)
        assertEquals(KitchenStatus.CLOSED, settings.state.value.kitchenStatus)
        assertEquals(OrderStatus.NEEDS_MANUAL_REVIEW, orders.getOrder(o.id)!!.status)
        assertEquals(1, alerts.size)
    }
}
