package com.sapnaskitchen.aiagent.data.repository

import android.content.Context
import com.sapnaskitchen.aiagent.core.time.Clock
import com.sapnaskitchen.aiagent.database.dao.MessagingDao
import com.sapnaskitchen.aiagent.database.entity.AutomationMessageEntity
import com.sapnaskitchen.aiagent.database.entity.MenuDocumentEntity
import com.sapnaskitchen.aiagent.database.entity.PaymentQrEntity
import com.sapnaskitchen.aiagent.domain.model.AttachmentKind
import com.sapnaskitchen.aiagent.domain.model.AutoMessage
import com.sapnaskitchen.aiagent.domain.model.AutoMessageStatus
import com.sapnaskitchen.aiagent.domain.model.AutoMessageType
import com.sapnaskitchen.aiagent.domain.model.MenuDocument
import com.sapnaskitchen.aiagent.domain.model.MenuDocumentKind
import com.sapnaskitchen.aiagent.domain.model.PaymentQr
import com.sapnaskitchen.aiagent.domain.repository.MessagingRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Files are written to the app's private internal storage (filesDir/automation/…). They are not exposed through a
 * FileProvider, are not in shared storage, and are excluded from Android backup (allowBackup=false).
 * Only random file names are stored in the database, never absolute paths.
 */
interface PrivateFileStore {
    suspend fun write(folder: String, name: String, bytes: ByteArray)
    suspend fun read(folder: String, name: String): ByteArray?
    suspend fun delete(folder: String, name: String)
}

class InternalFileStore @Inject constructor(@ApplicationContext private val context: Context) : PrivateFileStore {
    private fun dir(folder: String) = File(File(context.filesDir, "automation"), folder).apply { mkdirs() }
    private fun file(folder: String, name: String): File {
        require(name.matches(Regex("^[A-Za-z0-9._-]+$"))) { "Bad file name" }
        return File(dir(folder), name)
    }

