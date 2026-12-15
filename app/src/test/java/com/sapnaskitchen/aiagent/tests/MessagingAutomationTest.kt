package com.sapnaskitchen.aiagent.tests

import com.sapnaskitchen.aiagent.ai.AgentSession
import com.sapnaskitchen.aiagent.ai.LanguageModel
import com.sapnaskitchen.aiagent.ai.ModelResult
import com.sapnaskitchen.aiagent.ai.SimulatedLanguageModel
import com.sapnaskitchen.aiagent.automation.AgentRunner
import com.sapnaskitchen.aiagent.automation.InboxProcessor
import com.sapnaskitchen.aiagent.automation.IncomingMessage
import com.sapnaskitchen.aiagent.automation.OwnerNotifier
import com.sapnaskitchen.aiagent.automation.messaging.AutomationOutcome
import com.sapnaskitchen.aiagent.automation.messaging.MenuIntentDetector
import com.sapnaskitchen.aiagent.automation.messaging.MessagingAutomation
import com.sapnaskitchen.aiagent.automation.messaging.OrderAutomationWatcher
import com.sapnaskitchen.aiagent.automation.messaging.TrackingUrls
import com.sapnaskitchen.aiagent.core.result.ActionResult
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.domain.model.AiStatus
import com.sapnaskitchen.aiagent.domain.model.ApprovalPreferences
import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import com.sapnaskitchen.aiagent.domain.model.CredentialKey
import com.sapnaskitchen.aiagent.domain.model.IntegrationConfig
import com.sapnaskitchen.aiagent.domain.model.KitchenStatus
import com.sapnaskitchen.aiagent.domain.model.MenuDocument
import com.sapnaskitchen.aiagent.domain.model.MenuItem
import com.sapnaskitchen.aiagent.domain.model.MessageSource
import com.sapnaskitchen.aiagent.domain.model.MessagingAutomationSettings
import com.sapnaskitchen.aiagent.domain.model.NewOrderRequest
import com.sapnaskitchen.aiagent.domain.model.OrderStatus
import com.sapnaskitchen.aiagent.domain.model.OwnerSettings
import com.sapnaskitchen.aiagent.domain.model.PaymentQr
import com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
import com.sapnaskitchen.aiagent.domain.usecase.AdvanceToDeliveryUseCase
import com.sapnaskitchen.aiagent.domain.usecase.CreateManualOrderUseCase
import com.sapnaskitchen.aiagent.domain.usecase.MarkBookingFailedUseCase
import com.sapnaskitchen.aiagent.domain.usecase.OrderLifecycle
import com.sapnaskitchen.aiagent.domain.usecase.RecordManualPorterBookingUseCase
import com.sapnaskitchen.aiagent.domain.usecase.SetPriorityRequestUseCase
import com.sapnaskitchen.aiagent.integrations.common.HttpExecutor
import com.sapnaskitchen.aiagent.integrations.common.IntegrationEndpoints
import com.sapnaskitchen.aiagent.integrations.whatsapp.HandoffKind
import com.sapnaskitchen.aiagent.integrations.whatsapp.ManualSendHandoff
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppCloudClient
import com.sapnaskitchen.aiagent.integrations.whatsapp.WhatsAppSendResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** In-memory MessagingRepository with the same dedupe semantics as the Room unique index. */
class FakeMessagingRepo(private val clock: Clock) : MessagingRepository {
    val messages = MutableStateFlow<List<AutoMessage>>(emptyList())
    val menus = MutableStateFlow<List<MenuDocument>>(emptyList())
    val qrs = MutableStateFlow<List<PaymentQr>>(emptyList())
    val files = mutableMapOf<String, ByteArray>()
    private var nextMsg = 1L
    private var nextDoc = 1L

