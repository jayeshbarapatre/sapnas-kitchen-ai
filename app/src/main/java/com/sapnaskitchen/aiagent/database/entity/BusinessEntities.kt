package com.sapnaskitchen.aiagent.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

// ---------------------------------------------------------------------------------------------------------------------
// v8: Sapna's Kitchen business manager. Every table here is additive; nothing in v1–v7 is dropped or rewritten.
// ---------------------------------------------------------------------------------------------------------------------

/**
 * Current costing for one product (a `menu_items` row). Kept in its own 1:1 table so the existing menu editor and
 * cloud menu sync — which rebuild `menu_items` rows from scratch — can never wipe cost data.
 *
 * [unitCostPaise] is the effective cost of one unit used for profit. In COMPONENTS mode it equals the sum of the
 * component columns; in TOTAL mode it is the owner's estimate and the components are an informational breakdown that
 * is already included in it (so packaging is never counted twice).
 */
@Serializable
@Entity(
    tableName = "product_costs",
    foreignKeys = [ForeignKey(MenuItemEntity::class, ["id"], ["productId"], onDelete = ForeignKey.CASCADE)],
)
data class ProductCostEntity(
    @PrimaryKey val productId: Long,
    val portion: String,
    val costMode: String,
    val unitCostPaise: Long,
    val rawMaterialCostPaise: Long,
    val packagingCostPaise: Long,
    val masalaCostPaise: Long,
    val oilCostPaise: Long,
    val gasCostPaise: Long,
    val otherCostPaise: Long,
    val updatedAt: Long,
)

/** Append-only history of a product's selling price and unit cost. Old orders keep their own snapshot regardless. */
@Serializable
@Entity(
    tableName = "product_cost_history",
    foreignKeys = [ForeignKey(MenuItemEntity::class, ["id"], ["productId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("productId"), Index("changedAt")],
)
data class ProductCostHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val productId: Long,
    val productName: String,
    val sellingPricePaise: Long,
    val unitCostPaise: Long,
    val costMode: String,
    val breakdown: String,
    val note: String,
    val changedAt: Long,
)

/** Business expense. [orderId] optionally links it to one order; deleting the order keeps the expense. */
@Serializable
@Entity(
    tableName = "expenses",
    foreignKeys = [ForeignKey(OrderEntity::class, ["id"], ["orderId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("spentAt"), Index("category"), Index("orderId")],
)
data class ExpenseEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val amountPaise: Long,
    val spentAt: Long,
    val category: String,
    val description: String,
    val orderId: Long?,
    val notes: String,
    val createdAt: Long,
    val updatedAt: Long,
    @ColumnInfo(defaultValue = "'CASH'") val paymentMethod: String = "CASH",
)

/** Snapshot of a day as it looked when the owner closed it. Live reports are always recalculated from source data. */
@Serializable
@Entity(tableName = "daily_closings", indices = [Index(value = ["dayStart"], unique = true)])
data class DailyClosingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val dayStart: Long,
    val closedAt: Long,
    val snapshotJson: String,
    val notes: String,
)

/** Key/value business settings (monthly target, profit mode, app lock…). */
@Serializable
@Entity(tableName = "app_settings")
data class AppSettingEntity(
    @PrimaryKey val key: String,
    val value: String,
    val updatedAt: Long,
)

/** Log of backups created / restored and CSV exports, for the "last backup" reminder. */
@Serializable
@Entity(tableName = "backup_metadata", indices = [Index("at")])
data class BackupMetadataEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val at: Long,
    val kind: String,
    val fileName: String,
    val formatVersion: Int,
    val schemaVersion: Int,
    val orders: Int,
    val customers: Int,
    val expenses: Int,
    val note: String,
)
