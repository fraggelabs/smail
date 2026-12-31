package dev.fraggelabs.smail.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.work.WorkManager
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.fraggelabs.smail.core.mail.MailSessionFactory
import dev.fraggelabs.smail.core.mail.autoconfig.AutoconfigResolver
import dev.fraggelabs.smail.core.mail.imap.ImapClient
import dev.fraggelabs.smail.core.mail.smtp.SmtpClient
import dev.fraggelabs.smail.core.security.crypto.CredentialVault
import dev.fraggelabs.smail.core.security.files.SafeTempFileManager
import dev.fraggelabs.smail.core.security.html.SafeRemoteImageFetcher
import dev.fraggelabs.smail.data.AccountLocalStorageCleaner
import dev.fraggelabs.smail.sync.SyncNotificationManager
import dev.fraggelabs.smail.sync.SyncNotifier
import dev.fraggelabs.smail.sync.SyncScheduleController
import dev.fraggelabs.smail.sync.SyncScheduler
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object AppCoreModule {

    @Provides
    @Singleton
    fun provideCredentialVault(
        @ApplicationContext context: Context,
    ): CredentialVault = CredentialVault.createAndroidDefault(context)

    @Provides
    @Singleton
    fun provideSettingsDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> = PreferenceDataStoreFactory.create(
        produceFile = { context.preferencesDataStoreFile("smail_settings") },
    )

    @Provides
    @Singleton
    fun provideWorkManager(
        @ApplicationContext context: Context,
    ): WorkManager = WorkManager.getInstance(context)

    @Provides
    @Singleton
    fun provideSafeTempFileManager(
        @ApplicationContext context: Context,
    ): SafeTempFileManager = SafeTempFileManager(context.cacheDir)

    @Provides
    @Singleton
    fun provideAccountLocalStorageCleaner(
        @ApplicationContext context: Context,
    ): AccountLocalStorageCleaner = AccountLocalStorageCleaner(
        cacheDir = context.cacheDir,
        filesDir = context.filesDir,
    )

    @Provides
    @Singleton
    fun provideSafeRemoteImageFetcher(): SafeRemoteImageFetcher = SafeRemoteImageFetcher()

    @Provides
    @Singleton
    fun provideMailSessionFactory(): MailSessionFactory = MailSessionFactory()

    @Provides
    @Singleton
    fun provideImapClient(sessionFactory: MailSessionFactory): ImapClient =
        ImapClient(sessionFactory = sessionFactory)

    @Provides
    @Singleton
    fun provideSmtpClient(sessionFactory: MailSessionFactory): SmtpClient =
        SmtpClient(sessionFactory = sessionFactory)

    @Provides
    @Singleton
    fun provideAutoconfigResolver(): AutoconfigResolver = AutoconfigResolver()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class SyncBindingsModule {

    @Binds
    @Singleton
    abstract fun bindSyncNotifier(impl: SyncNotificationManager): SyncNotifier

    @Binds
    @Singleton
    abstract fun bindSyncScheduleController(impl: SyncScheduler): SyncScheduleController
}