    override fun observeMessages(limit: Int): Flow<List<AutoMessage>> = messages
    override fun observeMessagesForOrder(orderId: Long) = messages.map { l -> l.filter { it.orderId == orderId } }
    override suspend fun insertMessage(m: AutoMessage): Long? {
        if (messages.value.any { it.dedupeKey == m.dedupeKey }) return null
        val id = nextMsg++
        messages.value = messages.value + m.copy(id = id)
        return id
    }
    override suspend fun updateMessage(m: AutoMessage) { messages.value = messages.value.map { if (it.id == m.id) m else it } }
    override suspend fun getMessage(id: Long) = messages.value.firstOrNull { it.id == id }
    override suspend fun findByKey(key: String) = messages.value.firstOrNull { it.dedupeKey == key }
    override suspend fun retryable() = messages.value.filter {
        it.status == AutoMessageStatus.PENDING || it.status == AutoMessageStatus.RETRYING || (it.status == AutoMessageStatus.FAILED && it.networkError)
    }
    override suspend fun lastSent(type: AutoMessageType, phone: String) =
        messages.value.filter { it.type == type && it.customerPhone == phone && it.status.delivered }.maxByOrNull { it.createdAt }
    override suspend fun messagesForOrder(type: AutoMessageType, orderId: Long) = messages.value.filter { it.type == type && it.orderId == orderId }

    override fun observeMenuDocuments(): Flow<List<MenuDocument>> = menus
    override suspend fun getMenuDocument(id: Long) = menus.value.firstOrNull { it.id == id }
    override suspend fun activeMenuDocument() = menus.value.firstOrNull { it.active }
    override suspend fun addMenuDocument(title: String, mimeType: String, bytes: ByteArray, activate: Boolean): Long {
        val id = nextDoc++
        val name = "m$id-${clock.now()}"
        files[name] = bytes
        if (activate) menus.value = menus.value.map { it.copy(active = false) }
        menus.value = menus.value + MenuDocument(
            id, title,
            if (mimeType == "application/pdf") com.sapnaskitchen.aiagent.domain.model.MenuDocumentKind.PDF
            else com.sapnaskitchen.aiagent.domain.model.MenuDocumentKind.IMAGE,
            name, mimeType, bytes.size.toLong(), activate, clock.now(), clock.now(),
        )
        return id
    }
    override suspend fun replaceMenuDocumentFile(id: Long, mimeType: String, bytes: ByteArray) {
        val name = "m$id-r${clock.now()}"
        files[name] = bytes
        menus.value = menus.value.map { if (it.id == id) { files.remove(it.fileName); it.copy(fileName = name, mimeType = mimeType) } else it }
    }
    override suspend fun renameMenuDocument(id: Long, title: String) { menus.value = menus.value.map { if (it.id == id) it.copy(title = title) else it } }
    override suspend fun activateMenuDocument(id: Long) { menus.value = menus.value.map { it.copy(active = it.id == id) } }
    override suspend fun deleteMenuDocument(id: Long) {
        menus.value.firstOrNull { it.id == id }?.let { files.remove(it.fileName) }
        menus.value = menus.value.filterNot { it.id == id }
    }

    override fun observeQrs(): Flow<List<PaymentQr>> = qrs
    override suspend fun getQr(id: Long) = qrs.value.firstOrNull { it.id == id }
    override suspend fun activeQr() = qrs.value.firstOrNull { it.active }
    override suspend fun addQr(label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?, mimeType: String, bytes: ByteArray, activate: Boolean): Long {
        val id = nextDoc++
        val name = "q$id"
        files[name] = bytes
        if (activate) qrs.value = qrs.value.map { it.copy(active = false) }
        qrs.value = qrs.value + PaymentQr(id, label, upiId, payeeName, notes, name, mimeType, activate, validUntil, clock.now(), clock.now())
        return id
    }
    override suspend fun updateQrDetails(id: Long, label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?) {
        qrs.value = qrs.value.map { if (it.id == id) it.copy(label = label, upiId = upiId, payeeName = payeeName, notes = notes, validUntil = validUntil) else it }
    }
    override suspend fun replaceQrImage(id: Long, mimeType: String, bytes: ByteArray) {
        val name = "q$id-r${clock.now()}"
        files[name] = bytes
        qrs.value = qrs.value.map { if (it.id == id) { files.remove(it.fileName); it.copy(fileName = name, mimeType = mimeType) } else it }
    }
    override suspend fun activateQr(id: Long) { qrs.value = qrs.value.map { it.copy(active = it.id == id) } }
    override suspend fun deactivateQr(id: Long) { qrs.value = qrs.value.map { if (it.id == id) it.copy(active = false) else it } }
    override suspend fun deleteQr(id: Long) {
        qrs.value.firstOrNull { it.id == id }?.let { files.remove(it.fileName) }
        qrs.value = qrs.value.filterNot { it.id == id }
    }
    override suspend fun readMenuFile(doc: MenuDocument) = files[doc.fileName]
    override suspend fun readQrFile(qr: PaymentQr) = files[qr.fileName]
}

