package dev.fraggelabs.smail.di

import android.content.Context
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.fraggelabs.smail.core.database.SmailDatabase
import dev.fraggelabs.smail.core.database.SmailDatabaseMigrations
import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.FolderDao
import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun provideSmailDatabase(
        @ApplicationContext context: Context,
    ): SmailDatabase = Room.databaseBuilder(
        context,
        SmailDatabase::class.java,
        "smail.db",
    )
        .addMigrations(SmailDatabaseMigrations.MIGRATION_1_2)
        .build()

    @Provides
    fun provideAccountDao(database: SmailDatabase): AccountDao = database.accountDao()

    @Provides
    fun provideFolderDao(database: SmailDatabase): FolderDao = database.folderDao()

    @Provides
    fun provideMessageDao(database: SmailDatabase): MessageDao = database.messageDao()

    @Provides
    fun provideLabelDao(database: SmailDatabase): LabelDao = database.labelDao()

    @Provides
    fun providePendingActionDao(database: SmailDatabase): PendingActionDao = database.pendingActionDao()
}
