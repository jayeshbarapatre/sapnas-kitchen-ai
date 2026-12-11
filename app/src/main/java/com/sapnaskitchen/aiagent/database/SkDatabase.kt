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
    ],
    version = 4,
    exportSchema = true,
)
abstract class SkDatabase : RoomDatabase() {
    abstract fun menuDao(): MenuDao
    abstract fun customerDao(): CustomerDao
    abstract fun orderDao(): OrderDao
    abstract fun conversationDao(): ConversationDao
    abstract fun auditDao(): AuditDao
    abstract fun eventDao(): EventDao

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
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): SkDatabase =
        Room.databaseBuilder(context, SkDatabase::class.java, SkDatabase.NAME)
            .addMigrations(SkDatabase.MIGRATION_1_2, SkDatabase.MIGRATION_2_3, SkDatabase.MIGRATION_3_4)
            .build()

    @Provides fun menuDao(db: SkDatabase) = db.menuDao()
    @Provides fun customerDao(db: SkDatabase) = db.customerDao()
    @Provides fun orderDao(db: SkDatabase) = db.orderDao()
    @Provides fun conversationDao(db: SkDatabase) = db.conversationDao()
    @Provides fun auditDao(db: SkDatabase) = db.auditDao()
    @Provides fun eventDao(db: SkDatabase) = db.eventDao()
}