class RecordingHandoff : ManualSendHandoff {
    data class Offered(val kind: HandoffKind, val id: Long, val customerName: String, val title: String, val preview: String)
    val offered = mutableListOf<Offered>()
    override fun offer(kind: HandoffKind, id: Long, customerName: String, title: String, preview: String) {
        offered += Offered(kind, id, customerName, title, preview)
    }
}

class MessagingAutomationTest {
    private val settingsBase = OwnerSettings(
        setupCompleted = true, businessAddress = "Sapna's Kitchen, Navrangpura, Ahmedabad 380009",
        kitchenStatus = KitchenStatus.OPEN, aiStatus = AiStatus.ACTIVE, whatsAppCaptureEnabled = true,
        approvals = ApprovalPreferences(approveEveryOrder = false),
        messaging = MessagingAutomationSettings(
            menuAutoReplyEnabled = true, paymentQrAutoSendEnabled = true, trackingLinkAutoSendEnabled = true,
            menuEnabledAt = 0, paymentQrEnabledAt = 0, trackingEnabledAt = 0,
        ),
    )

    private class SimModel : LanguageModel {
        override val name = "sim"
        override suspend fun understand(message: String, menu: List<MenuItem>, session: AgentSession) =
            ModelResult.Understood(SimulatedLanguageModel.analyze(message, menu, session))
    }

    private class Env(s: OwnerSettings) {
        val clock = TestClock()
        val settings = FakeSettingsRepository(s)
        val conversations = FakeConversations(clock)
        val orders = FakeOrders(clock)
        val events = FakeEvents()
        val audit = FakeAudit()
        val menu = FakeMenu(THALI, KHICHDI, DHOKLA)
        val alerts = mutableListOf<String>()
        val notifier = object : OwnerNotifier { override fun alert(title: String, text: String) { alerts += "$title: $text" } }
        val repo = FakeMessagingRepo(clock)
        val handoff = RecordingHandoff()
        var retriesScheduled = 0
        val automation = MessagingAutomation(repo, handoff, settings, orders, conversations, events, audit, notifier, { retriesScheduled++ }, clock)
        val lifecycle = OrderLifecycle(orders, audit, clock)
        val create = CreateManualOrderUseCase(orders, settings, audit, menu, clock)
        val runner = AgentRunner(settings, conversations, menu, SimModel(), create, SetPriorityRequestUseCase(orders, audit, clock), audit, notifier, clock)
        val inbox = InboxProcessor(settings, conversations, orders, events, audit, lifecycle, runner, notifier, automation)
        val book = RecordManualPorterBookingUseCase(orders, audit, clock, settings, lifecycle)
        val advance = AdvanceToDeliveryUseCase(orders, settings, lifecycle)
        val watcher = OrderAutomationWatcher(orders, settings, automation)
        var t = 1L
        suspend fun msg(title: String, text: String) = inbox.process(IncomingMessage(title, text, t++, MessageSource.NOTIFICATION))
        fun sentOf(type: AutoMessageType) = repo.messages.value.filter { it.type == type }
    }

    private fun TestScope.env(s: OwnerSettings = settingsBase): Env = Env(s).also { it.watcher.start(backgroundScope) }

    private val asha = "+91 98765 43210"
    private val ashaE164 = "+919876543210"
    private val menuV1 = "MENU-V1".toByteArray()
    private val qrV1 = "QR-V1".toByteArray()

    private fun order(phone: String = "9876543210", name: String = "Asha") = NewOrderRequest(
        customerName = name, customerPhone = phone, deliveryAddress = "45 Satellite Road, Ahmedabad 380015",
        items = listOf(line(THALI, 2)), deliveryFeePaise = 0, notes = "", customerConfirmed = true,
    )

