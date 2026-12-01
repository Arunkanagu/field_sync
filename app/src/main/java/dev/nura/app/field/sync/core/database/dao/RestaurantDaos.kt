package dev.nura.app.field.sync.core.database.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import dev.nura.app.field.sync.core.database.entity.MenuItemEntity
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.domain.model.Role
import kotlinx.coroutines.flow.Flow

@Dao
interface MenuDao {

    @Query("SELECT * FROM menu_items WHERE isDeleted = 0 ORDER BY category COLLATE NOCASE, name COLLATE NOCASE")
    fun observeAll(): Flow<List<MenuItemEntity>>

    @Query("SELECT * FROM menu_items WHERE id = :id")
    suspend fun findById(id: String): MenuItemEntity?

    @Upsert
    suspend fun upsert(item: MenuItemEntity)

    @Query("SELECT * FROM menu_items WHERE changeSeq > :cursor ORDER BY changeSeq LIMIT :limit")
    suspend fun changedSince(cursor: Long, limit: Int): List<MenuItemEntity>
}

@Dao
interface OrderDao {

    @Query("SELECT * FROM orders WHERE businessDay = :day AND status != 'DRAFT' AND isDeleted = 0 ORDER BY sentAt DESC")
    fun observeSentOn(day: Long): Flow<List<OrderEntity>>

    /**
     * Orders still keeping a table occupied, whatever day they were sent (a table seated before
     * midnight stays occupied until its guests leave).
     */
    @Query("SELECT * FROM orders WHERE status IN ('WAITING','PREPARING','READY','DELIVERED') AND isDeleted = 0 ORDER BY sentAt")
    fun observeAtTables(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE tableNumber = :table AND status IN ('WAITING','PREPARING','READY','DELIVERED') AND isDeleted = 0 ORDER BY sentAt")
    suspend fun atTable(table: Int): List<OrderEntity>

    @Query("SELECT * FROM orders WHERE status = 'CANCELLED' AND isDeleted = 0 AND statusChangedAt >= :since ORDER BY statusChangedAt")
    fun observeCancelledSince(since: Long): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE status = 'DRAFT' AND isDeleted = 0 ORDER BY tableNumber")
    fun observeDrafts(): Flow<List<OrderEntity>>

    @Query("SELECT * FROM orders WHERE status = 'DRAFT' AND isDeleted = 0")
    suspend fun allDrafts(): List<OrderEntity>

    @Query("SELECT DISTINCT businessDay FROM orders WHERE status != 'DRAFT' ORDER BY businessDay DESC")
    fun observeBusinessDays(): Flow<List<Long>>

    @Query("SELECT * FROM orders WHERE id = :id")
    suspend fun findById(id: String): OrderEntity?

    @Query("SELECT * FROM orders WHERE status = 'DRAFT' AND tableNumber = :table AND isDeleted = 0 LIMIT 1")
    suspend fun findDraftForTable(table: Int): OrderEntity?

    @Upsert
    suspend fun upsert(order: OrderEntity)

    @Query("DELETE FROM orders WHERE id = :id AND status = 'DRAFT'")
    suspend fun deleteDraft(id: String)

    /** Drafts are local only, so they are never part of an outgoing batch. */
    @Query("SELECT * FROM orders WHERE changeSeq > :cursor AND status != 'DRAFT' ORDER BY changeSeq LIMIT :limit")
    suspend fun changedSince(cursor: Long, limit: Int): List<OrderEntity>

    /**
     * Sent orders whose latest local change has not yet been confirmed by any trusted phone with
     * [role]. With no such phone paired, every sent order counts.
     */
    @Query(
        """
        SELECT id FROM orders WHERE status != 'DRAFT' AND changeSeq > COALESCE((
          SELECT MAX(s.lastAckedSeq) FROM sync_state s JOIN devices d ON d.deviceId = s.peerDeviceId
          WHERE d.status = 'TRUSTED' AND d.role = :role AND s.entityType = 'ORDER'), 0)
        """,
    )
    fun observeUnconfirmedBy(role: Role): Flow<List<String>>

    /**
     * Sent orders whose latest version the Admin phone is not known to hold, directly or as
     * passed on by another phone.
     */
    @Query("SELECT id FROM orders WHERE status != 'DRAFT' AND isDeleted = 0 AND adminVersion < version")
    fun observeNotWithAdmin(): Flow<List<String>>
}
