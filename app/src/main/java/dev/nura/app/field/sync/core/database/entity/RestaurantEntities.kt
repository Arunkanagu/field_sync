package dev.nura.app.field.sync.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.domain.model.Order
import dev.nura.app.field.sync.domain.model.OrderLine
import dev.nura.app.field.sync.domain.model.OrderStatus

/** A dish. Authored only on the Admin phone; deletion is soft so the removal can sync. */
@Entity(tableName = "menu_items", indices = [Index(value = ["changeSeq"])])
data class MenuItemEntity(
    @PrimaryKey val id: String,
    val name: String,
    val category: String,
    val priceMinor: Long,
    val offerPercent: Int,
    val isAvailable: Boolean,
    @Embedded val meta: RecordMeta,
) {
    fun sameContentAs(other: MenuItemEntity): Boolean =
        copy(meta = other.meta) == other && meta.isDeleted == other.meta.isDeleted

    fun toDomain() = MenuItem(id, name, category, priceMinor, offerPercent, isAvailable)
}

/** One line of an order, stored as JSON inside the order row. */
data class OrderLineEntity(
    val menuItemId: String,
    val name: String,
    val unitPriceMinor: Long,
    val quantity: Int,
) {
    fun toDomain() = OrderLine(menuItemId, name, unitPriceMinor, quantity)
}

/**
 * A table's order. Lines, table and note are written by the waiter before sending; after that
 * only [status] changes (on the kitchen phone). Drafts never leave the waiter's phone.
 */
@Entity(
    tableName = "orders",
    indices = [Index(value = ["changeSeq"]), Index(value = ["businessDay"]), Index(value = ["status"])],
)
data class OrderEntity(
    @PrimaryKey val id: String,
    val tableNumber: Int,
    val waiterName: String,
    val waiterDeviceId: String,
    val lines: List<OrderLineEntity>,
    val note: String,
    val status: OrderStatus,
    val businessDay: Long,
    val sentAt: Long?,
    val statusChangedAt: Long?,
    /**
     * Highest [RecordMeta.version] of this order the Admin phone is known to hold. Not part of a
     * revision: it is learned when an Admin acknowledges the order, passed on to other phones,
     * and merged by taking the maximum. Lets every phone tell whether the Admin has the order,
     * even one that never links with the Admin directly.
     */
    @ColumnInfo(defaultValue = "0") val adminVersion: Long = 0,
    @Embedded val meta: RecordMeta,
) {
    fun sameContentAs(other: OrderEntity): Boolean =
        copy(meta = other.meta, adminVersion = other.adminVersion) == other && meta.isDeleted == other.meta.isDeleted

    fun toDomain() = Order(
        id = id,
        tableNumber = tableNumber,
        waiterName = waiterName,
        waiterDeviceId = waiterDeviceId,
        lines = lines.map { it.toDomain() },
        note = note,
        status = status,
        businessDay = businessDay,
        createdAt = meta.createdAt,
        sentAt = sentAt,
        statusChangedAt = statusChangedAt,
        updatedBy = meta.updatedBy,
    )
}

class RoomConverters {
    private val gson = Gson()
    private val linesType = object : TypeToken<List<OrderLineEntity>>() {}.type

    @TypeConverter
    fun linesToJson(lines: List<OrderLineEntity>): String = gson.toJson(lines)

    @TypeConverter
    fun jsonToLines(json: String): List<OrderLineEntity> = gson.fromJson(json, linesType) ?: emptyList()
}
