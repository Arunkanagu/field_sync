package dev.nura.app.field.sync.core.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.room.Room
import com.google.gson.Gson
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.nura.app.field.sync.core.database.AppDatabase
import dev.nura.app.field.sync.core.database.RoomTransactionRunner
import dev.nura.app.field.sync.core.database.TransactionRunner
import dev.nura.app.field.sync.core.database.dao.MenuDao
import dev.nura.app.field.sync.core.database.dao.OrderDao
import dev.nura.app.field.sync.core.database.dao.SyncDao
import dev.nura.app.field.sync.core.security.KeyWrapper
import dev.nura.app.field.sync.core.security.KeystoreKeyWrapper
import dev.nura.app.field.sync.core.serialization.GsonProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.time.Clock
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): AppDatabase =
        // The earlier FieldSync data lives in a different file ("fieldsync.db") and is left untouched.
        Room.databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME).build()

    @Provides
    fun provideMenuDao(database: AppDatabase): MenuDao = database.menuDao()

    @Provides
    fun provideOrderDao(database: AppDatabase): OrderDao = database.orderDao()

    @Provides
    fun provideSyncDao(database: AppDatabase): SyncDao = database.syncDao()

    @Provides
    @Singleton
    fun providePreferencesDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("restaurant_profile") }

    @Provides
    @Singleton
    fun provideGson(): Gson = GsonProvider.create()

    @Provides
    fun provideClock(): Clock = Clock.systemUTC()

    @Provides
    @DefaultDispatcher
    fun provideDefaultDispatcher(): CoroutineDispatcher = Dispatchers.Default
}

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {

    @Binds
    abstract fun bindTransactionRunner(impl: RoomTransactionRunner): TransactionRunner

    @Binds
    abstract fun bindKeyWrapper(impl: KeystoreKeyWrapper): KeyWrapper
}
