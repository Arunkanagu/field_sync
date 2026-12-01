package dev.nura.app.field.sync.core.sync

import dev.nura.app.field.sync.core.database.entity.MenuItemEntity
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.core.database.entity.OrderLineEntity
import dev.nura.app.field.sync.core.database.entity.RecordMeta
import dev.nura.app.field.sync.data.dto.MenuItemDto
import dev.nura.app.field.sync.data.dto.MetaDto
import dev.nura.app.field.sync.data.dto.OrderDto
import dev.nura.app.field.sync.data.dto.OrderLineDto
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.domain.model.OrderStatus
import java.util.UUID

/** A received record that fails validation. It is rejected on its own; the rest of the batch still applies. */
class InvalidRecordException(message: String) : Exception(message)

/**
 * Converts between entities and wire DTOs. Incoming DTOs come from another phone, so every field
 * is checked here before anything is written.
 */
object RecordMappers {

    const val MAX_NAME = 60
    const val MAX_CATEGORY = 30
    const val MAX_NOTE = 200
    const val MAX_LINES = 100
    const val MAX_QUANTITY = 99
    const val MAX_TABLE = 999
    const val MAX_PRICE_MINOR = 100_000_000L

    // region Outgoing

    fun MenuItemEntity.toDto() = MenuItemDto(id, name, category, priceMinor, offerPercent, isAvailable, meta.toDto())

    fun OrderEntity.toDto() = OrderDto(
        id = id,
        tableNumber = tableNumber,
        waiterName = waiterName,
        waiterDeviceId = waiterDeviceId,
        lines = lines.map { OrderLineDto(it.menuItemId, it.name, it.unitPriceMinor, it.quantity) },
        note = note,
        status = status.name,
        businessDay = businessDay,
        sentAt = sentAt,
        statusChangedAt = statusChangedAt,
        adminVersion = adminVersion,
        meta = meta.toDto(),
    )

    private fun RecordMeta.toDto() =
        MetaDto(createdAt, updatedAt, createdBy, updatedBy, deviceId, version, baseVersion, isDeleted)

    // endregion

    // region Incoming

    fun MenuItemDto.toEntity(): MenuItemEntity {
        val offer = offerPercent ?: invalid("missing offer")
        if (offer !in 0..MenuItem.MAX_OFFER_PERCENT) invalid("offer out of range")
        return MenuItemEntity(
            id = uuid(id),
            name = text(name, MAX_NAME, "name"),
            category = text(category, MAX_CATEGORY, "category"),
            priceMinor = price(priceMinor),
            offerPercent = offer,
            isAvailable = isAvailable ?: invalid("missing availability"),
            meta = meta.toMeta(),
        )
    }

    fun OrderDto.toEntity(): OrderEntity {
        val parsedStatus = OrderStatus.entries.firstOrNull { it.name == status } ?: invalid("unknown status")
        if (parsedStatus == OrderStatus.DRAFT) invalid("drafts are never shared")
        val table = tableNumber ?: invalid("missing table")
        if (table !in 1..MAX_TABLE) invalid("table out of range")
        val parsedLines = lines ?: invalid("missing lines")
        if (parsedLines.isEmpty() || parsedLines.size > MAX_LINES) invalid("an order needs 1–$MAX_LINES lines")
        return OrderEntity(
            id = uuid(id),
            tableNumber = table,
            waiterName = text(waiterName, MAX_NAME, "waiter"),
            waiterDeviceId = uuid(waiterDeviceId),
            lines = parsedLines.map { it.toEntity() },
            note = note.orEmpty().take(MAX_NOTE),
            status = parsedStatus,
            businessDay = businessDay ?: invalid("missing business day"),
            sentAt = sentAt,
            statusChangedAt = statusChangedAt,
            adminVersion = (adminVersion ?: 0).coerceAtLeast(0),
            meta = meta.toMeta(),
        )
    }

    private fun OrderLineDto.toEntity(): OrderLineEntity {
        val qty = quantity ?: invalid("missing quantity")
        if (qty !in 1..MAX_QUANTITY) invalid("quantity out of range")
        return OrderLineEntity(
            menuItemId = uuid(menuItemId),
            name = text(name, MAX_NAME, "dish name"),
            unitPriceMinor = price(unitPriceMinor),
            quantity = qty,
        )
    }

    /** Remote metadata; the change sequence is device-local and is assigned by the receiver. */
    private fun MetaDto?.toMeta(): RecordMeta {
        val meta = this ?: invalid("missing metadata")
        val version = meta.version ?: invalid("missing version")
        val base = meta.baseVersion ?: invalid("missing base version")
        if (version < 1 || base < 0 || base > version) invalid("invalid version")
        return RecordMeta(
            createdAt = meta.createdAt ?: invalid("missing createdAt"),
            updatedAt = meta.updatedAt ?: invalid("missing updatedAt"),
            createdBy = meta.createdBy.orEmpty().take(MAX_NAME),
            updatedBy = meta.updatedBy.orEmpty().take(MAX_NAME),
            deviceId = uuid(meta.deviceId),
            version = version,
            baseVersion = base,
            isDeleted = meta.isDeleted ?: false,
            changeSeq = 0,
        )
    }

    private fun text(value: String?, max: Int, field: String): String =
        value?.trim()?.takeIf { it.isNotEmpty() && it.length <= max } ?: invalid("invalid $field")

    private fun price(value: Long?): Long =
        value?.takeIf { it in 0..MAX_PRICE_MINOR } ?: invalid("invalid price")

    private fun uuid(value: String?): String =
        value?.takeIf { it.length == 36 && runCatching { UUID.fromString(it) }.isSuccess } ?: invalid("invalid ID")

    private fun invalid(message: String): Nothing = throw InvalidRecordException(message)

    // endregion
}
