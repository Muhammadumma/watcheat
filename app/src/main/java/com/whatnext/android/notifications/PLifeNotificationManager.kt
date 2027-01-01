package com.whatnext.android.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import com.whatnext.android.MainActivity
import com.whatnext.android.model.AppSettings
import com.whatnext.android.model.Chat
import com.whatnext.android.model.ChatKind
import com.whatnext.android.model.Message
import com.whatnext.android.model.MessageContent
import java.util.Collections

/**
 * Native Android notification manager with 5 configurable channels:
 *   - Messages (`plife_messages`): MessagingStyle, Reply (RemoteInput), Mark-as-read, grouping
 *   - Media (`plife_media`): downloads completed / failed
 *   - Status (`plife_status`): status saved, uploaded, or unavailable
 *   - Studio Exports (`plife_exports`): export completed / failed
 *   - Application (`plife_app`): connection lost/restored, session expired, low storage, recovery
 *
 * Respects POST_NOTIFICATIONS permission, channel toggles, hideSensitivePreviews,
 * and deduplicates repeated message IDs.
 */
object PLifeNotificationManager {
    const val CH_MESSAGES = "plife_messages"
    const val CH_MEDIA = "plife_media"
    const val CH_STATUS = "plife_status"
    const val CH_EXPORTS = "plife_exports"
    const val CH_APP = "plife_app"

    const val EXTRA_OPEN_CHAT_JID = "plife_open_chat_jid"
    const val EXTRA_OPEN_TAB = "plife_open_tab"
    const val ACTION_REPLY = "com.whatnext.android.ACTION_NOTIF_REPLY"
    const val ACTION_MARK_READ = "com.whatnext.android.ACTION_NOTIF_MARK_READ"
    const val KEY_REPLY_TEXT = "plife_reply_text"

    private const val GROUP_MESSAGES = "plife_messages_group"
    private const val SUMMARY_ID = 7000
    private val seenMsgIds: MutableSet<String> =
        Collections.synchronizedSet(object : LinkedHashSet<String>() {
            override fun add(element: String): Boolean {
                if (size > 300) {
                    val it = iterator()
                    if (it.hasNext()) { it.next(); it.remove() }
                }
                return super.add(element)
            }
        })

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channels = listOf(
            NotificationChannel(CH_MESSAGES, "Messages", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Incoming chat and group messages"
                enableVibration(true)
            },
            NotificationChannel(CH_MEDIA, "Media", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Media downloads and failures"
            },
            NotificationChannel(CH_STATUS, "Status Updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Status saving and upload updates"
            },
            NotificationChannel(CH_EXPORTS, "Studio Exports", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Video and photo export completion notices"
            },
            NotificationChannel(CH_APP, "Application", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Connection status, session expiry, storage and recovery"
                setShowBadge(false)
            },
        )
        channels.forEach { ch ->
            if (mgr.getNotificationChannel(ch.id) == null) mgr.createNotificationChannel(ch)
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun canNotify(context: Context, settings: AppSettings, channelEnabled: Boolean): Boolean =
        settings.notificationsEnabled && channelEnabled && hasNotificationPermission(context)

    fun notifyIncomingMessage(
        context: Context,
        chat: Chat,
        msg: Message,
        resolvedChatName: String,
        resolvedSenderName: String,
        settings: AppSettings,
    ) {
        if (!canNotify(context, settings, settings.notifMessages)) return
        if (chat.muted || msg.fromMe) return
        if (!seenMsgIds.add("${chat.jid}:${msg.id}")) return
        ensureChannels(context)

        val hideText = settings.hideSensitivePreviews || !settings.messagePreview
        val text = if (hideText) {
            "New message"
        } else when (val c = msg.content) {
            is MessageContent.Media -> when (c.mediaKind) {
                com.whatnext.android.model.MediaKind.PHOTO -> "📷 Photo" + if (c.caption.isNotBlank()) ": ${c.caption}" else ""
                com.whatnext.android.model.MediaKind.VIDEO -> "🎥 Video" + if (c.caption.isNotBlank()) ": ${c.caption}" else ""
                com.whatnext.android.model.MediaKind.VOICE -> "🎤 Voice message"
                com.whatnext.android.model.MediaKind.AUDIO -> "🎵 Audio"
                com.whatnext.android.model.MediaKind.DOCUMENT -> "📄 ${c.fileName ?: "Document"}"
                com.whatnext.android.model.MediaKind.STICKER -> "Sticker"
            }
            else -> msg.body.ifBlank { "New message" }
        }

        val notifId = notifIdForChat(chat.jid)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CHAT_JID, chat.jid)
        }
        val contentPending = PendingIntent.getActivity(
            context,
            notifId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val senderPerson = Person.Builder().setName(resolvedSenderName).build()
        val selfPerson = Person.Builder().setName("You").build()
        val style = NotificationCompat.MessagingStyle(selfPerson)
        style.setGroupConversation(chat.kind == ChatKind.GROUP)
        if (chat.kind == ChatKind.GROUP) style.conversationTitle = resolvedChatName
        style.addMessage(text, msg.timestamp * 1000L, senderPerson)

        val markReadIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_MARK_READ
            putExtra(EXTRA_OPEN_CHAT_JID, chat.jid)
        }
        val markReadPending = PendingIntent.getBroadcast(
            context,
            notifId + 10000,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val remoteInput = RemoteInput.Builder(KEY_REPLY_TEXT).setLabel("Reply").build()
        val replyIntent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = ACTION_REPLY
            putExtra(EXTRA_OPEN_CHAT_JID, chat.jid)
        }
        val replyPending = PendingIntent.getBroadcast(
            context,
            notifId + 20000,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        val replyAction = NotificationCompat.Action.Builder(
            android.R.drawable.ic_menu_send,
            "Reply",
            replyPending,
        ).addRemoteInput(remoteInput).build()

        val builder = NotificationCompat.Builder(context, CH_MESSAGES)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(resolvedChatName)
            .setContentText(if (chat.kind == ChatKind.GROUP && !hideText) "$resolvedSenderName: $text" else text)
            .setStyle(style)
            .setGroup(GROUP_MESSAGES)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(
                if (hideText) NotificationCompat.VISIBILITY_PRIVATE
                else NotificationCompat.VISIBILITY_PUBLIC,
            )
            .setContentIntent(contentPending)
            .addAction(android.R.drawable.ic_menu_view, "Mark read", markReadPending)
            .addAction(replyAction)
            .setSilent(!settings.notificationSound)

        runCatching {
            val mgr = NotificationManagerCompat.from(context)
            mgr.notify(notifId, builder.build())
            val summary = NotificationCompat.Builder(context, CH_MESSAGES)
                .setSmallIcon(android.R.drawable.stat_notify_chat)
                .setContentTitle("P Life")
                .setContentText("New messages")
                .setGroup(GROUP_MESSAGES)
                .setGroupSummary(true)
                .setAutoCancel(true)
                .build()
            mgr.notify(SUMMARY_ID, summary)
        }
    }

