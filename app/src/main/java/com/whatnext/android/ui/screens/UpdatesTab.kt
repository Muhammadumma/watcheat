package com.whatnext.android.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.model.*
import com.whatnext.android.status.SavedStatusMedia
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.status.StatusViewerOverlay
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.WhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Clean WhatsApp-inspired Updates tab matching Screenshot 11:
 *   - Compact header: Updates, Search, Overflow (Status privacy, Saved media, Explore/Create channel)
 *   - Compact Status section: My Status / Add status (+ badge), Recent updates (green ring),
 *     Viewed updates (muted ring), collapsible Muted updates
 *   - Channels list below
 *   - Dual FABs: small pencil (text status) + primary camera (opens minimal AddStatusSheet + Studio)
 */
@Composable
fun UpdatesTab(
    state: AppState,
    onOpenChannel: (String) -> Unit,
    onFollowChannel: (Channel) -> Unit,
    onCreateChannel: (String, String) -> Unit,
    onPostTextStatus: (String, Long, Int) -> Unit,
    onPostMediaStatus: (MediaKind, ByteArray, String, String, String?, Int) -> Unit = { _, _, _, _, _, _ -> },
    onMarkStatusSeen: (String) -> Unit,
    onRequestStatusMedia: (StatusPost) -> Unit = {},
    onCancelStatusMedia: (String) -> Unit = {},
    onToggleStatusHeart: (String) -> Unit,
    onReplyStatus: (String, String) -> Unit,
    onToggleStatusMute: (String) -> Unit = {},
    onUpdateStatusPrivacy: (StatusAudienceMode) -> Unit = {},
    onOpenAddStatusPicker: () -> Unit = {},
    onOpenMediaInStudio: (File, Boolean) -> Unit = { _, _ -> },
    onShowToast: (String) -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var viewerItems by remember { mutableStateOf<List<StatusPost>?>(null) }
    var viewerStartIdx by remember { mutableIntStateOf(0) }
    var showTextComposer by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var showDirectory by remember { mutableStateOf(false) }
    var showMuted by remember { mutableStateOf(false) }
    var showStatusPrivacy by remember { mutableStateOf(false) }
    var showSavedSheet by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var savedMedia by remember { mutableStateOf(emptyList<SavedStatusMedia>()) }
    var renamingFile by remember { mutableStateOf<SavedStatusMedia?>(null) }
    var dirCategory by remember { mutableStateOf("Most active") }

    val authorPhotos = remember(state.chats) { state.chats.associate { it.jid to it.photoB64 } }
    val nameFormat = state.settings.contactNameFormat

    fun resolveAuthorName(st: StatusPost): String =
        if (st.fromMe) "My status"
        else ContactNameResolver.resolveForJid(state.chats, st.authorJid, nameFormat, st.authorName)

    val ownStatuses = remember(state.statuses) { state.statuses.filter { it.fromMe }.sortedBy { it.timestamp } }
    val recentGroups = remember(state.statuses, searchQuery, state.chats, nameFormat) {
        state.statuses.filter { !it.fromMe && !it.muted && !it.seen }
            .groupBy { it.authorJid }
            .values
            .map { list -> list.sortedBy { it.timestamp } }
            .filter { grp ->
                searchQuery.isBlank() || resolveAuthorName(grp.last()).contains(searchQuery, ignoreCase = true)
            }
            .sortedByDescending { it.last().timestamp }
    }
    val viewedGroups = remember(state.statuses, searchQuery, state.chats, nameFormat) {
        state.statuses.filter { !it.fromMe && !it.muted && it.seen }
            .groupBy { it.authorJid }
            .values
            .map { list -> list.sortedBy { it.timestamp } }
            .filter { grp ->
                searchQuery.isBlank() || resolveAuthorName(grp.last()).contains(searchQuery, ignoreCase = true)
            }
            .sortedByDescending { it.last().timestamp }
    }
    val mutedStatuses = remember(state.statuses) { state.statuses.filter { !it.fromMe && it.muted } }
    val filteredChannels = remember(state.channels, searchQuery) {
        if (searchQuery.isBlank()) state.channels
        else state.channels.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    val activeViewerItems = viewerItems?.map { old ->
        state.statuses.firstOrNull { it.id == old.id } ?: old
    }

    fun openStatusGroup(group: List<StatusPost>, startIdx: Int = 0) {
        if (group.isEmpty()) return
        viewerItems = group
        viewerStartIdx = startIdx
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 128.dp)) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Updates", color = colors.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Row {
                        IconButton(onClick = { showSearch = !showSearch; if (!showSearch) searchQuery = "" }) {
                            Icon(Icons.Filled.Search, contentDescription = "Search", tint = colors.textPrimary, modifier = Modifier.size(22.dp))
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "Menu", tint = colors.textPrimary, modifier = Modifier.size(22.dp))
                            }
                            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = colors.popup) {
                                DropdownMenuItem(text = { Text("Status privacy", color = colors.textPrimary) }, onClick = { showMenu = false; showStatusPrivacy = true })
                                DropdownMenuItem(text = { Text("Saved statuses", color = colors.textPrimary) }, onClick = {
                                    showMenu = false
                                    savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                                    showSavedSheet = true
                                })
                                DropdownMenuItem(text = { Text("Find channels", color = colors.textPrimary) }, onClick = { showMenu = false; showDirectory = true })
                                DropdownMenuItem(text = { Text("Create channel", color = colors.textPrimary) }, onClick = { showMenu = false; showCreateChannel = true })
                            }
                        }
                    }
                }
                if (showSearch) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 4.dp)
                            .height(38.dp)
                            .clip(RoundedCornerShape(19.dp))
                            .background(colors.bgSearch)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.Search, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        Box(Modifier.weight(1f)) {
                            if (searchQuery.isEmpty()) Text("Search updates or channels", color = colors.textSecondary, fontSize = 13.5.sp)
                            BasicTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                singleLine = true,
                                textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.5.sp),
                                cursorBrush = SolidColor(colors.accent),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }

            // Status section header
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Status", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = "Status privacy",
                        tint = colors.textFaint,
                        modifier = Modifier.size(16.dp).clickable { showStatusPrivacy = true },
                    )
                }

                // My status / Add status compact row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (ownStatuses.isNotEmpty()) openStatusGroup(ownStatuses)
                            else onOpenAddStatusPicker()
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(modifier = Modifier.size(52.dp)) {
                        WhatNextAvatar(
                            name = state.ownProfile.name,
                            seed = 0,
                            size = 50.dp,
                            photoB64 = state.ownProfile.photoB64,
                            isOwn = true,
                            modifier = if (ownStatuses.isNotEmpty()) {
                                Modifier.border(2.dp, colors.accent, CircleShape).padding(2.dp)
                            } else Modifier,
                        )
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .align(Alignment.BottomEnd)
                                .clip(CircleShape)
                                .background(colors.bgPanel)
                                .padding(1.5.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF25D366))
                                .clickable { onOpenAddStatusPicker() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = "Add status", tint = Color.White, modifier = Modifier.size(13.dp))
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (ownStatuses.isEmpty()) "Add status" else "My status",
                            color = colors.textPrimary,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (ownStatuses.isEmpty()) "Tap to add status update"
                            else "${ownStatuses.size} update(s) • ${FormatUtils.formatChatListTime(ownStatuses.last().timestamp)}",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            // Recent updates (compact circular WhatsApp rows)
            if (recentGroups.isNotEmpty()) {
                item {
                    Text(
                        "Recent updates",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(recentGroups, key = { "recent-${it.first().authorJid}" }) { group ->
                    val head = group.last()
                    val displayName = resolveAuthorName(head)
                    StatusContactRow(
                        name = displayName,
                        timestampLabel = FormatUtils.formatChatListTime(head.timestamp),
                        count = group.size,
                        status = head,
                        avatarPhotoB64 = authorPhotos[head.authorJid],
                        seen = false,
                        onClick = { openStatusGroup(group) },
                    )
                }
            }

            // Viewed updates
            if (viewedGroups.isNotEmpty()) {
                item {
                    Text(
                        "Viewed updates",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
                items(viewedGroups, key = { "viewed-${it.first().authorJid}" }) { group ->
                    val head = group.last()
                    val displayName = resolveAuthorName(head)
                    StatusContactRow(
                        name = displayName,
                        timestampLabel = FormatUtils.formatChatListTime(head.timestamp),
                        count = group.size,
                        status = head,
                        avatarPhotoB64 = authorPhotos[head.authorJid],
                        seen = true,
                        onClick = { openStatusGroup(group) },
                    )
                }
            }

            if (recentGroups.isEmpty() && viewedGroups.isEmpty()) {
                item {
                    Text(
                        "No recent updates yet.",
                        color = colors.textFaint,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Muted updates (collapsible)
            if (mutedStatuses.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showMuted = !showMuted }.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Muted updates (${mutedStatuses.size})", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        Icon(if (showMuted) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = colors.textSecondary)
                    }
                }
                if (showMuted) {
                    items(mutedStatuses, key = { "muted-${it.id}" }) { st ->
                        StatusContactRow(
                            name = resolveAuthorName(st),
                            timestampLabel = FormatUtils.formatChatListTime(st.timestamp),
                            count = 1,
                            status = st,
                            avatarPhotoB64 = authorPhotos[st.authorJid],
                            seen = true,
                            muted = true,
                            onClick = { openStatusGroup(listOf(st)) },
                        )
                    }
                }
            }

            // Channels section
            item {
                HorizontalDivider(color = colors.border, thickness = 0.6.dp, modifier = Modifier.padding(top = 12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Channels", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { showDirectory = true }) {
                        Text("Explore", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (filteredChannels.isEmpty()) {
                item {
                    Text(
                        "Stay updated on topics that matter to you. Tap Explore to follow channels.",
                        color = colors.textSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            } else {
                items(filteredChannels, key = { it.jid }) { ch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenChannel(ch.jid) }.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WhatNextAvatar(ch.name, ch.name.hashCode(), size = 46.dp, isChannel = true)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(ch.name, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                if (ch.verified) VerifiedBadge(size = 14.dp)
                            }
                            Text(
                                ch.lastPost.ifBlank { "${FormatUtils.formatFollowers(ch.followers)} followers" },
                                color = colors.textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (ch.unread > 0) {
                            Box(Modifier.size(19.dp).clip(CircleShape).background(colors.badgeBg), contentAlignment = Alignment.Center) {
                                Text(ch.unread.toString(), color = colors.badgeText, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Dual WhatsApp-style FABs: Pencil (Text status) + Camera (Add Status Picker & Embedded Studio)
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SmallFloatingActionButton(
                onClick = { showTextComposer = true },
                containerColor = colors.bgPanelAlt,
                contentColor = colors.textPrimary,
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(Icons.Filled.Edit, contentDescription = "Text status", modifier = Modifier.size(20.dp))
            }
            FloatingActionButton(
                onClick = onOpenAddStatusPicker,
                containerColor = colors.accent,
                contentColor = colors.onAccent,
                shape = RoundedCornerShape(16.dp),
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = "Add status")
            }
        }
    }

    // Full-screen status viewer overlay
    activeViewerItems?.let { list ->
        StatusViewerOverlay(
            items = list,
            initialIndex = viewerStartIdx,
            chats = state.chats,
            nameFormat = nameFormat,
            authorPhotoByJid = authorPhotos,
            onDismiss = { viewerItems = null },
            onMarkSeen = onMarkStatusSeen,
            onRequestFullMedia = onRequestStatusMedia,
            onCancelMediaFetch = onCancelStatusMedia,
            onHeart = onToggleStatusHeart,
            onReply = { jid, text -> onReplyStatus(jid, text); viewerItems = null },
            onToggleMuteAuthor = { jid -> onToggleStatusMute(jid); viewerItems = null },
            onSaveGallery = { st ->
                scope.launch {
                    val res = withContext(Dispatchers.IO) { StatusMediaManager.saveStatusToGallery(context, st) }
                    onShowToast(res.message)
                }
            },
            onSaveAppFolder = { st ->
                scope.launch {
                    val res = withContext(Dispatchers.IO) { StatusMediaManager.saveStatusToAppFolder(context, st) }
                    onShowToast(res.message)
                }
            },
            onShare = { st ->
                scope.launch {
                    val mat = withContext(Dispatchers.IO) { StatusMediaManager.materializeStatusForShare(context, st) }
                    if (mat != null) {
                        StatusMediaManager.shareMediaFile(context, mat.first, mat.second, "Share status")
                    } else {
                        onShowToast("Status media is still loading. Try again in a moment.")
                    }
                }
            },
            onRepost = { st ->
                scope.launch {
                    val mat = withContext(Dispatchers.IO) { StatusMediaManager.materializeStatusForShare(context, st) }
                    if (mat != null) {
                        val bytes = runCatching { mat.first.readBytes() }.getOrNull()
                        if (bytes != null) {
                            onPostMediaStatus(
                                if (st.isVideo) MediaKind.VIDEO else MediaKind.PHOTO,
                                bytes,
                                mat.second,
                                st.body,
                                mat.first.absolutePath,
                                (st.durationMs / 1000L).toInt(),
                            )
                            viewerItems = null
                        }
                    } else if (!st.isPhoto && !st.isVideo && st.body.isNotBlank()) {
                        onPostTextStatus(st.body, st.backgroundArgb ?: WhatNextColors.STATUS_BACKGROUNDS[2], st.fontStyle)
                        viewerItems = null
                    } else {
                        onShowToast("Load full status media first to repost")
                    }
                }
            },
            onOpenInEditor = { st ->
                scope.launch {
                    val mat = withContext(Dispatchers.IO) { StatusMediaManager.materializeStatusForShare(context, st) }
                    if (mat != null) {
                        viewerItems = null
                        onOpenMediaInStudio(mat.first, st.isVideo)
                    } else {
                        onShowToast("Status media is still loading.")
                    }
                }
            },
        )
    }

    if (showSavedSheet) {
        AlertDialog(
            onDismissRequest = { showSavedSheet = false },
            containerColor = colors.popup,
            title = { Text("Saved statuses (${savedMedia.size})", color = colors.textPrimary) },
            text = {
                if (savedMedia.isEmpty()) {
                    Text("Saved and imported status media appears here.", color = colors.textSecondary, fontSize = 13.sp)
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(savedMedia, key = { it.file.absolutePath }) { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        showSavedSheet = false
                                        onOpenMediaInStudio(item.file, item.isVideo)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(if (item.isVideo) Icons.Filled.Videocam else Icons.Filled.Image, null, tint = colors.accent)
                                Column(Modifier.weight(1f)) {
                                    Text(item.name, color = colors.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(FormatUtils.formatBytes(item.sizeBytes), color = colors.textSecondary, fontSize = 11.sp)
                                }
                                IconButton(onClick = { StatusMediaManager.shareMediaFile(context, item.file, item.mimeType) }) {
                                    Icon(Icons.Filled.Share, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { renamingFile = item }) {
                                    Icon(Icons.Filled.DriveFileRenameOutline, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = {
                                    if (StatusMediaManager.deleteSavedMedia(item.file)) {
                                        savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                                        onShowToast("Deleted ${item.name}")
                                    }
                                }) {
                                    Icon(Icons.Filled.DeleteOutline, null, tint = colors.danger, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSavedSheet = false }) { Text("Close", color = colors.accent) } },
        )
    }

    renamingFile?.let { item ->
        var newName by remember(item.file.absolutePath) { mutableStateOf(item.file.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { renamingFile = null },
            containerColor = colors.popup,
            title = { Text("Rename media", color = colors.textPrimary) },
            text = { OutlinedTextField(newName, { newName = it }, label = { Text("File name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    val res = StatusMediaManager.renameSavedMedia(item.file, newName)
                    res.onSuccess {
                        savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                        onShowToast("Renamed to ${it.name}")
                    }.onFailure { onShowToast(it.message ?: "Rename failed") }
                    renamingFile = null
                }) { Text("Rename", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { renamingFile = null }) { Text("Cancel") } },
        )
    }

    if (showTextComposer) {
        TextStatusComposerDialog(
            onDismiss = { showTextComposer = false },
            onPost = { text, bg, font -> onPostTextStatus(text, bg, font); showTextComposer = false },
        )
    }

    if (showCreateChannel) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreateChannel = false },
            containerColor = colors.popup,
            title = { Text("Create channel", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Channel name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description (optional)") })
                }
            },
            confirmButton = {
                TextButton(onClick = { if (name.isNotBlank()) onCreateChannel(name, desc); showCreateChannel = false }) {
                    Text("Create", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { showCreateChannel = false }) { Text("Cancel") } },
        )
    }

    if (showDirectory) {
        val categories = listOf("Most active", "Popular", "New", "Tech", "News", "Sports")
        var dirQuery by remember { mutableStateOf("") }
        val filteredDir = remember(state.directoryChannels, dirCategory, dirQuery) {
            val searched = if (dirQuery.isBlank()) state.directoryChannels
            else state.directoryChannels.filter {
                it.name.contains(dirQuery, ignoreCase = true) || it.description.contains(dirQuery, ignoreCase = true)
            }
            when (dirCategory) {
                "Popular" -> searched.sortedByDescending { it.followers }
                "New" -> searched.reversed()
                else -> searched
            }
        }
        AlertDialog(
            onDismissRequest = { showDirectory = false },
            containerColor = colors.popup,
            title = { Text("Find channels", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = dirQuery,
                        onValueChange = { dirQuery = it },
                        placeholder = { Text("Search channels", color = colors.textSecondary, fontSize = 13.sp) },
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.textSecondary) },
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        categories.forEach { cat -> WhatNextChip(label = cat, selected = dirCategory == cat, onClick = { dirCategory = cat }) }
                    }
                    LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                        items(filteredDir) { ch ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                WhatNextAvatar(ch.name, ch.name.hashCode(), size = 38.dp, isChannel = true)
                                Column(Modifier.weight(1f)) {
                                    Text(ch.name, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(ch.description, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                TextButton(onClick = { onFollowChannel(ch) }) { Text("Follow", color = colors.accent) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDirectory = false }) { Text("Close") } },
        )
    }

    if (showStatusPrivacy) {
        var mode by remember { mutableStateOf(state.settings.statusAudienceMode) }
        AlertDialog(
            onDismissRequest = { showStatusPrivacy = false },
            containerColor = colors.popup,
            title = { Text("Status privacy", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Who can see my status updates", color = colors.textSecondary, fontSize = 13.sp)
                    StatusAudienceMode.entries.forEach { m ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { mode = m }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            RadioButton(selected = mode == m, onClick = { mode = m }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(m.label, color = colors.textPrimary, fontSize = 14.5.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onUpdateStatusPrivacy(mode); showStatusPrivacy = false }) { Text("Done", color = colors.accent) } },
        )
    }
}

@Composable
private fun StatusContactRow(
    name: String,
    timestampLabel: String,
    count: Int,
    status: StatusPost,
    avatarPhotoB64: String?,
    seen: Boolean,
    muted: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberFileBitmap(if (!status.isVideo) status.localPath else null)
        ?: rememberAssetBitmap(status.assetName)
        ?: rememberBase64Bitmap(status.thumbnailB64)
        ?: rememberBase64Bitmap(avatarPhotoB64)
    val ringColor = if (seen || muted) colors.textFaint.copy(alpha = 0.45f) else Color(0xFF25D366)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .border(2.2.dp, ringColor, CircleShape)
                .padding(3.dp)
                .clip(CircleShape)
                .background(status.backgroundArgb?.let { Color(it.toInt()) } ?: colors.bgTileAlt),
            contentAlignment = Alignment.Center,
        ) {
            if (bmp != null) {
                Image(bmp.asImageBitmap(), contentDescription = name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else if (!status.body.isNullOrBlank()) {
                Text(status.body.take(10), color = Color.White, fontSize = 8.sp, maxLines = 2, textAlign = TextAlign.Center)
            } else {
                WhatNextAvatar(name, status.authorJid.hashCode(), size = 44.dp)
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                name,
                color = if (muted) colors.textSecondary else colors.textPrimary,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = if (count > 1) "$timestampLabel • $count updates" else timestampLabel
            Text(meta, color = colors.textSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
fun TextStatusComposerDialog(onDismiss: () -> Unit, onPost: (String, Long, Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    var bgIdx by remember { mutableIntStateOf(2) }
    var fontIdx by remember { mutableIntStateOf(0) }
    val bg = Color(WhatNextColors.STATUS_BACKGROUNDS[bgIdx].toInt())
    val fontFam = when (fontIdx % 3) { 1 -> FontFamily.Serif; 2 -> FontFamily.Monospace; else -> FontFamily.SansSerif }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, null, tint = Color.White) }
                Row {
                    IconButton(onClick = { fontIdx = (fontIdx + 1) % 3 }) { Text("T", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = fontFam) }
                    IconButton(onClick = { bgIdx = (bgIdx + 1) % WhatNextColors.STATUS_BACKGROUNDS.size }) { Icon(Icons.Filled.Palette, null, tint = Color.White) }
                }
            }
            Box(modifier = Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 32.dp), contentAlignment = Alignment.Center) {
                if (text.isEmpty()) Text("Type a status", color = Color.White.copy(alpha = 0.55f), fontSize = 28.sp, fontFamily = fontFam)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 28.sp, fontFamily = fontFam, fontStyle = if (fontIdx % 2 == 1) FontStyle.Italic else FontStyle.Normal, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FloatingActionButton(
                onClick = { if (text.isNotBlank()) onPost(text, WhatNextColors.STATUS_BACKGROUNDS[bgIdx], fontIdx) },
                containerColor = Color(0xFF25D366),
                contentColor = Color.Black,
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Post") }
        }
    }
}
