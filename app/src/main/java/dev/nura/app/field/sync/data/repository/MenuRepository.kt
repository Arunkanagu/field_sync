package dev.nura.app.field.sync.data.repository

import dev.nura.app.field.sync.core.database.TransactionRunner
import dev.nura.app.field.sync.core.database.dao.MenuDao
import dev.nura.app.field.sync.core.database.entity.MenuItemEntity
import dev.nura.app.field.sync.core.device.DeviceSettingsRepository
import dev.nura.app.field.sync.core.sync.LocalChanges
import dev.nura.app.field.sync.core.sync.RecordMappers
import dev.nura.app.field.sync.data.local.RecordStamper
import dev.nura.app.field.sync.domain.model.MenuItem
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/** What the admin typed into the dish form, before it becomes a [MenuItem]. */
data class MenuItemInput(
    val name: String,
    val category: String,
    val priceMinor: Long,
    val offerPercent: Int,
    val isAvailable: Boolean,
)

/** The menu. Every phone reads it; only the Admin phone can change it. */
@Singleton
class MenuRepository @Inject constructor(
    private val menuDao: MenuDao,
    private val transaction: TransactionRunner,
    private val stamper: RecordStamper,
    private val deviceSettings: DeviceSettingsRepository,
    private val localChanges: LocalChanges,
) {

    fun observeMenu(): Flow<List<MenuItem>> = menuDao.observeAll().map { items -> items.map { it.toDomain() } }

    /** Creates a dish when [id] is null, otherwise updates it. Returns the dish ID. */
    suspend fun save(id: String?, input: MenuItemInput): String {
        val actor = requireAdmin()
        val name = input.name.trim()
        val category = input.category.trim()
        require(name.isNotEmpty() && name.length <= RecordMappers.MAX_NAME) { "Enter a dish name (up to ${RecordMappers.MAX_NAME} characters)." }
        require(category.isNotEmpty() && category.length <= RecordMappers.MAX_CATEGORY) { "Enter a category (up to ${RecordMappers.MAX_CATEGORY} characters)." }
        require(input.priceMinor in 1..RecordMappers.MAX_PRICE_MINOR) { "Enter a price greater than zero." }
        require(input.offerPercent in 0..MenuItem.MAX_OFFER_PERCENT) { "Offers can be 0–${MenuItem.MAX_OFFER_PERCENT}%." }

        val savedId = transaction.run {
            val existing = id?.let { menuDao.findById(it) }
            val itemId = existing?.id ?: UUID.randomUUID().toString()
            val meta = if (existing == null) stamper.created(actor) else stamper.edited(existing.meta, actor, isDeleted = false)
            menuDao.upsert(
                MenuItemEntity(
                    id = itemId,
                    name = name,
                    category = category,
                    priceMinor = input.priceMinor,
                    offerPercent = input.offerPercent,
                    isAvailable = input.isAvailable,
                    meta = meta,
                ),
            )
            itemId
        }
        localChanges.notifyChanged()
        return savedId
    }

    suspend fun setAvailable(id: String, available: Boolean) = edit(id) { it.copy(isAvailable = available) }

    /** Soft delete, so the removal reaches the other phones. */
    suspend fun delete(id: String) = edit(id, delete = true) { it }

    suspend fun find(id: String): MenuItem? = menuDao.findById(id)?.takeUnless { it.meta.isDeleted }?.toDomain()

    private suspend fun edit(id: String, delete: Boolean = false, change: (MenuItemEntity) -> MenuItemEntity) {
        val actor = requireAdmin()
        transaction.run {
            val existing = menuDao.findById(id) ?: return@run
            val changed = change(existing)
            menuDao.upsert(changed.copy(meta = stamper.edited(existing.meta, actor, isDeleted = delete || existing.meta.isDeleted)))
        }
        localChanges.notifyChanged()
    }

    private suspend fun requireAdmin(): String {
        val profile = deviceSettings.requireProfile()
        if (profile.role != Role.ADMIN) throw SecurityException("Only the Admin phone can change the menu.")
        return profile.userName
    }
}
