package com.sapnaskitchen.aiagent.tests

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.data.repository.InternalFileStore
import com.sapnaskitchen.aiagent.data.repository.MessagingRepositoryImpl
import com.sapnaskitchen.aiagent.database.SkDatabase
import com.sapnaskitchen.aiagent.domain.model.AttachmentKind
import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Real Room + real private file storage on the device (no fakes). */
@RunWith(AndroidJUnit4::class)
class MessagingInstrumentedTest {
    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun outbox_dedupe_qr_lifecycle_and_private_files() = runTest {
        val db = Room.inMemoryDatabaseBuilder(ctx, SkDatabase::class.java).build()
        val repo = MessagingRepositoryImpl(db.messagingDao(), InternalFileStore(ctx), Clock { 1_000L })
        val msg = AutoMessage(type = AutoMessageType.PAYMENT_QR_SENT, customerPhone = "+919876543210", customerName = "Asha", orderId = 1,
            orderNumber = "SK-1", conversationId = null, content = "x", attachmentKind = AttachmentKind.PAYMENT_QR, attachmentId = null,
            dedupeKey = "qr:1", status = AutoMessageStatus.PENDING, error = null, retryCount = 0, createdAt = 1, updatedAt = 1, sentAt = null,
            providerMessageId = null)
        val id = repo.insertMessage(msg)!!
        assertNull("unique dedupe key rejects the duplicate", repo.insertMessage(msg))
        assertEquals(1, repo.retryable().size)

        val q1 = repo.addQr("A", "a@upi", "", "", null, "image/png", byteArrayOf(1, 2, 3), activate = true)
        val q2 = repo.addQr("B", "b@upi", "", "", null, "image/png", byteArrayOf(4, 5), activate = true)
        assertEquals("only one active QR", q2, repo.activeQr()!!.id)
        val qr1 = repo.getQr(q1)!!
        assertFalse(qr1.active)
        val file1 = File(File(File(ctx.filesDir, "automation"), "qr"), qr1.fileName)
        assertTrue("stored in app-private filesDir", file1.isFile && file1.absolutePath.startsWith(ctx.filesDir.absolutePath))
        repo.replaceQrImage(q2, "image/png", byteArrayOf(9))
        assertTrue(repo.readQrFile(repo.getQr(q2)!!)!!.contentEquals(byteArrayOf(9)))
        repo.deleteQr(q1)
        assertFalse("file removed with the QR", file1.exists())
        assertNull(repo.getQr(q1))

        val m = repo.addMenuDocument("Menu", "application/pdf", byteArrayOf(37, 80, 68, 70), activate = true)
        assertEquals(m, repo.activeMenuDocument()!!.id)
        repo.deleteMenuDocument(m)
        assertNull(repo.activeMenuDocument())
        repo.deleteQr(q2)
        assertEquals(id, repo.getMessage(id)!!.id)
        db.close()
    }
}
