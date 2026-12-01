package dev.nura.app.field.sync.data.dto

/**
 * Wire format of synchronized records. Every field is nullable because Gson ignores Kotlin
 * nullability; `RecordMappers` validates incoming DTOs before they reach the database.
 * Field names are the protocol: do not rename them.
 */
data class MetaDto(
    val createdAt: Long? = null,
    val updatedAt: Long? = null,
    val createdBy: String? = null,
    val updatedBy: String? = null,
    val deviceId: String? = null,
    val version: Long? = null,
    val baseVersion: Long? = null,
    val isDeleted: Boolean? = null,
)

data class MenuItemDto(
    val id: String? = null,
    val name: String? = null,
    val category: String? = null,
    val priceMinor: Long? = null,
    val offerPercent: Int? = null,
    val isAvailable: Boolean? = null,
    val meta: MetaDto? = null,
)

data class OrderLineDto(
    val menuItemId: String? = null,
    val name: String? = null,
    val unitPriceMinor: Long? = null,
    val quantity: Int? = null,
)

data class OrderDto(
    val id: String? = null,
    val tableNumber: Int? = null,
    val waiterName: String? = null,
    val waiterDeviceId: String? = null,
    val lines: List<OrderLineDto>? = null,
    val note: String? = null,
    val status: String? = null,
    val businessDay: Long? = null,
    val sentAt: Long? = null,
    val statusChangedAt: Long? = null,
    /** Highest version of this order the Admin phone is known to hold (absent from older phones). */
    val adminVersion: Long? = null,
    val meta: MetaDto? = null,
)