    override suspend fun write(folder: String, name: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val target = file(folder, name)
        val tmp = File(target.parentFile, "$name.tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) { target.writeBytes(bytes); tmp.delete() }
        Unit
    }

    override suspend fun read(folder: String, name: String): ByteArray? = withContext(Dispatchers.IO) {
        file(folder, name).takeIf { it.isFile }?.readBytes()
    }

    override suspend fun delete(folder: String, name: String) = withContext(Dispatchers.IO) {
        file(folder, name).delete()
        Unit
    }
}

internal fun AutomationMessageEntity.toDomain() = AutoMessage(
    id, safeEnum(type, AutoMessageType.MENU_SENT), customerPhone, customerName, orderId, orderNumber, conversationId, content,
    safeEnum(attachmentKind, AttachmentKind.NONE), attachmentId, dedupeKey, safeEnum(status, AutoMessageStatus.FAILED), error,
    retryCount, createdAt, updatedAt, sentAt, providerMessageId, networkError,
)

internal fun AutoMessage.toEntity() = AutomationMessageEntity(
    id, type.name, customerPhone, customerName, orderId, orderNumber, conversationId, content, attachmentKind.name, attachmentId,
    dedupeKey, status.name, error, retryCount, createdAt, updatedAt, sentAt, providerMessageId, networkError,
)

internal fun MenuDocumentEntity.toDomain() = MenuDocument(
    id, title, safeEnum(kind, MenuDocumentKind.IMAGE), fileName, mimeType, sizeBytes, active, uploadedAt, updatedAt,
)

internal fun PaymentQrEntity.toDomain() = PaymentQr(id, label, upiId, payeeName, notes, fileName, mimeType, active, validUntil, createdAt, updatedAt)

@Singleton
class MessagingRepositoryImpl @Inject constructor(
    private val dao: MessagingDao,
    private val files: PrivateFileStore,
    private val clock: Clock,
) : MessagingRepository {

    override fun observeMessages(limit: Int): Flow<List<AutoMessage>> = dao.observeMessages(limit).map { l -> l.map { it.toDomain() } }
    override fun observeMessagesForOrder(orderId: Long) = dao.observeForOrder(orderId).map { l -> l.map { it.toDomain() } }
    override suspend fun insertMessage(m: AutoMessage): Long? = dao.insertMessage(m.toEntity().copy(id = 0)).takeIf { it > 0 }
    override suspend fun updateMessage(m: AutoMessage) = dao.updateMessage(m.toEntity())
    override suspend fun getMessage(id: Long) = dao.message(id)?.toDomain()
    override suspend fun findByKey(key: String) = dao.messageByKey(key)?.toDomain()
    override suspend fun retryable() = dao.retryable().map { it.toDomain() }
    override suspend fun lastSent(type: AutoMessageType, phone: String) = dao.lastSent(type.name, phone)?.toDomain()
    override suspend fun messagesForOrder(type: AutoMessageType, orderId: Long) = dao.forOrder(type.name, orderId).map { it.toDomain() }

    override fun observeMenuDocuments() = dao.observeMenuDocuments().map { l -> l.map { it.toDomain() } }
    override suspend fun getMenuDocument(id: Long) = dao.menuDocument(id)?.toDomain()
    override suspend fun activeMenuDocument() = dao.activeMenuDocument()?.toDomain()

    override suspend fun addMenuDocument(title: String, mimeType: String, bytes: ByteArray, activate: Boolean): Long {
        val now = clock.now()
        val name = newName(mimeType)
        files.write(MENU, name, bytes)
        val id = dao.insertMenuDocument(
            MenuDocumentEntity(0, title.trim().ifBlank { "Menu" }, kindOf(mimeType).name, name, mimeType, bytes.size.toLong(), false, now, now),
        )
        if (activate) dao.activateMenuDocument(id, now)
        return id
    }

    override suspend fun replaceMenuDocumentFile(id: Long, mimeType: String, bytes: ByteArray) {
        val doc = dao.menuDocument(id) ?: return
        val name = newName(mimeType)
        files.write(MENU, name, bytes)
        dao.updateMenuDocument(doc.copy(fileName = name, mimeType = mimeType, kind = kindOf(mimeType).name, sizeBytes = bytes.size.toLong(), updatedAt = clock.now()))
        files.delete(MENU, doc.fileName)
    }

    override suspend fun renameMenuDocument(id: Long, title: String) {
        dao.menuDocument(id)?.let { dao.updateMenuDocument(it.copy(title = title.trim().ifBlank { it.title }, updatedAt = clock.now())) }
    }

    override suspend fun activateMenuDocument(id: Long) = dao.activateMenuDocument(id, clock.now())

    override suspend fun deleteMenuDocument(id: Long) {
        val doc = dao.menuDocument(id) ?: return
        dao.deleteMenuDocument(id)
        files.delete(MENU, doc.fileName)
    }

    override fun observeQrs() = dao.observeQrs().map { l -> l.map { it.toDomain() } }
    override suspend fun getQr(id: Long) = dao.qr(id)?.toDomain()
    override suspend fun activeQr() = dao.activeQr()?.toDomain()

    override suspend fun addQr(
        label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?, mimeType: String, bytes: ByteArray, activate: Boolean,
    ): Long {
        val now = clock.now()
        val name = newName(mimeType)
        files.write(QR, name, bytes)
        val id = dao.insertQr(PaymentQrEntity(0, label.trim().ifBlank { "Payment QR" }, upiId.trim(), payeeName.trim(), notes.trim(), name, mimeType, false, validUntil, now, now))
        if (activate) dao.activateQr(id, now)
        return id
    }

    override suspend fun updateQrDetails(id: Long, label: String, upiId: String, payeeName: String, notes: String, validUntil: Long?) {
        dao.qr(id)?.let {
            dao.updateQr(it.copy(label = label.trim().ifBlank { it.label }, upiId = upiId.trim(), payeeName = payeeName.trim(), notes = notes.trim(), validUntil = validUntil, updatedAt = clock.now()))
        }
    }

    override suspend fun replaceQrImage(id: Long, mimeType: String, bytes: ByteArray) {
        val qr = dao.qr(id) ?: return
        val name = newName(mimeType)
        files.write(QR, name, bytes)
        dao.updateQr(qr.copy(fileName = name, mimeType = mimeType, updatedAt = clock.now()))
        files.delete(QR, qr.fileName)
    }

    override suspend fun activateQr(id: Long) = dao.activateQr(id, clock.now())
    override suspend fun deactivateQr(id: Long) { dao.qr(id)?.let { dao.updateQr(it.copy(active = false, updatedAt = clock.now())) } }

    override suspend fun deleteQr(id: Long) {
        val qr = dao.qr(id) ?: return
        dao.deleteQr(id)
        files.delete(QR, qr.fileName)
    }

    override suspend fun readMenuFile(doc: MenuDocument) = files.read(MENU, doc.fileName)
    override suspend fun readQrFile(qr: PaymentQr) = files.read(QR, qr.fileName)

    companion object {
        const val MENU = "menu"
        const val QR = "qr"

        fun kindOf(mime: String) = if (mime == "application/pdf") MenuDocumentKind.PDF else MenuDocumentKind.IMAGE

        fun newName(mime: String): String {
            val ext = when (mime) { "application/pdf" -> "pdf"; "image/png" -> "png"; else -> "jpg" }
            return "${UUID.randomUUID()}.$ext"
        }
    }
}
