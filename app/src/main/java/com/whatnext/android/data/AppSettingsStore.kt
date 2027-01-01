package com.whatnext.android.data

import android.content.Context
import android.content.SharedPreferences
import com.whatnext.android.i18n.AppLocale
import com.whatnext.android.model.AppSettings
import com.whatnext.android.model.BugIssue
import com.whatnext.android.model.BugSeverity
import com.whatnext.android.model.BugState
import com.whatnext.android.model.ContactNameFormat
import com.whatnext.android.ui.theme.AccentChoice
import com.whatnext.android.ui.theme.CustomThemeConfig
import com.whatnext.android.ui.theme.ThemeMode
import com.whatnext.android.ui.theme.WallpaperPreset
import com.whatnext.android.util.StoredLockCode
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom

/** Persists WhatNext app preferences, multi-account slots, db key, and salted lock codes. */
class AppSettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("whatnext_settings", Context.MODE_PRIVATE)

    fun loadOrCreateDbKeyHex(): String {
        val existing = prefs.getString("db_key_hex", null)
        if (!existing.isNullOrBlank() && existing.length == 64) return existing
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val hex = StoredLockCode.bytesToHex(bytes)
        prefs.edit().putString("db_key_hex", hex).apply()
        return hex
    }

    fun isSlotPaired(slot: String): Boolean = prefs.getBoolean("slot_paired_$slot", false)

    fun setSlotPaired(slot: String, paired: Boolean) {
        prefs.edit().putBoolean("slot_paired_$slot", paired).apply()
    }

    fun loadSettings(): AppSettings {
        val slotsRaw = prefs.getString("stored_slots", "[\"android\"]") ?: "[\"android\"]"
        val slots = runCatching {
            val arr = JSONArray(slotsRaw)
            (0 until arr.length()).map { arr.getString(it) }.ifEmpty { listOf("android") }
        }.getOrDefault(listOf("android"))

        val custom = CustomThemeConfig(
            enabled = prefs.getBoolean("ct_enabled", false),
            accent = runCatching {
                AccentChoice.valueOf(prefs.getString("ct_accent", "GREEN") ?: "GREEN")
            }.getOrDefault(AccentChoice.GREEN),
            gradientEnabled = prefs.getBoolean("ct_grad_enabled", false),
            gradientFrom = prefs.getString("ct_grad_from", "#21C063") ?: "#21C063",
            gradientTo = prefs.getString("ct_grad_to", "#06CF9C") ?: "#06CF9C",
            radiusScaleX100 = prefs.getInt("ct_radius_x100", 100),
            surfaceHex = prefs.getString("ct_surface", null),
            bubbleInHex = prefs.getString("ct_bubble_in", null),
            bubbleOutHex = prefs.getString("ct_bubble_out", null),
            textPrimaryHex = prefs.getString("ct_text_primary", null),
            saturation = prefs.getFloat("ct_saturation", 1.0f),
            contrast = prefs.getFloat("ct_contrast", 1.0f),
            wallpaper = runCatching {
                WallpaperPreset.valueOf(prefs.getString("ct_wallpaper", "DEFAULT") ?: "DEFAULT")
            }.getOrDefault(WallpaperPreset.DEFAULT),
        )

        return AppSettings(
            activeSlot = prefs.getString("active_slot", "android") ?: "android",
            storedSlots = slots,
            themeMode = ThemeMode.fromString(prefs.getString("theme_mode", "dark")),
            customTheme = custom,
            locale = AppLocale.fromCode(prefs.getString("locale", "en")),
            enterToSend = prefs.getBoolean("enter_to_send", true),
            spellCheck = prefs.getBoolean("spell_check", true),
            replaceEmoji = prefs.getBoolean("replace_emoji", true),
            autoplayMedia = prefs.getBoolean("autoplay_media", true),
            notificationsEnabled = prefs.getBoolean("notifications_enabled", true),
            notificationSound = prefs.getBoolean("notification_sound", true),
            messagePreview = prefs.getBoolean("message_preview", true),
            notifMessages = prefs.getBoolean("notif_messages", true),
            notifMedia = prefs.getBoolean("notif_media", true),
            notifStatus = prefs.getBoolean("notif_status", true),
            notifExports = prefs.getBoolean("notif_exports", true),
            notifApp = prefs.getBoolean("notif_app", true),
            autoDownloadMedia = prefs.getBoolean("auto_download_media", true),
            mediaRetentionDays = prefs.getInt("media_retention_days", 0),
            animationsEnabled = prefs.getBoolean("animations_enabled", true),
            hdMediaDefault = prefs.getBoolean("hd_media_default", false),
            cacheCapMb = prefs.getInt("cache_cap_mb", 512),
            debugLogging = prefs.getBoolean("debug_logging", false),
            securityNotifications = prefs.getBoolean("security_notifications", true),
            defaultDisappearingSecs = prefs.getInt("default_disappearing_secs", 0),
            privacyLastSeen = prefs.getString("priv_last_seen", "everyone") ?: "everyone",
            privacyOnline = prefs.getString("priv_online", "everyone") ?: "everyone",
            privacyProfilePhoto = prefs.getString("priv_photo", "everyone") ?: "everyone",
            privacyAbout = prefs.getString("priv_about", "everyone") ?: "everyone",
            privacyStatus = prefs.getString("priv_status", "contacts") ?: "contacts",
            privacyGroups = prefs.getString("priv_groups", "everyone") ?: "everyone",
            readReceipts = prefs.getBoolean("priv_read_receipts", true),
            typingIndicators = prefs.getBoolean("priv_typing_indicators", true),
            broadcastOwnPresence = prefs.getBoolean("priv_broadcast_presence", true),
            contactNameFormat = runCatching {
                ContactNameFormat.valueOf(prefs.getString("contact_name_format", ContactNameFormat.SAVED_NAME.name)!!)
            }.getOrDefault(ContactNameFormat.SAVED_NAME),
            hideSensitivePreviews = prefs.getBoolean("hide_sensitive_previews", false),
            biometricLockEnabled = prefs.getBoolean("biometric_lock_enabled", false),
            autoLockTimeoutSecs = prefs.getInt("auto_lock_timeout_secs", 0),
        )
    }

    fun saveSettings(s: AppSettings) {
        val slotsJson = JSONArray().apply { s.storedSlots.forEach { put(it) } }.toString()
        val ct = s.customTheme
        prefs.edit()
            .putString("active_slot", s.activeSlot)
            .putString("stored_slots", slotsJson)
            .putString("theme_mode", s.themeMode.name.lowercase())
            .putString("locale", s.locale.code)
            .putBoolean("enter_to_send", s.enterToSend)
            .putBoolean("spell_check", s.spellCheck)
            .putBoolean("replace_emoji", s.replaceEmoji)
            .putBoolean("autoplay_media", s.autoplayMedia)
            .putBoolean("notifications_enabled", s.notificationsEnabled)
            .putBoolean("notification_sound", s.notificationSound)
            .putBoolean("message_preview", s.messagePreview)
            .putBoolean("notif_messages", s.notifMessages)
            .putBoolean("notif_media", s.notifMedia)
            .putBoolean("notif_status", s.notifStatus)
            .putBoolean("notif_exports", s.notifExports)
            .putBoolean("notif_app", s.notifApp)
            .putBoolean("auto_download_media", s.autoDownloadMedia)
            .putInt("media_retention_days", s.mediaRetentionDays)
            .putBoolean("animations_enabled", s.animationsEnabled)
            .putBoolean("hd_media_default", s.hdMediaDefault)
            .putInt("cache_cap_mb", s.cacheCapMb)
            .putBoolean("debug_logging", s.debugLogging)
            .putBoolean("security_notifications", s.securityNotifications)
            .putInt("default_disappearing_secs", s.defaultDisappearingSecs)
            .putString("priv_last_seen", s.privacyLastSeen)
            .putString("priv_online", s.privacyOnline)
            .putString("priv_photo", s.privacyProfilePhoto)
            .putString("priv_about", s.privacyAbout)
            .putString("priv_status", s.privacyStatus)
            .putString("priv_groups", s.privacyGroups)
            .putBoolean("priv_read_receipts", s.readReceipts)
            .putBoolean("priv_typing_indicators", s.typingIndicators)
            .putBoolean("priv_broadcast_presence", s.broadcastOwnPresence)
            .putString("contact_name_format", s.contactNameFormat.name)
            .putBoolean("hide_sensitive_previews", s.hideSensitivePreviews)
            .putBoolean("biometric_lock_enabled", s.biometricLockEnabled)
            .putInt("auto_lock_timeout_secs", s.autoLockTimeoutSecs)
            .putBoolean("ct_enabled", ct.enabled)
            .putString("ct_accent", ct.accent.name)
            .putBoolean("ct_grad_enabled", ct.gradientEnabled)
            .putString("ct_grad_from", ct.gradientFrom)
            .putString("ct_grad_to", ct.gradientTo)
            .putInt("ct_radius_x100", ct.radiusScaleX100)
            .putString("ct_surface", ct.surfaceHex)
            .putString("ct_bubble_in", ct.bubbleInHex)
            .putString("ct_bubble_out", ct.bubbleOutHex)
            .putString("ct_text_primary", ct.textPrimaryHex)
            .putFloat("ct_saturation", ct.saturation)
            .putFloat("ct_contrast", ct.contrast)
            .putString("ct_wallpaper", ct.wallpaper.name)
            .apply()
    }

    fun getAppLockCode(): StoredLockCode? {
        val salt = prefs.getString("app_lock_salt", null) ?: return null
        val digest = prefs.getString("app_lock_digest", null) ?: return null
        return StoredLockCode(salt, digest)
    }

    fun setAppLockCode(code: StoredLockCode?) {
        val e = prefs.edit()
        if (code == null) {
            e.remove("app_lock_salt").remove("app_lock_digest")
        } else {
            e.putString("app_lock_salt", code.saltHex).putString("app_lock_digest", code.digestHex)
        }
        e.apply()
    }

    fun getChatLockCode(): StoredLockCode? {
        val salt = prefs.getString("chat_lock_salt", null) ?: return null
        val digest = prefs.getString("chat_lock_digest", null) ?: return null
        return StoredLockCode(salt, digest)
    }

    fun setChatLockCode(code: StoredLockCode?) {
        val e = prefs.edit()
        if (code == null) {
            e.remove("chat_lock_salt").remove("chat_lock_digest")
        } else {
            e.putString("chat_lock_salt", code.saltHex).putString("chat_lock_digest", code.digestHex)
        }
        e.apply()
    }

    fun loadBugIssues(): List<BugIssue> {
        val raw = prefs.getString("bug_issues", "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                BugIssue(
                    fingerprint = o.getString("fp"),
                    subsystem = o.optString("sub", "unknown"),
                    operation = o.optString("op", ""),
                    message = o.optString("msg", ""),
                    severity = runCatching { BugSeverity.valueOf(o.optString("sev", "ERROR")) }.getOrDefault(BugSeverity.ERROR),
                    state = runCatching { BugState.valueOf(o.optString("st", "NEW")) }.getOrDefault(BugState.NEW),
                    count = o.optInt("cnt", 1),
                    firstSeen = o.optLong("fs", 0L),
                    lastSeen = o.optLong("ls", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveBugIssues(issues: List<BugIssue>) {
        val arr = JSONArray()
        for (item in issues.take(50)) {
            arr.put(
                JSONObject()
                    .put("fp", item.fingerprint)
                    .put("sub", item.subsystem)
                    .put("op", item.operation)
                    .put("msg", item.message)
                    .put("sev", item.severity.name)
                    .put("st", item.state.name)
                    .put("cnt", item.count)
                    .put("fs", item.firstSeen)
                    .put("ls", item.lastSeen),
            )
        }
        prefs.edit().putString("bug_issues", arr.toString()).apply()
    }

    fun saveRegisteredAccount(phoneDigits: String, displayName: String, about: String) {
        prefs.edit()
            .putBoolean("reg_signed_up", true)
            .putString("reg_phone", phoneDigits)
            .putString("reg_name", displayName)
            .putString("reg_about", about)
            .apply()
    }

    fun loadRegisteredAccount(): Triple<String, String, String>? {
        if (!prefs.getBoolean("reg_signed_up", false)) return null
        val phone = prefs.getString("reg_phone", null)?.takeIf { it.isNotBlank() } ?: return null
        val name = prefs.getString("reg_name", null)?.takeIf { it.isNotBlank() } ?: "+$phone"
        val about = prefs.getString("reg_about", null) ?: "Hey there! I am using P Life."
        return Triple(phone, name, about)
    }

    fun setLastBackgroundMs(ms: Long) {
        prefs.edit().putLong("last_background_ms", ms).apply()
    }

    fun getLastBackgroundMs(): Long = prefs.getLong("last_background_ms", 0L)

    fun clearRegisteredAccount() {
        prefs.edit()
            .remove("reg_signed_up")
            .remove("reg_phone")
            .remove("reg_name")
            .remove("reg_about")
            .apply()
    }
}
