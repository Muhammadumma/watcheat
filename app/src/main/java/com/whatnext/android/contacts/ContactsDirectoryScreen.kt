package com.whatnext.android.contacts

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.VerifiedBadge
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils

private enum class ContactSortMode(val label: String) {
    NAME_ASC("Name A–Z"),
    RECENT("Recent"),
    ONLINE_FIRST("Online first"),
    SAVED_ONLY("Saved only"),
}

@Composable
fun ContactsDirectoryScreen(
    state: AppState,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onStartCall: (String, String, Boolean) -> Unit,
    onChangeNameFormat: (ContactNameFormat) -> Unit,
    onSetCustomName: (String, String?) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var query by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(ContactSortMode.NAME_ASC) }
    var selectedContact by remember { mutableStateOf<Chat?>(null) }
    var editingCustomName by remember { mutableStateOf<Chat?>(null) }

    val contacts = remember(state.chats, query, sortMode, state.settings.contactNameFormat) {
        val base = state.chats.filter { it.kind == ChatKind.DM && !it.metaAi }
        val filtered = base.filter { c ->
            if (sortMode == ContactSortMode.SAVED_ONLY && !c.saved) return@filter false
            if (query.isBlank()) return@filter true
            val q = query.trim().lowercase()
            c.title.lowercase().contains(q) ||
                c.savedContactName.orEmpty().lowercase().contains(q) ||
                c.pushName.orEmpty().lowercase().contains(q) ||
                c.businessName.orEmpty().lowercase().contains(q) ||
                c.customDisplayName.orEmpty().lowercase().contains(q) ||
                c.phoneNumber.orEmpty().lowercase().contains(q) ||
                c.jid.lowercase().contains(q)
        }
        when (sortMode) {
            ContactSortMode.NAME_ASC, ContactSortMode.SAVED_ONLY ->
                filtered.sortedBy { ContactNameResolver.resolve(it, state.settings.contactNameFormat).primary.lowercase() }
            ContactSortMode.RECENT -> filtered.sortedByDescending { it.timestamp }
            ContactSortMode.ONLINE_FIRST -> filtered.sortedWith(
                compareByDescending<Chat> { it.online }
                    .thenByDescending { it.lastSeen ?: 0L }
                    .thenBy { ContactNameResolver.resolve(it, state.settings.contactNameFormat).primary.lowercase() },
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Contacts & Profiles", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text("${contacts.size} contact(s)", color = colors.textSecondary, fontSize = 12.sp)
            }
        }

        // Transparent note
        Row(
            modifier = Modifier.fillMaxWidth().background(colors.bgTile).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Info, null, tint = colors.accent, modifier = Modifier.size(16.dp))
            Text(
                "Shows only saved names, shared WhatsApp profile names, business names, and authorized presence data. Private registration details are never assumed or accessed.",
                color = colors.textSecondary,
                fontSize = 11.5.sp,
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Search name, @profile, or phone number…", color = colors.textSecondary, fontSize = 13.5.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.textSecondary) },
            singleLine = true,
            shape = RoundedCornerShape(22.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        )

        // Preferred display format picker
        Text("Display name format", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ContactNameFormat.entries.forEach { fmt ->
                WhatNextChip(fmt.label, state.settings.contactNameFormat == fmt, { onChangeNameFormat(fmt) })
            }
        }

        // Sort picker
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ContactSortMode.entries.forEach { sm ->
                FilterChip(
                    selected = sortMode == sm,
                    onClick = { sortMode = sm },
                    label = { Text(sm.label, fontSize = 12.sp) },
                )
            }
        }

        HorizontalDivider(color = colors.border, modifier = Modifier.padding(top = 4.dp))

        if (contacts.isEmpty()) {
            EmptyPlaceholder(Icons.Filled.Contacts, "No matching contacts", "Connect WhatsApp or adjust your search and filter.")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                items(contacts, key = { it.jid }) { c ->
                    val resolved = ContactNameResolver.resolve(c, state.settings.contactNameFormat)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { selectedContact = c }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WhatNextAvatar(
                            name = resolved.primary,
                            seed = c.avatarSeed,
                            size = 46.dp,
                            photoB64 = c.photoB64,
                            online = c.online,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(resolved.primary, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (c.verified) VerifiedBadge(size = 14.dp)
                            }
                            resolved.secondary?.let {
                                Text(it, color = colors.textSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            val presenceText = when {
                                c.online -> "Online now (authorized)"
                                c.lastSeen != null -> "Last seen ${FormatUtils.formatChatListTime(c.lastSeen)}"
                                else -> resolved.sourceLabel
                            }
                            Text(presenceText, color = if (c.online) colors.accent else colors.textFaint, fontSize = 11.5.sp)
                        }
                        IconButton(onClick = { onOpenChat(c.jid) }) {
                            Icon(Icons.Filled.ChatBubbleOutline, contentDescription = "Chat", tint = colors.accent)
                        }
                    }
                }
            }
        }
    }

    selectedContact?.let { c ->
        val resolved = ContactNameResolver.resolve(c, state.settings.contactNameFormat)
        AlertDialog(
            onDismissRequest = { selectedContact = null },
            containerColor = colors.popup,
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    WhatNextAvatar(resolved.primary, c.avatarSeed, size = 44.dp, photoB64 = c.photoB64, online = c.online)
                    Column {
                        Text(resolved.primary, color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                        Text(ContactNameResolver.formatPhone(c), color = colors.textSecondary, fontSize = 12.5.sp)
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileFieldRow("Saved contact name", c.savedContactName ?: "Not saved locally")
                    ProfileFieldRow("WhatsApp profile name", c.pushName ?: "Not shared")
                    ProfileFieldRow("Business display name", c.businessName ?: "None")
                    ProfileFieldRow("Custom display name", c.customDisplayName ?: "Not set")
                    ProfileFieldRow("Phone number", ContactNameResolver.formatPhone(c))
                    ProfileFieldRow("About", c.about ?: "Not available")
                    ProfileFieldRow(
                        "Presence (authorized)",
                        when {
                            c.online -> "Online"
                            c.lastSeen != null -> "Last seen ${FormatUtils.formatChatListTime(c.lastSeen)}"
                            else -> "Hidden or unavailable"
                        },
                    )
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { editingCustomName = c; selectedContact = null }) {
                        Text("Custom name", color = colors.accent)
                    }
                    TextButton(onClick = { onOpenChat(c.jid); selectedContact = null }) {
                        Text("Message", color = colors.accent)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedContact = null }) { Text("Close") }
            },
        )
    }

    editingCustomName?.let { c ->
        var text by remember(c.jid) { mutableStateOf(c.customDisplayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingCustomName = null },
            containerColor = colors.popup,
            title = { Text("Custom display name", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Stored locally on this device only. Leave blank to restore default format.", color = colors.textSecondary, fontSize = 12.5.sp)
                    OutlinedTextField(text, { text = it }, label = { Text("Display name") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { onSetCustomName(c.jid, text.ifBlank { null }); editingCustomName = null }) {
                    Text("Save", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { editingCustomName = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ProfileFieldRow(label: String, value: String) {
    val colors = LocalWhatNextColors.current
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, color = colors.textFaint, fontSize = 11.sp)
        Text(value, color = colors.textPrimary, fontSize = 13.5.sp)
    }
}
