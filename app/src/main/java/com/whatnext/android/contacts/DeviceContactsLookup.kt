package com.whatnext.android.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat

/**
 * Optional local Android Contacts lookup (only when READ_CONTACTS is granted).
 * Normalizes phone numbers by both full digits and trailing 10 digits so
 * international WhatsApp JIDs (+2348148413024) match locally saved numbers
 * (08148413024) reliably.
 */
object DeviceContactsLookup {
    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    /** Builds a map from normalized digit keys (full digits + last 10 digits) to contact display name. */
    fun loadNormalizedContactsMap(context: Context): Map<String, String> {
        if (!hasPermission(context)) return emptyMap()
        val map = LinkedHashMap<String, String>()
        runCatching {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
            )
            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                null,
                null,
                null,
            )?.use { cur ->
                val nameCol = cur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numCol = cur.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cur.moveToNext()) {
                    val name = if (nameCol >= 0) cur.getString(nameCol)?.trim() else null
                    val rawNum = if (numCol >= 0) cur.getString(numCol) else null
                    if (name.isNullOrBlank() || rawNum.isNullOrBlank()) continue
                    val digits = normalizeDigits(rawNum)
                    if (digits.length >= 7) {
                        map.putIfAbsent(digits, name)
                        if (digits.length >= 10) {
                            map.putIfAbsent(digits.takeLast(10), name)
                        }
                    }
                }
            }
        }
        return map
    }

    fun lookupNameForJidOrPhone(contactsMap: Map<String, String>, jid: String, phone: String? = null): String? {
        if (contactsMap.isEmpty()) return null
        val candidates = listOfNotNull(
            phone?.takeIf { it.isNotBlank() },
            jid.substringBefore('@').takeIf { it.isNotBlank() },
        )
        for (c in candidates) {
            val digits = normalizeDigits(c)
            if (digits.length < 7) continue
            contactsMap[digits]?.let { return it }
            if (digits.length >= 10) {
                contactsMap[digits.takeLast(10)]?.let { return it }
            }
        }
        return null
    }

    fun normalizeDigits(raw: String): String = raw.filter { it.isDigit() }
}