    fun cancelChatNotification(context: Context, chatJid: String) {
        runCatching { NotificationManagerCompat.from(context).cancel(notifIdForChat(chatJid)) }
    }

    fun notifyMediaEvent(context: Context, settings: AppSettings, title: String, text: String, chatJid: String? = null) {
        if (!canNotify(context, settings, settings.notifMedia)) return
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!chatJid.isNullOrBlank()) putExtra(EXTRA_OPEN_CHAT_JID, chatJid)
        }
        val pi = PendingIntent.getActivity(context, (title + text).hashCode(), openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CH_MEDIA)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify((title + text).hashCode() and 0x7FFF, n) }
    }

    fun notifyStatusEvent(context: Context, settings: AppSettings, title: String, text: String) {
        if (!canNotify(context, settings, settings.notifStatus)) return
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, "updates")
        }
        val pi = PendingIntent.getActivity(context, 8100, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CH_STATUS)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify((title + text).hashCode() and 0x7FFF, n) }
    }

    fun notifyExportResult(context: Context, settings: AppSettings, title: String, text: String, failed: Boolean) {
        if (!canNotify(context, settings, settings.notifExports)) return
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_TAB, "updates")
        }
        val pi = PendingIntent.getActivity(context, 8200, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CH_EXPORTS)
            .setSmallIcon(if (failed) android.R.drawable.stat_notify_error else android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(8201, n) }
    }

    fun notifyAppEvent(context: Context, settings: AppSettings, notifId: Int, title: String, text: String) {
        if (!canNotify(context, settings, settings.notifApp)) return
        ensureChannels(context)
        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(context, notifId, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CH_APP)
            .setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pi)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(notifId, n) }
    }

    fun notifIdForChat(chatJid: String): Int = 10000 + (chatJid.hashCode() and 0x7FFF)
}
