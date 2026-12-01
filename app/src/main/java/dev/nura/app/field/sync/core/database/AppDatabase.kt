package dev.nura.app.field.sync.core.database

import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.AutoMigrationSpec
import androidx.sqlite.db.SupportSQLiteDatabase
import dev.nura.app.field.sync.core.database.dao.MenuDao
import dev.nura.app.field.sync.core.database.dao.OrderDao
import dev.nura.app.field.sync.core.database.dao.SyncDao
import dev.nura.app.field.sync.core.database.entity.ChangeSequenceEntity
import dev.nura.app.field.sync.core.database.entity.MenuItemEntity
import dev.nura.app.field.sync.core.database.entity.OrderEntity
import dev.nura.app.field.sync.core.database.entity.ProcessedBatchEntity
import dev.nura.app.field.sync.core.database.entity.RoomConverters
import dev.nura.app.field.sync.core.database.entity.SyncStateEntity
import dev.nura.app.field.sync.core.database.entity.TrustedDeviceEntity

/**
 * Local restaurant database (menu, orders and link bookkeeping). Bump [version] and add a
 * migration for every schema change; never fall back to destructive migration in production.
 */
@Database(
    entities = [
        MenuItemEntity::class,
        OrderEntity::class,
        TrustedDeviceEntity::class,
        SyncStateEntity::class,
        ProcessedBatchEntity::class,
        ChangeSequenceEntity::class,
    ],
    version = 2,
    exportSchema = true,
    autoMigrations = [
        // 2: orders.adminVersion (which order versions the Admin phone holds).
        AutoMigration(from = 1, to = 2, spec = AppDatabase.AdminVersionMigration::class),
    ],
)
@TypeConverters(RoomConverters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun menuDao(): MenuDao
    abstract fun orderDao(): OrderDao
    abstract fun syncDao(): SyncDao

    /**
     * Orders sent before `adminVersion` existed have it at 0. Offering every order to Admin phones
     * once more fills it in from their acknowledgements (an Admin answers an already-processed
     * batch from `processed_batches` without applying it again).
     */
    class AdminVersionMigration : AutoMigrationSpec {
        override fun onPostMigrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "UPDATE sync_state SET lastAckedSeq = 0 WHERE entityType = 'ORDER' " +
                    "AND peerDeviceId IN (SELECT deviceId FROM devices WHERE role = 'ADMIN')",
            )
        }
    }

    companion object {
        const val NAME = "tablesync.db"
    }
}
