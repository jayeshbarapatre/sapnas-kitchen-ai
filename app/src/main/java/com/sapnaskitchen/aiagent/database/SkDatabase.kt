package com.sapnaskitchen.aiagent.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.sapnaskitchen.aiagent.database.dao.AuditDao
import com.sapnaskitchen.aiagent.database.dao.ConversationDao
import com.sapnaskitchen.aiagent.database.dao.CustomerDao
import com.sapnaskitchen.aiagent.database.dao.EventDao
import com.sapnaskitchen.aiagent.database.dao.MenuDao
import com.sapnaskitchen.aiagent.database.dao.OrderDao
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.AutomationEventEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerAddressEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryBookingEntity
import com.sapnaskitchen.aiagent.database.entity.KitchenEventEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEventEntity
import com.sapnaskitchen.aiagent.database.entity.MenuItemEntity
import com.sapnaskitchen.aiagent.database.entity.MessageEntity
import com.sapnaskitchen.aiagent.database.entity.OrderEntity
import com.sapnaskitchen.aiagent.database.entity.OrderItemEntity
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Database(
    entities = [
        MenuItemEntity::class,
        CustomerEntity::class,
        CustomerAddressEntity::class,
        OrderEntity::class,
        OrderItemEntity::class,
        DeliveryBookingEntity::class,
        OrderEventEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        KitchenEventEntity::class,
        AutomationEventEntity::class,
        AuditLogEntity::class,
        com.sapnaskitchen.aiagent.database.entity.AutomationMessageEntity::class,
        com.sapnaskitchen.aiagent.database.entity.MenuDocumentEntity::class,
        com.sapnaskitchen.aiagent.database.entity.PaymentQrEntity::class,
        com.sapnaskitchen.aiagent.database.entity.PaymentRecordEntity::class,
        com.sapnaskitchen.aiagent.database.entity.OwnerNotificationEntity::class,
        com.sapnaskitchen.aiagent.database.entity.TakeoverIncidentEntity::class,
        com.sapnaskitchen.aiagent.database.entity.ProductCostEntity::class,
        com.sapnaskitchen.aiagent.database.entity.ProductCostHistoryEntity::class,
        com.sapnaskitchen.aiagent.database.entity.ExpenseEntity::class,
        com.sapnaskitchen.aiagent.database.entity.DailyClosingEntity::class,
        com.sapnaskitchen.aiagent.database.entity.AppSettingEntity::class,
        com.sapnaskitchen.aiagent.database.entity.BackupMetadataEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class SkDatabase : RoomDatabase() {
    abstract fun menuDao(): MenuDao
    abstract fun customerDao(): CustomerDao
    abstract fun orderDao(): OrderDao
    abstract fun conversationDao(): ConversationDao
    abstract fun auditDao(): AuditDao
    abstract fun eventDao(): EventDao
    abstract fun messagingDao(): com.sapnaskitchen.aiagent.database.dao.MessagingDao
    abstract fun paymentDao(): com.sapnaskitchen.aiagent.database.dao.PaymentDao
    abstract fun ownerNotificationDao(): com.sapnaskitchen.aiagent.database.dao.OwnerNotificationDao
    abstract fun takeoverDao(): com.sapnaskitchen.aiagent.database.dao.TakeoverDao
    abstract fun businessDao(): com.sapnaskitchen.aiagent.database.dao.BusinessDao

    companion object {
        const val NAME = "sapnas_kitchen.db"

        /** Phase 2: manual-review flags, per-conversation AI switch, booking time. Keeps all Phase 1 data. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE orders ADD COLUMN needsManualReview INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE orders ADD COLUMN receivedWhileClosed INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE deliveries ADD COLUMN bookedAt INTEGER")
                db.execSQL("UPDATE deliveries SET bookedAt = updatedAt WHERE status != 'NOT_BOOKED'")
                db.execSQL("ALTER TABLE conversations ADD COLUMN createdAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE conversations SET createdAt = lastMessageAt")
                db.execSQL("ALTER TABLE conversations ADD COLUMN aiEnabled INTEGER NOT NULL DEFAULT 1")
            }
        }

        /**
         * Phase 3+: complete local database. Non-destructive: every existing row is kept or moved, never dropped.
         * - menu archival flag
         * - customer_addresses (existing customer addresses copied in as their default "Home" address)
         * - order engine columns; status names renamed to the new lifecycle
         * - delivery_bookings (rows copied from the single-row `deliveries` table, which is then removed)
         * - order_events timeline (one "imported" event per existing order)
         * - kitchen_events, automation_events
         * - conversation takeover / send lock; message author, source, outgoing state and dedupe key
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE menu_items ADD COLUMN isArchived INTEGER NOT NULL DEFAULT 0")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `customer_addresses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`customerId` INTEGER NOT NULL, `label` TEXT NOT NULL, `address` TEXT NOT NULL, `latitude` REAL, " +
                        "`longitude` REAL, `isDefault` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`customerId`) REFERENCES `customers`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_customer_addresses_customerId` ON `customer_addresses` (`customerId`)")
                db.execSQL(
                    "INSERT INTO customer_addresses (customerId, label, address, latitude, longitude, isDefault, createdAt, updatedAt) " +
                        "SELECT id, 'Home', address, latitude, longitude, 1, createdAt, updatedAt FROM customers WHERE TRIM(address) != ''",
                )

                listOf(
                    "dropAddressId INTEGER", "dropLatitude REAL", "dropLongitude REAL", "customerConfirmedAt INTEGER",
                    "ownerApprovedAt INTEGER", "confirmedAt INTEGER", "estimatedDeliveryAt INTEGER", "readyAt INTEGER",
                    "deliveredAt INTEGER", "cancelledAt INTEGER", "cancelReason TEXT",
                    "priorityRequested INTEGER NOT NULL DEFAULT 0", "priorityNote TEXT NOT NULL DEFAULT ''",
                    "conversationId INTEGER", "requestKey TEXT",
                ).forEach { db.execSQL("ALTER TABLE orders ADD COLUMN $it") }
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_orders_customerPhone` ON `orders` (`customerPhone`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_orders_requestKey` ON `orders` (`requestKey`)")
                db.execSQL("UPDATE orders SET status = 'PENDING_OWNER_CONFIRMATION' WHERE status = 'PENDING_APPROVAL'")
                db.execSQL("UPDATE orders SET status = 'PICKED_UP' WHERE status = 'OUT_FOR_DELIVERY'")
                // Earlier versions only stored owner-entered orders, entered after speaking to the customer.
                // Orders that already reached CONFIRMED or later keep that meaning; their creation time is the best
                // available confirmation time.
                db.execSQL(
                    "UPDATE orders SET customerConfirmedAt = createdAt, confirmedAt = createdAt, " +
                        "estimatedDeliveryAt = createdAt + estimatedDeliveryMinutes * 60000 " +
                        "WHERE status NOT IN ('PENDING_OWNER_CONFIRMATION', 'CANCELLED')",
                )
                db.execSQL("UPDATE orders SET deliveredAt = updatedAt WHERE status = 'DELIVERED'")
                db.execSQL("UPDATE orders SET cancelledAt = updatedAt WHERE status = 'CANCELLED'")
                db.execSQL(
                    "UPDATE orders SET dropAddressId = (SELECT a.id FROM customer_addresses a WHERE a.customerId = orders.customerId " +
                        "AND a.address = orders.deliveryAddress LIMIT 1) WHERE customerId IS NOT NULL",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `delivery_bookings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`orderId` INTEGER NOT NULL, `attempt` INTEGER NOT NULL, `mode` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`porterReference` TEXT, `driverName` TEXT, `driverPhone` TEXT, `farePaise` INTEGER, " +
                        "`pickupAddress` TEXT NOT NULL, `dropAddress` TEXT NOT NULL, `dropLatitude` REAL, `dropLongitude` REAL, " +
                        "`paymentMode` TEXT NOT NULL, `failureReason` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "`bookedAt` INTEGER, FOREIGN KEY(`orderId`) REFERENCES `orders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_bookings_orderId` ON `delivery_bookings` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_bookings_status` ON `delivery_bookings` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_delivery_bookings_bookedAt` ON `delivery_bookings` (`bookedAt`)")
                db.execSQL(
                    "INSERT INTO delivery_bookings (orderId, attempt, mode, status, porterReference, driverName, driverPhone, " +
                        "farePaise, pickupAddress, dropAddress, dropLatitude, dropLongitude, paymentMode, failureReason, createdAt, " +
                        "updatedAt, bookedAt) SELECT d.orderId, 1, d.mode, d.status, d.porterReference, d.driverName, d.driverPhone, " +
                        "d.farePaise, '', o.deliveryAddress, NULL, NULL, 'NOT_RECORDED', NULL, COALESCE(d.bookedAt, d.updatedAt), " +
                        "d.updatedAt, d.bookedAt FROM deliveries d JOIN orders o ON o.id = d.orderId",
                )
                db.execSQL("DROP TABLE deliveries")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `order_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`orderId` INTEGER NOT NULL, `fromStatus` TEXT, `toStatus` TEXT NOT NULL, `actor` TEXT NOT NULL, " +
                        "`note` TEXT NOT NULL, `at` INTEGER NOT NULL, FOREIGN KEY(`orderId`) REFERENCES `orders`(`id`) " +
                        "ON UPDATE NO ACTION ON DELETE CASCADE )",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_order_events_orderId` ON `order_events` (`orderId`)")
                db.execSQL(
                    "INSERT INTO order_events (orderId, fromStatus, toStatus, actor, note, at) " +
                        "SELECT id, NULL, status, 'SYSTEM', 'Imported from an earlier app version', updatedAt FROM orders",
                )

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `kitchen_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` TEXT NOT NULL, `orderId` INTEGER, `source` TEXT NOT NULL, `details` TEXT NOT NULL, `at` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_kitchen_events_at` ON `kitchen_events` (`at`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_kitchen_events_orderId` ON `kitchen_events` (`orderId`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automation_events` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` TEXT NOT NULL, `dedupeKey` TEXT NOT NULL, `status` TEXT NOT NULL, `summary` TEXT NOT NULL, " +
                        "`orderId` INTEGER, `at` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_automation_events_dedupeKey` ON `automation_events` (`dedupeKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_events_at` ON `automation_events` (`at`)")

                db.execSQL("ALTER TABLE conversations ADD COLUMN manualTakeover INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN takeoverAt INTEGER")
                db.execSQL("ALTER TABLE conversations ADD COLUMN sendLockHolder TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE conversations ADD COLUMN sendLockUntil INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN notificationTitle TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_conversations_notificationTitle` ON `conversations` (`notificationTitle`)")

                db.execSQL("ALTER TABLE messages ADD COLUMN author TEXT NOT NULL DEFAULT 'NOTE'")
                db.execSQL("ALTER TABLE messages ADD COLUMN source TEXT NOT NULL DEFAULT 'APP'")
                db.execSQL("ALTER TABLE messages ADD COLUMN outgoingState TEXT NOT NULL DEFAULT 'NONE'")
                db.execSQL("ALTER TABLE messages ADD COLUMN externalKey TEXT")
                db.execSQL("UPDATE messages SET author = 'CUSTOMER' WHERE direction = 'INCOMING'")
                db.execSQL("UPDATE messages SET author = 'OWNER' WHERE direction = 'OUTGOING'")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_messages_externalKey` ON `messages` (`externalKey`)")
            }
        }

        /** v4: AI agent session per conversation. Additive only. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN agentState TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v5: WhatsApp automation outbox/history, menu documents, payment QRs, booking tracking URL. Additive only. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE delivery_bookings ADD COLUMN trackingUrl TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `automation_messages` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` TEXT NOT NULL, `customerPhone` TEXT NOT NULL, `customerName` TEXT NOT NULL, `orderId` INTEGER, " +
                        "`orderNumber` TEXT, `conversationId` INTEGER, `content` TEXT NOT NULL, `attachmentKind` TEXT NOT NULL, " +
                        "`attachmentId` INTEGER, `dedupeKey` TEXT NOT NULL, `status` TEXT NOT NULL, `error` TEXT, " +
                        "`retryCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `sentAt` INTEGER, " +
                        "`providerMessageId` TEXT, `networkError` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_automation_messages_dedupeKey` ON `automation_messages` (`dedupeKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_messages_status` ON `automation_messages` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_messages_orderId` ON `automation_messages` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_automation_messages_createdAt` ON `automation_messages` (`createdAt`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `menu_documents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`title` TEXT NOT NULL, `kind` TEXT NOT NULL, `fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, " +
                        "`sizeBytes` INTEGER NOT NULL, `active` INTEGER NOT NULL, `uploadedAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_menu_documents_active` ON `menu_documents` (`active`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `payment_qrs` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`label` TEXT NOT NULL, `upiId` TEXT NOT NULL, `payeeName` TEXT NOT NULL, `notes` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `active` INTEGER NOT NULL, `validUntil` INTEGER, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_qrs_active` ON `payment_qrs` (`active`)")
            }
        }

        /** v6: Verified payments, owner notifications center/delivery diagnostics, and AI takeover workflow states & incidents. Additive only. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE orders ADD COLUMN paymentStatus TEXT NOT NULL DEFAULT 'UNPAID'")
                db.execSQL("ALTER TABLE orders ADD COLUMN paidAmountPaise INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE orders ADD COLUMN paymentVerifiedAt INTEGER")
                db.execSQL("ALTER TABLE orders ADD COLUMN paymentReference TEXT")

                db.execSQL("ALTER TABLE conversations ADD COLUMN workflowState TEXT NOT NULL DEFAULT 'AI_ACTIVE'")
                db.execSQL("ALTER TABLE conversations ADD COLUMN failedUnderstandCount INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN takeoverReason TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN assignedAgentName TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN takeoverBy TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN lastCompletedStep TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN activeIncidentKey TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN linkedOrderId INTEGER")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `payment_records` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`orderId` INTEGER NOT NULL, `orderNumber` TEXT NOT NULL, `customerPhone` TEXT NOT NULL, " +
                        "`amountPaise` INTEGER NOT NULL, `method` TEXT NOT NULL, `status` TEXT NOT NULL, " +
                        "`gatewayTransactionId` TEXT, `qrPayload` TEXT, `screenshotNote` TEXT, `dedupeKey` TEXT NOT NULL, " +
                        "`failureReason` TEXT, `verifiedAt` INTEGER, `verifiedBy` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`orderId`) REFERENCES `orders`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_records_orderId` ON `payment_records` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_records_status` ON `payment_records` (`status`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_payment_records_createdAt` ON `payment_records` (`createdAt`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_payment_records_dedupeKey` ON `payment_records` (`dedupeKey`)")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_payment_records_gatewayTransactionId` ON `payment_records` (`gatewayTransactionId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `owner_notifications` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`eventKey` TEXT NOT NULL, `category` TEXT NOT NULL, `eventType` TEXT NOT NULL, `priority` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, `body` TEXT NOT NULL, `orderId` INTEGER, `orderNumber` TEXT, `conversationId` INTEGER, " +
                        "`customerPhone` TEXT, `statusLabel` TEXT, `amountPaise` INTEGER, `takeoverReason` TEXT, `lastCustomerMessage` TEXT, " +
                        "`lastCompletedStep` TEXT, `requiredAction` TEXT, `isRead` INTEGER NOT NULL, `deliveryStatus` TEXT NOT NULL, " +
                        "`deliveryError` TEXT, `retryCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_owner_notifications_eventKey` ON `owner_notifications` (`eventKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_notifications_category` ON `owner_notifications` (`category`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_notifications_isRead` ON `owner_notifications` (`isRead`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_notifications_createdAt` ON `owner_notifications` (`createdAt`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_notifications_orderId` ON `owner_notifications` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_owner_notifications_conversationId` ON `owner_notifications` (`conversationId`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `takeover_incidents` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`incidentKey` TEXT NOT NULL, `conversationId` INTEGER NOT NULL, `customerPhone` TEXT NOT NULL, " +
                        "`customerName` TEXT NOT NULL, `orderId` INTEGER, `orderNumber` TEXT, `state` TEXT NOT NULL, " +
                        "`reason` TEXT NOT NULL, `reasonDetail` TEXT NOT NULL, `lastCustomerMessage` TEXT NOT NULL, " +
                        "`lastCompletedStep` TEXT NOT NULL, `requiredAction` TEXT NOT NULL, `assignedAgent` TEXT, " +
                        "`takenOverBy` TEXT, `takenOverAt` INTEGER, `resolvedBy` TEXT, `resolvedAt` INTEGER, " +
                        "`escalatedCount` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`conversationId`) REFERENCES `conversations`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)",
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_takeover_incidents_incidentKey` ON `takeover_incidents` (`incidentKey`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_takeover_incidents_conversationId` ON `takeover_incidents` (`conversationId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_takeover_incidents_state` ON `takeover_incidents` (`state`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_takeover_incidents_orderId` ON `takeover_incidents` (`orderId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_takeover_incidents_createdAt` ON `takeover_incidents` (`createdAt`)")
            }
        }

        /** v7: rich menu management (food photo, variants, add-ons, temporary availability). */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `menu_items` ADD COLUMN `photoUri` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `menu_items` ADD COLUMN `variantsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `menu_items` ADD COLUMN `addonsJson` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL("ALTER TABLE `menu_items` ADD COLUMN `availableUntil` INTEGER")
            }
        }

        /** v8: business manager (costing, expenses, closings, settings, backup log). Additive only; no row is removed. */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE `customers` ADD COLUMN `area` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `orders` ADD COLUMN `discountPaise` INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE `orders` ADD COLUMN `paymentMethod` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `orders` ADD COLUMN `area` TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE `orders` ADD COLUMN `orderAt` INTEGER NOT NULL DEFAULT 0",
                    "CREATE INDEX IF NOT EXISTS `index_orders_orderAt` ON `orders` (`orderAt`)",
                    // Null = "no cost was recorded" (the honest state for every pre-v8 item); never guessed here.
                    "ALTER TABLE `order_items` ADD COLUMN `unitCostPaise` INTEGER",
                    "CREATE TABLE IF NOT EXISTS `product_costs` (`productId` INTEGER NOT NULL, `portion` TEXT NOT NULL, `costMode` TEXT NOT NULL, " +
                        "`unitCostPaise` INTEGER NOT NULL, `rawMaterialCostPaise` INTEGER NOT NULL, `packagingCostPaise` INTEGER NOT NULL, " +
                        "`masalaCostPaise` INTEGER NOT NULL, `oilCostPaise` INTEGER NOT NULL, `gasCostPaise` INTEGER NOT NULL, " +
                        "`otherCostPaise` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`productId`), " +
                        "FOREIGN KEY(`productId`) REFERENCES `menu_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                    "CREATE TABLE IF NOT EXISTS `product_cost_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `productId` INTEGER NOT NULL, " +
                        "`productName` TEXT NOT NULL, `sellingPricePaise` INTEGER NOT NULL, `unitCostPaise` INTEGER NOT NULL, `costMode` TEXT NOT NULL, " +
                        "`breakdown` TEXT NOT NULL, `note` TEXT NOT NULL, `changedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`productId`) REFERENCES `menu_items`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
                    "CREATE INDEX IF NOT EXISTS `index_product_cost_history_productId` ON `product_cost_history` (`productId`)",
                    "CREATE INDEX IF NOT EXISTS `index_product_cost_history_changedAt` ON `product_cost_history` (`changedAt`)",
                    "CREATE TABLE IF NOT EXISTS `expenses` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `amountPaise` INTEGER NOT NULL, " +
                        "`spentAt` INTEGER NOT NULL, `category` TEXT NOT NULL, `description` TEXT NOT NULL, `orderId` INTEGER, `notes` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                        "FOREIGN KEY(`orderId`) REFERENCES `orders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
                    "CREATE INDEX IF NOT EXISTS `index_expenses_spentAt` ON `expenses` (`spentAt`)",
                    "CREATE INDEX IF NOT EXISTS `index_expenses_category` ON `expenses` (`category`)",
                    "CREATE INDEX IF NOT EXISTS `index_expenses_orderId` ON `expenses` (`orderId`)",
                    "CREATE TABLE IF NOT EXISTS `daily_closings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `dayStart` INTEGER NOT NULL, " +
                        "`closedAt` INTEGER NOT NULL, `snapshotJson` TEXT NOT NULL, `notes` TEXT NOT NULL)",
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_closings_dayStart` ON `daily_closings` (`dayStart`)",
                    "CREATE TABLE IF NOT EXISTS `app_settings` (`key` TEXT NOT NULL, `value` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`key`))",
                    "CREATE TABLE IF NOT EXISTS `backup_metadata` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `at` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, `fileName` TEXT NOT NULL, `formatVersion` INTEGER NOT NULL, `schemaVersion` INTEGER NOT NULL, " +
                        "`orders` INTEGER NOT NULL, `customers` INTEGER NOT NULL, `expenses` INTEGER NOT NULL, `note` TEXT NOT NULL)",
                    "CREATE INDEX IF NOT EXISTS `index_backup_metadata_at` ON `backup_metadata` (`at`)",
                    // Backfill: the business date of every existing order is its creation time.
                    "UPDATE `orders` SET `orderAt` = `createdAt`",
                    // Existing verified UPI-QR payments keep their method.
                    "UPDATE `orders` SET `paymentMethod` = 'UPI' WHERE `id` IN " +
                        "(SELECT `orderId` FROM `payment_records` WHERE `status` = 'VERIFIED' AND `method` = 'UPI_QR')",
                ).forEach(db::execSQL)
            }
        }

        /** v9: units on menu_items & order_items, paymentMethod on expenses. Non-destructive. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE `menu_items` ADD COLUMN `unit` TEXT NOT NULL DEFAULT 'plate'",
                    "ALTER TABLE `order_items` ADD COLUMN `unit` TEXT NOT NULL DEFAULT 'plate'",
                    "ALTER TABLE `expenses` ADD COLUMN `paymentMethod` TEXT NOT NULL DEFAULT 'CASH'",
                ).forEach(db::execSQL)
            }
        }

        /** v10: advance order requestedDeliveryAt, reminderMinutesBefore, reminderSentAt. Non-destructive. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                listOf(
                    "ALTER TABLE `orders` ADD COLUMN `requestedDeliveryAt` INTEGER",
                    "ALTER TABLE `orders` ADD COLUMN `reminderMinutesBefore` INTEGER NOT NULL DEFAULT 180",
                    "ALTER TABLE `orders` ADD COLUMN `reminderSentAt` INTEGER",
                    "CREATE INDEX IF NOT EXISTS `index_orders_requestedDeliveryAt` ON `orders` (`requestedDeliveryAt`)",
                ).forEach(db::execSQL)
            }
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): SkDatabase =
        Room.databaseBuilder(context, SkDatabase::class.java, SkDatabase.NAME)
            .addMigrations(
                SkDatabase.MIGRATION_1_2,
                SkDatabase.MIGRATION_2_3,
                SkDatabase.MIGRATION_3_4,
                SkDatabase.MIGRATION_4_5,
                SkDatabase.MIGRATION_5_6,
                SkDatabase.MIGRATION_6_7,
                SkDatabase.MIGRATION_7_8,
                SkDatabase.MIGRATION_8_9,
                SkDatabase.MIGRATION_9_10,
            )
            .build()

    @Provides fun menuDao(db: SkDatabase) = db.menuDao()
    @Provides fun customerDao(db: SkDatabase) = db.customerDao()
    @Provides fun orderDao(db: SkDatabase) = db.orderDao()
    @Provides fun conversationDao(db: SkDatabase) = db.conversationDao()
    @Provides fun auditDao(db: SkDatabase) = db.auditDao()
    @Provides fun eventDao(db: SkDatabase) = db.eventDao()
    @Provides fun messagingDao(db: SkDatabase) = db.messagingDao()
    @Provides fun paymentDao(db: SkDatabase) = db.paymentDao()
    @Provides fun ownerNotificationDao(db: SkDatabase) = db.ownerNotificationDao()
    @Provides fun takeoverDao(db: SkDatabase) = db.takeoverDao()
    @Provides fun businessDao(db: SkDatabase) = db.businessDao()
}