    private suspend fun Env.readyForBooking(id: Long) {
        listOf(OrderStatus.PREPARING, OrderStatus.READY).forEach { lifecycle.transition(id, it, "OWNER") }
        advance(id)
    }

    @Test fun `S01 English menu request prepares active menu for the customer`() = runTest {
        val e = env()
        e.repo.addMenuDocument("Today", "image/jpeg", menuV1, activate = true)
        e.msg(asha, "Hi, can you send the menu?")
        val m = e.sentOf(AutoMessageType.MENU_SENT).single()
        assertEquals(AutoMessageStatus.READY, m.status)
        assertEquals(ashaE164, m.customerPhone)
        val target = e.automation.prepareHandoff(m.id)!!
        assertTrue(target.media!!.bytes.contentEquals(menuV1))
    }

    @Test fun `S02 Hindi menu request is detected`() = runTest {
        val e = env()
        e.repo.addMenuDocument("Today", "image/jpeg", menuV1, activate = true)
        e.msg(asha, "मेनू भेजिए")
        assertEquals(1, e.sentOf(AutoMessageType.MENU_SENT).size)
        listOf("आज क्या है?", "menu bhejo", "aaj kya hai", "kya milega aaj").forEach { assertTrue(it, MenuIntentDetector.isMenuRequest(it)) }
    }

    @Test fun `S03 Gujarati menu request is detected with PDF flag`() = runTest {
        val e = env()
        e.repo.addMenuDocument("Today", "application/pdf", menuV1, activate = true)
        e.msg(asha, "મેનુ મોકલો")
        val m = e.sentOf(AutoMessageType.MENU_SENT).single()
        assertTrue("PDF goes as a document", e.automation.prepareHandoff(m.id)!!.media!!.asDocument)
        listOf("આજે શું છે?", "su che aaj", "shu male").forEach { assertTrue(it, MenuIntentDetector.isMenuRequest(it)) }
    }

    @Test fun `menu detector ignores ordinary messages`() {
        listOf("Okay", "2 thali please", "Thank you", "menuitem", "My address is 45 Satellite Road", "yes").forEach {
            assertFalse(it, MenuIntentDetector.isMenuRequest(it))
        }
    }

    @Test fun `no active menu alerts owner and marks FAILED`() = runTest {
        val e = env()
        e.msg(asha, "menu?")
        val m = e.sentOf(AutoMessageType.MENU_SENT).single()
        assertEquals(AutoMessageStatus.FAILED, m.status)
        assertTrue(m.error!!.contains("No active menu"))
        assertTrue(e.alerts.any { it.contains("not prepared") })
    }

    @Test fun `menu auto-reply off prepares nothing`() = runTest {
        val e = env(settingsBase.copy(messaging = settingsBase.messaging.copy(menuAutoReplyEnabled = false)))
        e.repo.addMenuDocument("Today", "image/jpeg", menuV1, activate = true)
        e.msg(asha, "menu")
        assertTrue(e.repo.messages.value.isEmpty())
    }

    @Test fun `S05 order confirmation prepares QR message with order number and total`() = runTest {
        val e = env()
        e.repo.addQr("Shop UPI", "sapna@upi", "Sapna", "", null, "image/png", qrV1, activate = true)
        val r = e.create(order()) as CreateManualOrderUseCase.Result.Created
        assertEquals(OrderStatus.CONFIRMED, r.status)
        runCurrent()
        val m = e.sentOf(AutoMessageType.PAYMENT_QR_SENT).single()
        assertEquals(AutoMessageStatus.READY, m.status)
        assertEquals(ashaE164, m.customerPhone)
        assertTrue(m.content.contains("Hello Asha"))
        assertTrue(m.content.contains("500"))
    }

