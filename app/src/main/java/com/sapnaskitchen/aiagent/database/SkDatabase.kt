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
import com.sapnaskitchen.aiagent.database.dao.MenuDao
import com.sapnaskitchen.aiagent.database.dao.OrderDao
import com.sapnaskitchen.aiagent.database.entity.AuditLogEntity
import com.sapnaskitchen.aiagent.database.entity.ConversationEntity
import com.sapnaskitchen.aiagent.database.entity.CustomerEntity
import com.sapnaskitchen.aiagent.database.entity.DeliveryEntity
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
        OrderEntity::class,
        OrderItemEntity::class,
        DeliveryEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        AuditLogEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class SkDatabase : RoomDatabase() {
    abstract fun menuDao(): MenuDao
    abstract fun customerDao(): CustomerDao
    abstract fun orderDao(): OrderDao
    abstract fun conversationDao(): ConversationDao
    abstract fun auditDao(): AuditDao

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
    }
}

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): SkDatabase =
        Room.databaseBuilder(context, SkDatabase::class.java, SkDatabase.NAME)
            .addMigrations(SkDatabase.MIGRATION_1_2)
            .build()

    @Provides fun menuDao(db: SkDatabase) = db.menuDao()
    @Provides fun customerDao(db: SkDatabase) = db.customerDao()
    @Provides fun orderDao(db: SkDatabase) = db.orderDao()
    @Provides fun conversationDao(db: SkDatabase) = db.conversationDao()
    @Provides fun auditDao(db: SkDatabase) = db.auditDao()
}
