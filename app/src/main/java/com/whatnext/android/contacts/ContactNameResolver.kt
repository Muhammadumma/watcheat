package com.whatnext.android.contacts

import com.whatnext.android.model.Chat
import com.whatnext.android.model.ContactNameFormat

/**
 * Resolves preferred contact display names consistently across Chats, Conversations,
 * Status Updates, Calls, Contacts Directory, and Notifications.
 *
 * Default display priority:
 *   1. User's custom display name inside P Life
 *   2. Saved contact name (WhatsApp synced or local Android contact)
 *   3. Available WhatsApp profile/push name or verified business name
 *   4. Phone number
 *
 * Never assumes private account registration details are accessible.
 */
object ContactNameResolver {
    data class ResolvedDisplayName(
        val primary: String,
        val secondary: String? = null,
        val sourceLabel: String,
    )

    fun formatPhone(chat: Chat): String {
        val raw = chat.phoneNumber?.takeIf { it.isNotBlank() }
            ?: chat.jid.substringBefore('@').takeIf { it.all(Char::isDigit) && it.isNotEmpty() }?.let { "+$it" }
        return raw ?: chat.jid.substringBefore('@')
    }

    fun resolve(chat: Chat, format: ContactNameFormat): ResolvedDisplayName {
        // 1. User-selected custom display name always takes top priority.
        chat.customDisplayName?.trim()?.takeIf { it.isNotEmpty() }?.let { custom ->
            val sub = chat.pushName?.takeIf { !it.equals(custom, ignoreCase = true) }
                ?: chat.businessName?.takeIf { !it.equals(custom, ignoreCase = true) }
            return ResolvedDisplayName(primary = custom, secondary = sub, sourceLabel = "Custom name")
        }

        val saved = chat.savedContactName?.trim()?.takeIf { it.isNotEmpty() }
            ?: chat.deviceContactName?.trim()?.takeIf { it.isNotEmpty() }
        val push = chat.pushName?.trim()?.takeIf { it.isNotEmpty() }
        val biz = chat.businessName?.trim()?.takeIf { it.isNotEmpty() }
        val phone = formatPhone(chat)
        val fallback = chat.title.trim().ifBlank { phone }

        return when (format) {
            ContactNameFormat.SAVED_NAME -> when {
                saved != null -> ResolvedDisplayName(saved, null, "Saved contact")
                biz != null -> ResolvedDisplayName(biz, null, "Business name")
                push != null -> ResolvedDisplayName(push, null, "WhatsApp profile name")
                else -> ResolvedDisplayName(fallback, null, "Phone number")
            }
            ContactNameFormat.PROFILE_NAME -> when {
                push != null -> ResolvedDisplayName(push, saved?.takeIf { !it.equals(push, ignoreCase = true) }, "WhatsApp profile name")
                biz != null -> ResolvedDisplayName(biz, saved?.takeIf { !it.equals(biz, ignoreCase = true) }, "Business name")
                saved != null -> ResolvedDisplayName(saved, null, "Saved contact")
                else -> ResolvedDisplayName(fallback, null, "Phone number")
            }
            ContactNameFormat.PHONE_NUMBER -> ResolvedDisplayName(
                primary = phone,
                secondary = saved ?: biz ?: push,
                sourceLabel = "Phone number",
            )
            ContactNameFormat.SAVED_WITH_PROFILE -> when {
                saved != null && push != null && !saved.equals(push, ignoreCase = true) ->
                    ResolvedDisplayName(saved, "~$push", "Saved + profile")
                saved != null && biz != null && !saved.equals(biz, ignoreCase = true) ->
                    ResolvedDisplayName(saved, biz, "Saved + business")
                saved != null -> ResolvedDisplayName(saved, null, "Saved contact")
                biz != null -> ResolvedDisplayName(biz, null, "Business name")
                push != null -> ResolvedDisplayName(push, phone.takeIf { it != push }, "WhatsApp profile name")
                else -> ResolvedDisplayName(fallback, null, "Phone number")
            }
        }
    }

    /** Convenience resolver for non-chat screens (Status, Calls, Notifications). */
    fun resolveForJid(
        chats: List<Chat>,
        jid: String,
        format: ContactNameFormat,
        fallbackName: String? = null,
    ): String {
        val chat = chats.firstOrNull { it.jid == jid }
        if (chat != null) return resolve(chat, format).primary
        if (!fallbackName.isNullOrBlank()) return fallbackName
        val user = jid.substringBefore('@')
        return if (user.all(Char::isDigit) && user.isNotEmpty()) "+$user" else user
    }
}