    @Test fun `S09 successful booking with tracking URL prepares tracking message for that customer`() = runTest {
        val e = env()
        val a = (e.create(order()) as CreateManualOrderUseCase.Result.Created).orderId
        val b = (e.create(order(phone = "9000000002", name = "Bina")) as CreateManualOrderUseCase.Result.Created).orderId
        e.readyForBooking(a); e.readyForBooking(b)
        val url = "https://porter.in/track_live_order?booking_id=CRN123&customer_mobile=xx"
        assertEquals(ActionResult.Success, e.book(b, "CRN123", "", "", null, trackingUrl = "Track your order: $url"))
        runCurrent()
        val t = e.sentOf(AutoMessageType.TRACKING_LINK_SENT).single()
        assertEquals("+919000000002", t.customerPhone)
        assertEquals(b, t.orderId)
        assertEquals(url, e.orders.orders.value.first { it.id == b }.delivery!!.trackingUrl)
    }

    @Test fun `S10 Porter booking failure prepares no tracking link`() = runTest {
        val e = env()
        val a = (e.create(order()) as CreateManualOrderUseCase.Result.Created).orderId
        e.readyForBooking(a)
        e.book(a, "CRN9", "", "", null)
        assertEquals(ActionResult.Success, MarkBookingFailedUseCase(e.lifecycle)(a, "Rider cancelled"))
        runCurrent()
        assertTrue(e.sentOf(AutoMessageType.TRACKING_LINK_SENT).isEmpty())
    }

    @Test fun `tracking link must be https`() = runTest {
        val e = env()
        val a = (e.create(order()) as CreateManualOrderUseCase.Result.Created).orderId
        e.readyForBooking(a)
        assertTrue(e.book(a, "CRN1", "", "", null, trackingUrl = "http://porter.in/x") is ActionResult.Blocked)
        assertNull(TrackingUrls.normalize("javascript:alert(1)"))
    }

    @Test fun `S14 duplicate notification never prepares duplicate messages`() = runTest {
        val e = env()
        e.repo.addMenuDocument("Today", "image/jpeg", menuV1, activate = true)
        e.inbox.process(IncomingMessage(asha, "menu", 77, MessageSource.NOTIFICATION))
        e.inbox.process(IncomingMessage(asha, "menu", 77, MessageSource.NOTIFICATION))
        assertEquals(1, e.sentOf(AutoMessageType.MENU_SENT).size)
    }
}

class WhatsAppCloudClientTest {
    private fun client(server: MockWebServer, token: String? = "EAAtest") = WhatsAppCloudClient(
        HttpExecutor(OkHttpClient()),
        if (token != null) FakeCredentials(CredentialKey.WHATSAPP_ACCESS_TOKEN to token) else FakeCredentials(),
        FakeSettingsRepository(config = IntegrationConfig(whatsAppPhoneNumberId = "1234567890")),
        IntegrationEndpoints(metaGraph = server.url("/").toString().trimEnd('/')),
    )

    @Test fun `text message hits Meta Graph messages endpoint and returns wamid`() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setBody("""{"messaging_product":"whatsapp","messages":[{"id":"wamid.XYZ"}]}"""))
        val r = client(server).sendText("+919876543210", "Hello Asha")
        assertEquals(WhatsAppSendResult.Sent("wamid.XYZ"), r)
        val req = server.takeRequest()
        assertEquals("/v23.0/1234567890/messages", req.path)
        assertEquals("Bearer EAAtest", req.getHeader("Authorization"))
        server.shutdown()
    }

    @Test fun `200 without message id never claims Sent`() = runTest {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setBody("""{}"""))
        assertTrue(client(server).sendText("+919876543210", "hi") is WhatsAppSendResult.Failed)
        server.shutdown()
    }

    @Test fun `missing token returns NotConfigured without network call`() = runTest {
        val server = MockWebServer().apply { start() }
        val r = client(server, token = null).sendText("+919876543210", "hi", sandboxMode = false)
        assertTrue(r is WhatsAppSendResult.NotConfigured)
        assertEquals(0, server.requestCount)
        server.shutdown()
    }

    @Test fun `unreachable server returns networkError Failed`() = runTest {
        val server = MockWebServer().apply { start() }
        val c = client(server)
        server.shutdown()
        val r = c.sendText("+919876543210", "hi") as WhatsAppSendResult.Failed
        assertTrue(r.networkError)
    }
}
