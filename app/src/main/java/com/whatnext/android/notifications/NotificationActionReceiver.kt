package com.whatnext.android.notifications

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.RemoteInput
import com.whatnext.android.WhatNextApp

/** Handles inline Reply and Mark-as-read actions from Android message notifications. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val chatJid = intent.getStringExtra(PLifeNotificationManager.EXTRA_OPEN_CHAT_JID)?.takeIf { it.isNotBlank() } ?: return
        val repo = (context.applicationContext as? WhatNextApp)?.repository ?: return
        when (intent.action) {
            PLifeNotificationManager.ACTION_MARK_READ -> {
                repo.markChatRead(chatJid)
                PLifeNotificationManager.cancelChatNotification(context, chatJid)
            }
            PLifeNotificationManager.ACTION_REPLY -> {
                val reply = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(PLifeNotificationManager.KEY_REPLY_TEXT)
                    ?.toString()
                    ?.trim()
                if (!reply.isNullOrEmpty()) {
                    repo.sendText(chatJid, reply)
                    repo.markChatRead(chatJid)
                }
                PLifeNotificationManager.cancelChatNotification(context, chatJid)
            }
        }
    }
}
