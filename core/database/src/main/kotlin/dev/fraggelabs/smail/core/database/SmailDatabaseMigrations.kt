package dev.fraggelabs.smail.core.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object SmailDatabaseMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `labels` (
                    `id` TEXT NOT NULL,
                    `account_id` TEXT NOT NULL,
                    `imap_keyword` TEXT NOT NULL,
                    `display_name` TEXT NOT NULL,
                    `color_argb` INTEGER NOT NULL,
                    `created_at_epoch_ms` INTEGER NOT NULL,
                    PRIMARY KEY(`id`),
                    FOREIGN KEY(`account_id`) REFERENCES `accounts`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL("CREATE INDEX IF NOT EXISTS `index_labels_account_id` ON `labels` (`account_id`)")
            db.execSQL(
                "CREATE UNIQUE INDEX IF NOT EXISTS `index_labels_account_id_imap_keyword` " +
                    "ON `labels` (`account_id`, `imap_keyword`)",
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `message_labels` (
                    `message_id` TEXT NOT NULL,
                    `label_id` TEXT NOT NULL,
                    PRIMARY KEY(`message_id`, `label_id`),
                    FOREIGN KEY(`message_id`) REFERENCES `messages`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE,
                    FOREIGN KEY(`label_id`) REFERENCES `labels`(`id`)
                        ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent(),
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS `index_message_labels_label_id` ON `message_labels` (`label_id`)",
            )
        }
    }
}
