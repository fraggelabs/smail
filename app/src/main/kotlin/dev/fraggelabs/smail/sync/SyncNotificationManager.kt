package dev.fraggelabs.smail.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.fraggelabs.smail.MainActivity
import dev.fraggelabs.smail.core.security.SmailLogger
import dev.fraggelabs.smail.domain.model.NewMessageNotificationItem
import javax.inject.Inject
import javax.inject.Singleton

fun interface SyncNotifier {
    fun notifyNewMessages(items: List<NewMessageNotificationItem>)
}

/**
 * Publishes low-noise local Android notifications when a scheduled sync discovers
 * newly arrived unread Inbox messages. Never uses push or foreground services.
 */
@Singleton
class SyncNotificationManager @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : SyncNotifier {

    override fun notifyNewMessages(items: List<NewMessageNotificationItem>) {
        if (items.isEmpty()) return
        if (
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        ensureChannel()

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            REQUEST_CODE_OPEN_APP,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val notification = if (items.size == 1) {
            val single = items.first()
            NotificationCompat.Builder(context, CHANNEL_NEW_MAIL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle(single.senderLabel)
                .setContentText(single.subject.ifBlank { "(No subject)" })
                .setCategory(NotificationCompat.CATEGORY_EMAIL)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
        } else {
            val inboxStyle = NotificationCompat.InboxStyle()
                .setBigContentTitle("${items.size} new messages")
            items.take(MAX_INBOX_LINES).forEach { item ->
                inboxStyle.addLine("${item.senderLabel} — ${item.subject.ifBlank { "(No subject)" }}")
            }
            NotificationCompat.Builder(context, CHANNEL_NEW_MAIL)
                .setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("${items.size} new messages")
                .setContentText(items.first().senderLabel)
                .setStyle(inboxStyle)
                .setNumber(items.size)
                .setCategory(NotificationCompat.CATEGORY_EMAIL)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
        }

        runCatching {
            NotificationManagerCompat.from(context).notify(SUMMARY_NOTIFICATION_ID, notification)
        }.onFailure { err ->
            SmailLogger.w(TAG, "Unable to post new-mail notification", err)
        }
    }

    private fun ensureChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_NEW_MAIL) != null) return
        val channel = NotificationChannel(
            CHANNEL_NEW_MAIL,
            "New Email",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Notifications when scheduled sync discovers new unread messages."
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "SyncNotificationManager"
        const val CHANNEL_NEW_MAIL = "smail_new_mail"
        private const val SUMMARY_NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_OPEN_APP = 100
        private const val MAX_INBOX_LINES = 5
    }
}
