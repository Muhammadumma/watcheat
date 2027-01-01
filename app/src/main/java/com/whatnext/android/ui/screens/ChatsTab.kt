package com.whatnext.android.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.i18n.WhatNextStrings
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.WhatNextColors
import com.whatnext.android.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatsTab(
    state: AppState,
    onOpenChat: (String) -> Unit,
    onOpenArchived: () -> Unit,
    onOpenLocked: () -> Unit,
    onOpenNewChat: () -> Unit,
    onOpenNewGroup: () -> Unit = {},
    onOpenBroadcasts: () -> Unit = {},
    onOpenStarred: () -> Unit = {},
    onOpenBusinessTools: () -> Unit = {},
    onOpenPayments: () -> Unit = {},
    onOpenSettings: () -> Unit,
    onOpenAccountMenu: () -> Unit,
    onOpenGlobalSearch: () -> Unit,
    onOpenContacts: () -> Unit = {},
    onOpenCommunities: () -> Unit = {},
    onOpenPrivacyDashboard: () -> Unit = {},
    onOpenCameraStatus: () -> Unit = {},
    onOpenMediaTools: () -> Unit = {},
    onConnectLiveWhatsapp: () -> Unit = {},
    onRefreshSync: () -> Unit = {},
    onFilterChange: (ChatFilter) -> Unit,
    onLabelSelect: (String?) -> Unit,
    onSearchChange: (String) -> Unit,
    onTogglePin: (String) -> Unit,
    onToggleArchive: (String) -> Unit,
    onToggleMute: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onToggleLock: (String) -> Unit,
    onToggleRead: (Chat) -> Unit,
    onToggleLabelOnChat: (String, String) -> Unit,
    onClearChat: (String) -> Unit,
    onDeleteChat: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val locale = state.settings.locale
    var menuChat by remember { mutableStateOf<Chat?>(null) }
    var labelSheetChat by remember { mutableStateOf<Chat?>(null) }
    var showTopMenu by remember { mutableStateOf(false) }
    val selectedJids = remember { mutableStateListOf<String>() }
    val multiSelectMode = selectedJids.isNotEmpty()

    val q = state.searchQuery.trim()
    val visibleChats = remember(state.chats, state.chatFilter, state.selectedLabelId, q, state.settings.contactNameFormat) {
        state.chats.filter { chat ->
            if (chat.kind == ChatKind.CHANNEL) return@filter false
            if (chat.locked) return@filter false
            if (q.isNotEmpty()) {
                val resolved = ContactNameResolver.resolve(chat, state.settings.contactNameFormat)
                val haystack = "${resolved.primary} ${resolved.secondary.orEmpty()} ${chat.title} ${chat.phoneNumber.orEmpty()} ${chat.preview} ${chat.previewSender.orEmpty()}".lowercase()
                val words = q.lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
                if (!words.all { haystack.contains(it) }) return@filter false
            } else if (chat.archived) {
                return@filter false
            }
            if (state.selectedLabelId != null) {
                if (state.selectedLabelId !in chat.labelIds) return@filter false
            } else {
                when (state.chatFilter) {
                    ChatFilter.ALL -> {}
                    ChatFilter.UNREAD -> if (chat.unreadCount <= 0) return@filter false
                    ChatFilter.FAVORITES -> if (!chat.favorite) return@filter false
                    ChatFilter.GROUPS -> if (chat.kind != ChatKind.GROUP) return@filter false
                }
            }
            true
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Compact WhatsApp-style header (switches to multi-select action bar on long-press)
            if (multiSelectMode) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp).background(colors.chipActive).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { selectedJids.clear() }) {
                            Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = colors.textPrimary)
                        }
                        Text("${selectedJids.size}", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row {
                        IconButton(onClick = { selectedJids.toList().forEach(onTogglePin); selectedJids.clear() }) {
                            Icon(Icons.Filled.PushPin, contentDescription = "Pin", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { selectedJids.toList().forEach(onToggleMute); selectedJids.clear() }) {
                            Icon(Icons.Filled.VolumeOff, contentDescription = "Mute", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { selectedJids.toList().forEach(onToggleArchive); selectedJids.clear() }) {
                            Icon(Icons.Filled.Archive, contentDescription = "Archive", tint = colors.textPrimary)
                        }
                        IconButton(onClick = {
                            selectedJids.toList().forEach { jid ->
                                state.chats.firstOrNull { it.jid == jid }?.let(onToggleRead)
                            }
                            selectedJids.clear()
                        }) {
                            Icon(Icons.Filled.MarkChatRead, contentDescription = "Mark read", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { selectedJids.toList().forEach(onDeleteChat); selectedJids.clear() }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = colors.danger)
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (state.isDemo) "P Life • Demo" else "P Life",
                        color = if (colors.isDark) colors.textPrimary else colors.accent,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onOpenCameraStatus) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = "Add status", tint = colors.textPrimary, modifier = Modifier.size(22.dp))
                        }
                        IconButton(onClick = onOpenGlobalSearch) {
                            Icon(Icons.Filled.Search, contentDescription = "Search", tint = colors.textPrimary, modifier = Modifier.size(23.dp))
                        }
                        Box {
                            IconButton(onClick = { showTopMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = colors.textPrimary, modifier = Modifier.size(23.dp))
                            }
                            DropdownMenu(expanded = showTopMenu, onDismissRequest = { showTopMenu = false }, containerColor = colors.popup) {
                                DropdownMenuItem(text = { Text(WhatNextStrings.t("chats.new_group", locale), color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenNewGroup() })
                                DropdownMenuItem(text = { Text(WhatNextStrings.t("chats.broadcast_lists", locale), color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenBroadcasts() })
                                DropdownMenuItem(text = { Text("Contacts & Profiles", color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenContacts() })
                                DropdownMenuItem(text = { Text("Communities", color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenCommunities() })
                                DropdownMenuItem(text = { Text("Presence & Privacy", color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenPrivacyDashboard() })
                                DropdownMenuItem(text = { Text("Storage & Media Tools", color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenMediaTools() })
                                DropdownMenuItem(text = { Text(WhatNextStrings.t("profile.starred_messages", locale), color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenStarred() })
                                DropdownMenuItem(text = { Text(WhatNextStrings.t("business.tools", locale), color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenBusinessTools() })
                                if (!state.isDemo && !state.isLocalOnly) {
                                    DropdownMenuItem(text = { Text("Refresh sync", color = colors.textPrimary) }, onClick = { showTopMenu = false; onRefreshSync() })
                                }
                                DropdownMenuItem(text = { Text(WhatNextStrings.t("nav.settings", locale), color = colors.textPrimary) }, onClick = { showTopMenu = false; onOpenSettings() })
                            }
                        }
                    }
                }
            }

            // Local-only offline signup banner with 1-tap upgrade to real WhatsApp link
            if (state.isLocalOnly && !state.isDemo) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.chipActive)
                        .clickable(onClick = onConnectLiveWhatsapp)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Link, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Offline local mode — Tap here to link WhatsApp & chat with real WhatsApp users",
                        color = colors.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
                }
            }

            // Connection banner (silent when online)
            if (state.connectionBanner != ConnectionBannerState.ONLINE) {
                val (bg, text) = when (state.connectionBanner) {
                    ConnectionBannerState.RECONNECTING -> colors.warning.copy(alpha = 0.2f) to "Connecting…"
                    ConnectionBannerState.SYNC_PAUSED -> colors.warning.copy(alpha = 0.2f) to "Sync paused"
                    ConnectionBannerState.OFFLINE -> colors.bgTile to "Offline — waiting for network"
                    ConnectionBannerState.CRASHED -> colors.danger.copy(alpha = 0.2f) to "Connection restarted"
                    ConnectionBannerState.BANNED -> colors.danger.copy(alpha = 0.2f) to "Account temporarily restricted"
                    ConnectionBannerState.ONLINE -> colors.bgTile to ""
                }
                Row(
                    modifier = Modifier.fillMaxWidth().background(bg).padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.Info, contentDescription = null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                    Text(text, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }

            // History sync progress banner
            if (!state.isDemo && !state.isLocalOnly && (state.isSyncingHistory || (state.syncPercent != null && state.syncPercent < 100))) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.chipActive)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        color = colors.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        val pctText = state.syncPercent?.let { " $it%" } ?: ""
                        Text(
                            text = "Syncing WhatsApp chats…$pctText",
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (state.chats.isEmpty()) {
                            Text(
                                text = "Keep WhatsApp open on your phone for a moment",
                                color = colors.textSecondary,
                                fontSize = 11.5.sp,
                            )
                        }
                    }
                }
            }

            // Compact Search pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.bgSearch)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(19.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (state.searchQuery.isEmpty()) {
                        Text(
                            text = "Search…",
                            color = colors.textSecondary,
                            fontSize = 14.5.sp,
                        )
                    }
                    BasicTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        singleLine = true,
                        textStyle = TextStyle(color = colors.textPrimary, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (state.searchQuery.isNotEmpty()) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Clear",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(18.dp).clickable { onSearchChange("") },
                    )
                }
            }

            // Filter chips + custom label chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WhatNextChip(WhatNextStrings.t("chats.filter_all", locale), state.selectedLabelId == null && state.chatFilter == ChatFilter.ALL, { onFilterChange(ChatFilter.ALL) })
                val unreadLabel = if (state.totalUnreadChats > 0) "${WhatNextStrings.t("chats.filter_unread", locale)} ${state.totalUnreadChats}" else WhatNextStrings.t("chats.filter_unread", locale)
                WhatNextChip(unreadLabel, state.selectedLabelId == null && state.chatFilter == ChatFilter.UNREAD, { onFilterChange(ChatFilter.UNREAD) })
                WhatNextChip(WhatNextStrings.t("chats.filter_favorites", locale), state.selectedLabelId == null && state.chatFilter == ChatFilter.FAVORITES, { onFilterChange(ChatFilter.FAVORITES) })
                WhatNextChip(WhatNextStrings.t("chats.filter_groups", locale), state.selectedLabelId == null && state.chatFilter == ChatFilter.GROUPS, { onFilterChange(ChatFilter.GROUPS) })
                for (lbl in state.labels) {
                    val dot = WhatNextColors.LABEL_PALETTE[lbl.colorIndex.mod(WhatNextColors.LABEL_PALETTE.size)]
                    WhatNextChip(
                        label = lbl.name,
                        selected = state.selectedLabelId == lbl.id,
                        leadingDotColor = dot,
                        onClick = { onLabelSelect(lbl.id) },
                    )
                }
            }

            // Chat list
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
                if (q.isEmpty() && state.chatFilter == ChatFilter.ALL && state.selectedLabelId == null) {
                    if (state.lockedCount > 0) {
                        item(key = "row_locked") {
                            FolderRow(Icons.Filled.Lock, WhatNextStrings.t("nav.locked", locale), state.lockedCount, onOpenLocked)
                        }
                    }
                    if (state.archivedCount > 0) {
                        item(key = "row_archived") {
                            FolderRow(Icons.Filled.Archive, WhatNextStrings.t("nav.archived", locale), state.archivedCount, onOpenArchived)
                        }
                    }
                }
                if (visibleChats.isEmpty()) {
                    item {
                        if (q.isEmpty() && !state.isDemo && !state.isLocalOnly && (state.isSyncingHistory || state.connectionBanner == ConnectionBannerState.RECONNECTING)) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 64.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(color = colors.accent, strokeWidth = 3.dp)
                                Text(
                                    text = "Syncing your WhatsApp chats…${state.syncPercent?.let { " ($it%)" } ?: ""}",
                                    color = colors.textPrimary,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Keep WhatsApp open on your phone for a moment while your recent chats transfer.",
                                    color = colors.textSecondary,
                                    fontSize = 13.5.sp,
                                )
                                OutlinedButton(onClick = onRefreshSync) {
                                    Text("Refresh sync", color = colors.accent)
                                }
                            }
                        } else if (q.isEmpty() && !state.isDemo && !state.isLocalOnly) {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                EmptyPlaceholder(
                                    icon = Icons.Filled.ChatBubbleOutline,
                                    title = "No chats yet",
                                    subtitle = "Tap Refresh sync to pull your WhatsApp chats, or start a new conversation.",
                                )
                                OutlinedButton(onClick = onRefreshSync) {
                                    Text("Sync / Refresh", color = colors.accent)
                                }
                            }
                        } else {
                            EmptyPlaceholder(
                                icon = Icons.Filled.ChatBubbleOutline,
                                title = if (q.isNotEmpty()) "No chats matching \"$q\"" else "No chats yet",
                                subtitle = if (q.isNotEmpty()) "Try a different keyword or clear the search." else "Tap the button below to start a conversation.",
                            )
                        }
                    }
                } else {
                    items(visibleChats, key = { it.jid }) { chat ->
                        val isSelected = chat.jid in selectedJids
                        ChatRowItem(
                            chat = chat,
                            labels = state.labels,
                            nameFormat = state.settings.contactNameFormat,
                            hidePreviews = state.settings.hideSensitivePreviews,
                            selected = isSelected,
                            onClick = {
                                if (multiSelectMode) {
                                    if (isSelected) selectedJids.remove(chat.jid) else selectedJids.add(chat.jid)
                                } else {
                                    onOpenChat(chat.jid)
                                }
                            },
                            onLongClick = {
                                if (multiSelectMode) {
                                    if (isSelected) selectedJids.remove(chat.jid) else selectedJids.add(chat.jid)
                                } else {
                                    selectedJids.add(chat.jid)
                                }
                            },
                        )
                    }
                }
            }
        }

        // Single clean New Chat FAB (no Meta AI clutter)
        FloatingActionButton(
            onClick = onOpenNewChat,
            containerColor = colors.accent,
            contentColor = colors.onAccent,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
        ) {
            Icon(Icons.Filled.AddComment, contentDescription = "New chat")
        }
    }

    menuChat?.let { chat ->
        ModalBottomSheet(
            onDismissRequest = { menuChat = null },
            containerColor = colors.popup,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    text = chat.title,
                    color = colors.textPrimary,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                )
                HorizontalDivider(color = colors.border)
                SheetActionRow(if (chat.pinned) Icons.Filled.PushPin else Icons.Filled.PushPin, if (chat.pinned) "Unpin chat" else "Pin chat") { onTogglePin(chat.jid); menuChat = null }
                SheetActionRow(Icons.Filled.Archive, if (chat.archived) "Unarchive chat" else "Archive chat") { onToggleArchive(chat.jid); menuChat = null }
                SheetActionRow(if (chat.muted) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff, if (chat.muted) "Unmute notifications" else "Mute notifications") { onToggleMute(chat.jid); menuChat = null }
                SheetActionRow(Icons.Filled.MarkChatRead, if (chat.unreadCount > 0) "Mark as read" else "Mark as unread") { onToggleRead(chat); menuChat = null }
                SheetActionRow(Icons.Filled.Favorite, if (chat.favorite) "Remove from favorites" else "Add to favorites") { onToggleFavorite(chat.jid); menuChat = null }
                SheetActionRow(Icons.Filled.Label, "Labels") { labelSheetChat = chat; menuChat = null }
                SheetActionRow(Icons.Filled.Lock, if (chat.locked) "Unlock chat" else "Lock chat") { onToggleLock(chat.jid); menuChat = null }
                SheetActionRow(Icons.Filled.DeleteSweep, "Clear chat") { onClearChat(chat.jid); menuChat = null }
                SheetActionRow(Icons.Filled.Delete, "Delete chat", danger = true) { onDeleteChat(chat.jid); menuChat = null }
            }
        }
    }

    labelSheetChat?.let { chat ->
        val fresh = state.chats.firstOrNull { it.jid == chat.jid } ?: chat
        ModalBottomSheet(onDismissRequest = { labelSheetChat = null }, containerColor = colors.popup) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text("Labels for ${fresh.title}", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
                if (state.labels.isEmpty()) {
                    Text("No labels created yet. Manage labels in Settings.", color = colors.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(20.dp))
                } else {
                    for (lbl in state.labels) {
                        val active = lbl.id in fresh.labelIds
                        val dot = WhatNextColors.LABEL_PALETTE[lbl.colorIndex.mod(WhatNextColors.LABEL_PALETTE.size)]
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onToggleLabelOnChat(fresh.jid, lbl.id) }.padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.size(14.dp).clip(CircleShape).background(dot))
                                Text(lbl.name, color = colors.textPrimary, fontSize = 15.sp)
                            }
                            Checkbox(checked = active, onCheckedChange = { onToggleLabelOnChat(fresh.jid, lbl.id) }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, count: Int, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Icon(icon, contentDescription = null, tint = colors.accent, modifier = Modifier.size(22.dp))
            Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
        }
        Text(count.toString(), color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatRowItem(
    chat: Chat,
    labels: List<ChatLabel> = emptyList(),
    nameFormat: ContactNameFormat = ContactNameFormat.SAVED_NAME,
    hidePreviews: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    val resolvedName = if (chat.kind == ChatKind.DM && !chat.metaAi) {
        ContactNameResolver.resolve(chat, nameFormat)
    } else null
    val displayTitle = resolvedName?.primary ?: chat.title
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.chipActive.copy(alpha = 0.65f) else colors.bgPanel)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        WhatNextAvatar(
            name = displayTitle,
            seed = chat.avatarSeed,
            size = 48.dp,
            photoB64 = chat.photoB64,
            isGroup = chat.kind == ChatKind.GROUP,
            isChannel = chat.kind == ChatKind.CHANNEL,
            isMetaAi = chat.metaAi,
            isOwn = chat.own,
            online = chat.online,
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = if (chat.own) "$displayTitle (You)" else displayTitle,
                        color = colors.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (chat.verified) VerifiedBadge(size = 14.dp, isMetaAi = chat.metaAi)
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = FormatUtils.formatChatListTime(chat.timestamp),
                    color = if (chat.unreadCount > 0 && !chat.muted) colors.accent else colors.textFaint,
                    fontSize = 11.5.sp,
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        hidePreviews -> Text("Message preview hidden", color = colors.textFaint, fontSize = 13.5.sp, fontStyle = FontStyle.Italic)
                        chat.typing -> Text("typing…", color = colors.accent, fontSize = 14.sp, fontStyle = FontStyle.Italic)
                        chat.draft.isNotBlank() -> {
                            Text("Draft: ", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(chat.draft, color = colors.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        else -> {
                            DeliveryTicks(chat.previewDelivery, size = 15.dp)
                            val line = if (!chat.previewSender.isNullOrBlank()) "${chat.previewSender}: ${chat.preview}" else chat.preview
                            Text(line, color = colors.textSecondary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (chat.pinned) Icon(Icons.Filled.PushPin, contentDescription = "Pinned", tint = colors.textFaint, modifier = Modifier.size(16.dp))
                    if (chat.muted) Icon(Icons.Filled.VolumeOff, contentDescription = "Muted", tint = colors.textFaint, modifier = Modifier.size(16.dp))
                    if (chat.mentionCount > 0) {
                        Box(
                            modifier = Modifier.size(20.dp).clip(CircleShape).background(colors.badgeBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("@", color = colors.badgeText, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    if (chat.unreadCount > 0) {
                        val (bFill, bText) = if (chat.muted) colors.mutedBadge() else (colors.badgeBg to colors.badgeText)
                        Box(
                            modifier = Modifier.defaultMinSize(minWidth = 20.dp).height(20.dp).clip(RoundedCornerShape(10.dp)).background(bFill).padding(horizontal = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(chat.unreadCount.toString(), color = bText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (chat.labelIds.isNotEmpty() && labels.isNotEmpty()) {
                val matched = labels.filter { it.id in chat.labelIds }
                if (matched.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(top = 1.dp)) {
                        matched.take(3).forEach { lbl ->
                            val c = WhatNextColors.LABEL_PALETTE[lbl.colorIndex.mod(WhatNextColors.LABEL_PALETTE.size)]
                            Box(
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(c.copy(alpha = 0.22f)).padding(horizontal = 5.dp, vertical = 1.dp),
                            ) {
                                Text(lbl.name, color = c, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val tint = if (danger) colors.danger else colors.textPrimary
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(icon, contentDescription = null, tint = if (danger) colors.danger else colors.textSecondary, modifier = Modifier.size(22.dp))
        Text(label, color = tint, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}
