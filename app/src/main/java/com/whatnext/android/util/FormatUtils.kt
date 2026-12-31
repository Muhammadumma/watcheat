package com.whatnext.android.util

import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

/** Pure formatting, identity, and lock-code utilities ported from WhatNext core. */
object FormatUtils {
    private val msgCounter = AtomicLong(0)
    private const val HEX_UPPER = "0123456789ABCDEF"

    /** Exact JID-based avatar seed (0..251). */
    fun avatarSeedForJid(jid: String): Int {
        var h = 2166136261u
        for (b in jid.encodeToByteArray()) {
            h = (h xor (b.toUInt() and 0xFFu)) * 16777619u
        }
        return (h % 252u).toInt()
    }

    fun isMetaAiJid(jid: String): Boolean =
        jid.endsWith("@bot") || jid == "13135550002@s.whatsapp.net"

    fun phoneDigits(raw: String): String? {
        val digits = raw.filter { it in '0'..'9' }
        return if (digits.length in 7..15) digits else null
    }

    /**
     * Combine a country dial code (e.g. "234", "+62", "1") and local subscriber input
     * (e.g. "0803 123 4567", "+234 803 123 4567") into valid international E.164 digits.
     * Strips leading trunk zeros and avoids duplicating the dial code when already pasted.
     */
    fun combineDialAndLocal(dialCode: String, localInput: String): String? {
        val dial = dialCode.filter { it in '0'..'9' }
        val trimmed = localInput.trim()
        var local = trimmed.filter { it in '0'..'9' }
        if (local.isEmpty()) return null
        // If user pasted full international number with '+', don't prepend dial again
        if (trimmed.startsWith("+") && local.length in 7..15) {
            return local
        }
        // Avoid duplicating dial code if user pasted it without '+'
        if (dial.isNotEmpty() && local.startsWith(dial) && local.length > dial.length + 6) {
            local = local.removePrefix(dial)
        }
        // Strip national trunk prefix leading '0's (e.g. 0803... -> 803...)
        local = local.trimStart('0')
        if (local.isEmpty()) return null
        return phoneDigits(dial + local)
    }

    /** Mint protocol message ID matching backend::mint_message_id ("3EB0" + 18 hex chars). */
    fun mintMessageId(): String {
        val bytes = ByteArray(9)
        SecureRandom().nextBytes(bytes)
        val c = msgCounter.incrementAndGet()
        bytes[8] = (bytes[8].toInt() xor (c and 0xFF).toInt()).toByte()
        val sb = StringBuilder(22).append("3EB0")
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX_UPPER[v ushr 4]).append(HEX_UPPER[v and 0x0F])
        }
        return sb.toString()
    }

    fun formatClock(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        val sdf = SimpleDateFormat("HH:mm", Locale.getDefault())
        return sdf.format(Date(epochSec * 1000L))
    }

    fun formatChatListTime(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        val msgCal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
        val nowCal = Calendar.getInstance()
        return when {
            isSameDay(msgCal, nowCal) -> SimpleDateFormat("HH:mm", Locale.getDefault()).format(msgCal.time)
            isYesterday(msgCal, nowCal) -> "Yesterday"
            nowCal.timeInMillis - msgCal.timeInMillis < 6L * 86_400_000L ->
                SimpleDateFormat("EEE", Locale.getDefault()).format(msgCal.time)
            else -> SimpleDateFormat("dd/MM/yy", Locale.getDefault()).format(msgCal.time)
        }
    }

    fun formatDateDivider(epochSec: Long): String {
        if (epochSec <= 0L) return ""
        val msgCal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
        val nowCal = Calendar.getInstance()
        return when {
            isSameDay(msgCal, nowCal) -> "Today"
            isYesterday(msgCal, nowCal) -> "Yesterday"
            nowCal.timeInMillis - msgCal.timeInMillis < 6L * 86_400_000L ->
                SimpleDateFormat("EEEE", Locale.getDefault()).format(msgCal.time)
            else -> SimpleDateFormat("MMMM d, yyyy", Locale.getDefault()).format(msgCal.time)
        }
    }

    fun formatDuration(seconds: Int): String {
        val s = abs(seconds)
        val m = s / 60
        val rem = s % 60
        return if (m >= 60) {
            val h = m / 60
            String.format(Locale.US, "%d:%02d:%02d", h, m % 60, rem)
        } else {
            String.format(Locale.US, "%d:%02d", m, rem)
        }
    }

    fun formatBytes(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    }

    fun formatMoney(amount1000: Long?, currency: String?): String {
        if (amount1000 == null) return ""
        val major = amount1000 / 1000.0
        val cur = currency.orEmpty().ifBlank { "USD" }
        return String.format(Locale.US, "%s %.2f", cur, major)
    }

    fun formatFollowers(count: Long): String = when {
        count >= 1_000_000 -> String.format(Locale.US, "%.1fM", count / 1_000_000.0)
        count >= 1_000 -> String.format(Locale.US, "%.1fK", count / 1_000.0)
        else -> count.toString()
    }

    private fun isSameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) &&
            a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    private fun isYesterday(a: Calendar, now: Calendar): Boolean {
        val y = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return isSameDay(a, y)
    }
}

/** Iterated salted SHA-256 lock code (matches crates/core/src/lockcode.rs exactly: 20,000 rounds). */
data class StoredLockCode(val saltHex: String, val digestHex: String) {
    fun verify(code: String): Boolean {
        if (code.isEmpty()) return false
        val salt = hexToBytes(saltHex) ?: return false
        val expected = hexToBytes(digestHex) ?: return false
        if (salt.size != SALT_BYTES || expected.size != 32) return false
        val candidate = digestOf(salt, code)
        var diff = 0
        for (i in 0 until 32) diff = diff or (candidate[i].toInt() xor expected[i].toInt())
        return diff == 0
    }

    companion object {
        const val MIN_CODE_LEN = 4
        private const val SALT_BYTES = 16
        private const val ITERATIONS = 20_000

        fun create(code: String): StoredLockCode {
            val salt = ByteArray(SALT_BYTES)
            SecureRandom().nextBytes(salt)
            return withSalt(code, salt)
        }

        fun withSalt(code: String, salt: ByteArray): StoredLockCode =
            StoredLockCode(bytesToHex(salt), bytesToHex(digestOf(salt, code)))

        private fun digestOf(salt: ByteArray, code: String): ByteArray {
            val md = MessageDigest.getInstance("SHA-256")
            md.update(salt)
            md.update(code.encodeToByteArray())
            var out = md.digest()
            for (i in 1 until ITERATIONS) {
                md.reset()
                md.update(out)
                md.update(salt)
                out = md.digest()
            }
            return out
        }

        fun bytesToHex(bytes: ByteArray): String = buildString(bytes.size * 2) {
            for (b in bytes) {
                val v = b.toInt() and 0xFF
                append("0123456789abcdef"[v ushr 4])
                append("0123456789abcdef"[v and 0x0F])
            }
        }

        fun hexToBytes(hex: String): ByteArray? {
            if (hex.length % 2 != 0) return null
            return try {
                ByteArray(hex.length / 2) { i -> hex.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            } catch (_: Exception) {
                null
            }
        }
    }
}
