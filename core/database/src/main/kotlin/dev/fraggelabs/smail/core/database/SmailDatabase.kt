package dev.fraggelabs.smail.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import dev.fraggelabs.smail.core.database.dao.AccountDao
import dev.fraggelabs.smail.core.database.dao.FolderDao
import dev.fraggelabs.smail.core.database.dao.LabelDao
import dev.fraggelabs.smail.core.database.dao.MessageDao
import dev.fraggelabs.smail.core.database.dao.PendingActionDao
import dev.fraggelabs.smail.core.database.entity.AccountEntity
import dev.fraggelabs.smail.core.database.entity.AliasEntity
import dev.fraggelabs.smail.core.database.entity.AttachmentEntity
import dev.fraggelabs.smail.core.database.entity.FolderEntity
import dev.fraggelabs.smail.core.database.entity.LabelEntity
import dev.fraggelabs.smail.core.database.entity.MessageBodyEntity
import dev.fraggelabs.smail.core.database.entity.MessageEntity
import dev.fraggelabs.smail.core.database.entity.MessageFtsEntity
import dev.fraggelabs.smail.core.database.entity.MessageLabelEntity
import dev.fraggelabs.smail.core.database.entity.PendingActionEntity

/**
 * Primary offline-first multi-account Room database for smail.
 *
 * Uses Android File-Based Encryption (FBE) for local cache storage while credentials remain
 * double-encrypted in Tink + Android Keystore (`CredentialVault`).
 */
@Database(
    entities = [
        AccountEntity::class,
        AliasEntity::class,
        FolderEntity::class,
        MessageEntity::class,
        MessageBodyEntity::class,
        MessageFtsEntity::class,
        AttachmentEntity::class,
        LabelEntity::class,
        MessageLabelEntity::class,
        PendingActionEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class SmailDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun folderDao(): FolderDao
    abstract fun messageDao(): MessageDao
    abstract fun labelDao(): LabelDao
    abstract fun pendingActionDao(): PendingActionDao
}
