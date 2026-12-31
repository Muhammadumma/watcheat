package com.whatnext.android.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
    onToggleStatusHeart: (String) -> Unit,
    onReplyStatus: (String, String) -> Unit,
    onToggleStatusMute: (String) -> Unit = {},
    onUpdateStatusPrivacy: (StatusAudienceMode) -> Unit = {},
    onCreateStatusInStudio: () -> Unit = {},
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
    var showBatchSaveMode by remember { mutableStateOf(false) }
    val selectedBatchIds = remember { mutableStateListOf<String>() }
    var batchProgress by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    var savedMedia by remember { mutableStateOf(StatusMediaManager.listSavedStatusMedia(context)) }
    var renamingFile by remember { mutableStateOf<SavedStatusMedia?>(null) }
    var channelQuery by remember { mutableStateOf("") }
    var dirCategory by remember { mutableStateOf("Most active") }

    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    StatusMediaManager.importSelectedMediaToAppFolder(context, uri)
                }
                if (imported != null) {
                    savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                    onShowToast("Imported ${imported.name} (selected by you)")
                } else {
                    onShowToast("Could not import selected media")
                }
            }
        }
    }

    val authorPhotos = remember(state.chats) {
        state.chats.associate { it.jid to it.photoB64 }
    }

    val ownStatuses = remember(state.statuses) { state.statuses.filter { it.fromMe }.sortedBy { it.timestamp } }
    val recentGroups = remember(state.statuses) {
        state.statuses.filter { !it.fromMe && !it.muted && !it.seen }
            .groupBy { it.authorJid }
            .values
            .map { list -> list.sortedBy { it.timestamp } }
            .sortedByDescending { it.last().timestamp }
    }
    val viewedGroups = remember(state.statuses) {
        state.statuses.filter { !it.fromMe && !it.muted && it.seen }
            .groupBy { it.authorJid }
            .values
            .map { list -> list.sortedBy { it.timestamp } }
            .sortedByDescending { it.last().timestamp }
    }
    val mutedStatuses = remember(state.statuses) { state.statuses.filter { !it.fromMe && it.muted } }
    val saveableStatuses = remember(state.statuses) {
        state.statuses.filter { it.isPhoto || it.isVideo || !it.localPath.isNullOrBlank() || !it.thumbnailB64.isNullOrBlank() }
    }
    val filteredChannels = remember(state.channels, channelQuery) {
        if (channelQuery.isBlank()) state.channels
        else state.channels.filter { it.name.contains(channelQuery, ignoreCase = true) }
    }

    // Keep active viewer list synced with live state updates (e.g. full-res media finish downloading)
    val activeViewerItems = viewerItems?.map { old ->
        state.statuses.firstOrNull { it.id == old.id } ?: old
    }

    fun openStatusGroup(group: List<StatusPost>, startIdx: Int = 0) {
        if (group.isEmpty()) return
        viewerItems = group
        viewerStartIdx = startIdx
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 120.dp)) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Updates", color = colors.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                    Row {
                        IconButton(onClick = { showBatchSaveMode = !showBatchSaveMode; if (!showBatchSaveMode) selectedBatchIds.clear() }) {
                            Icon(Icons.Filled.Checklist, contentDescription = "Batch save", tint = if (showBatchSaveMode) colors.accent else colors.textPrimary)
                        }
                        IconButton(onClick = { showStatusPrivacy = true }) {
                            Icon(Icons.Filled.PrivacyTip, contentDescription = "Status privacy", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { showDirectory = true }) {
                            Icon(Icons.Filled.Explore, contentDescription = "Find channels", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { showCreateChannel = true }) {
                            Icon(Icons.Filled.AddCircleOutline, contentDescription = "Create channel", tint = colors.textPrimary)
                        }
                    }
                }
            }

            // Primary Create Status (9:16 Studio) + Import Media strip
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onCreateStatusInStudio,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.MovieCreation, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Create Status", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                    }
                    OutlinedButton(
                        onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(Icons.Filled.AddPhotoAlternate, null, tint = colors.accent, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import", color = colors.accent, fontSize = 13.sp)
                    }
                }
            }

            // Batch save action bar
            if (showBatchSaveMode) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.chipActive)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("${selectedBatchIds.size} selected", color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton(onClick = {
                                selectedBatchIds.clear()
                                selectedBatchIds.addAll(saveableStatuses.map { it.id })
                            }) { Text("All", color = colors.accent, fontSize = 12.sp) }
                            Button(
                                onClick = {
                                    val targets = saveableStatuses.filter { it.id in selectedBatchIds }
                                    if (targets.isEmpty()) {
                                        onShowToast("Tap status cards below to select media")
                                    } else {
                                        scope.launch {
                                            val (ok, fail) = withContext(Dispatchers.IO) {
                                                StatusMediaManager.batchSaveStatuses(context, targets, toGallery = true) { done, total ->
                                                    batchProgress = done to total
                                                }
                                            }
                                            batchProgress = null
                                            selectedBatchIds.clear()
                                            showBatchSaveMode = false
                                            savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                                            onShowToast("Batch saved $ok status(es)" + if (fail > 0) " ($fail skipped)" else "")
                                        }
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            ) { Text("Save Gallery", fontSize = 12.sp) }
                        }
                    }
                    batchProgress?.let { (done, total) ->
                        LinearProgressIndicator(
                            progress = { done.toFloat() / total.coerceAtLeast(1).toFloat() },
                            color = colors.accent,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            // My status + Recent status cards
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Recent updates", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("Connected WhatsApp", color = colors.textFaint, fontSize = 11.5.sp)
                }
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatusCardTile(
                        title = if (ownStatuses.isEmpty()) "Add status" else "My status (${ownStatuses.size})",
                        status = ownStatuses.lastOrNull(),
                        isMine = ownStatuses.isEmpty(),
                        seen = true,
                        selected = false,
                        showSelection = false,
                        countBadge = ownStatuses.size,
                        onClick = {
                            if (ownStatuses.isNotEmpty()) openStatusGroup(ownStatuses)
                            else showTextComposer = true
                        },
                    )
                    recentGroups.forEach { group ->
                        val head = group.last()
                        val isSel = head.id in selectedBatchIds
                        StatusCardTile(
                            title = head.authorName.substringBefore(' '),
                            status = head,
                            isMine = false,
                            seen = false,
                            selected = isSel,
                            showSelection = showBatchSaveMode,
                            countBadge = group.size,
                            onClick = {
                                if (showBatchSaveMode) {
                                    if (isSel) selectedBatchIds.remove(head.id) else selectedBatchIds.add(head.id)
                                } else {
                                    openStatusGroup(group)
                                }
                            },
                        )
                    }
                }
                if (recentGroups.isEmpty() && viewedGroups.isEmpty()) {
                    Text(
                        "No WhatsApp status updates delivered to this linked session yet. Statuses appear automatically when contacts share updates visible to your account.",
                        color = colors.textSecondary,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }
            }

            // Viewed statuses
            if (viewedGroups.isNotEmpty()) {
                item {
                    Text("Viewed updates", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                items(viewedGroups, key = { "viewed-${it.first().authorJid}" }) { group ->
                    val head = group.last()
                    val isSel = head.id in selectedBatchIds
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (showBatchSaveMode) {
                                    if (isSel) selectedBatchIds.remove(head.id) else selectedBatchIds.add(head.id)
                                } else {
                                    openStatusGroup(group)
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        StatusThumbCircle(head, authorPhotos[head.authorJid], seen = true)
                        Column(Modifier.weight(1f)) {
                            Text(head.authorName, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                            Text("${group.size} update(s) • ${FormatUtils.formatChatListTime(head.timestamp)}", color = colors.textSecondary, fontSize = 12.sp)
                        }
                        if (showBatchSaveMode) {
                            Checkbox(checked = isSel, onCheckedChange = {
                                if (isSel) selectedBatchIds.remove(head.id) else selectedBatchIds.add(head.id)
                            })
                        } else if (head.isPhoto || head.isVideo) {
                            IconButton(onClick = {
                                scope.launch {
                                    val res = withContext(Dispatchers.IO) { StatusMediaManager.saveStatusToGallery(context, head) }
                                    savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                                    onShowToast(res.message)
                                }
                            }) {
                                Icon(Icons.Filled.Download, contentDescription = "Save", tint = colors.accent)
                            }
                        }
                    }
                }
            }

            // Muted statuses
            if (mutedStatuses.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { showMuted = !showMuted }.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Muted updates (${mutedStatuses.size})", color = colors.textSecondary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Icon(if (showMuted) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, tint = colors.textSecondary)
                    }
                }
                if (showMuted) {
                    items(mutedStatuses, key = { "muted-${it.id}" }) { st ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { openStatusGroup(listOf(st)) }.padding(horizontal = 16.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            StatusThumbCircle(st, authorPhotos[st.authorJid], seen = true)
                            Column(Modifier.weight(1f)) {
                                Text(st.authorName, color = colors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(FormatUtils.formatChatListTime(st.timestamp), color = colors.textFaint, fontSize = 12.sp)
                            }
                            IconButton(onClick = { onToggleStatusMute(st.authorJid) }) {
                                Icon(Icons.Filled.VolumeUp, contentDescription = "Unmute", tint = colors.textSecondary)
                            }
                        }
                    }
                }
            }

            // Saved & User-Selected Local Status Media Manager
            if (savedMedia.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Saved & Imported Media (${savedMedia.size})", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        TextButton(onClick = { savedMedia = StatusMediaManager.listSavedStatusMedia(context) }) {
                            Text("Refresh", color = colors.accent, fontSize = 12.sp)
                        }
                    }
                }
                items(savedMedia.take(8), key = { "saved-${it.file.absolutePath}" }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenMediaInStudio(item.file, item.isVideo) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)).background(colors.bgTileAlt),
                            contentAlignment = Alignment.Center,
                        ) {
                            val bmp = rememberFileBitmap(if (!item.isVideo) item.file.absolutePath else null)
                            if (bmp != null) {
                                Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            } else {
                                Icon(if (item.isVideo) Icons.Filled.Videocam else Icons.Filled.Image, null, tint = colors.accent)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(item.name, color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${item.sourceKind.label} • ${FormatUtils.formatBytes(item.sizeBytes)}", color = colors.textSecondary, fontSize = 11.5.sp)
                        }
                        IconButton(onClick = { StatusMediaManager.shareMediaFile(context, item.file, item.mimeType) }) {
                            Icon(Icons.Filled.Share, contentDescription = "Share", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { renamingFile = item }) {
                            Icon(Icons.Filled.DriveFileRenameOutline, contentDescription = "Rename", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = {
                            if (StatusMediaManager.deleteSavedMedia(item.file)) {
                                savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                                onShowToast("Deleted ${item.name}")
                            }
                        }) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = "Delete", tint = colors.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Channels section (preserved intact)
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 12.dp, top = 20.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Channels", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { showDirectory = true }) {
                        Text("Explore", color = colors.accent, fontWeight = FontWeight.SemiBold)
                    }
                }
                OutlinedTextField(
                    value = channelQuery,
                    onValueChange = { channelQuery = it },
                    placeholder = { Text("Search your channels", color = colors.textSecondary, fontSize = 14.sp) },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null, tint = colors.textSecondary) },
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                )
            }

            if (filteredChannels.isEmpty()) {
                item {
                    EmptyPlaceholder(Icons.Filled.Campaign, "No channels found", "Follow channels from Explore or create your own.")
                }
            } else {
                items(filteredChannels, key = { it.jid }) { ch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenChannel(ch.jid) }.padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        WhatNextAvatar(ch.name, ch.name.hashCode(), size = 48.dp, isChannel = true)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text(ch.name, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                                if (ch.verified) VerifiedBadge(size = 15.dp)
                            }
                            Text(
                                ch.lastPost.ifBlank { "${FormatUtils.formatFollowers(ch.followers)} followers" },
                                color = colors.textSecondary,
                                fontSize = 13.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (ch.unread > 0) {
                            Box(Modifier.size(20.dp).clip(CircleShape).background(colors.badgeBg), contentAlignment = Alignment.Center) {
                                Text(ch.unread.toString(), color = colors.badgeText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (state.directoryChannels.isNotEmpty()) {
                item {
                    Text("Find channels to follow", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
                items(state.directoryChannels.take(3), key = { "dir-${it.jid}" }) { ch ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WhatNextAvatar(ch.name, ch.name.hashCode(), size = 44.dp, isChannel = true)
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(ch.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                                if (ch.verified) VerifiedBadge(size = 14.dp)
                            }
                            Text("${FormatUtils.formatFollowers(ch.followers)} followers", color = colors.textSecondary, fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = { onFollowChannel(ch) },
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        ) { Text("Follow", color = colors.accent, fontSize = 13.sp) }
                    }
                }
            }
        }

        FloatingActionButton(
            onClick = { showTextComposer = true },
            containerColor = colors.accent,
            contentColor = colors.onAccent,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Edit, contentDescription = "Post text status") }
    }

    // Full-screen multi-item grouped status viewer
    activeViewerItems?.let { list ->
        StatusViewerOverlay(
            items = list,
            initialIndex = viewerStartIdx,
            authorPhotoByJid = authorPhotos,
            onDismiss = { viewerItems = null },
            onMarkSeen = onMarkStatusSeen,
            onRequestFullMedia = onRequestStatusMedia,
            onHeart = onToggleStatusHeart,
            onReply = { jid, text -> onReplyStatus(jid, text); viewerItems = null },
            onToggleMuteAuthor = { jid -> onToggleStatusMute(jid); viewerItems = null },
            onSaveGallery = { st ->
                scope.launch {
                    val res = withContext(Dispatchers.IO) { StatusMediaManager.saveStatusToGallery(context, st) }
                    savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                    onShowToast(res.message)
                }
            },
            onSaveAppFolder = { st ->
                scope.launch {
                    val res = withContext(Dispatchers.IO) { StatusMediaManager.saveStatusToAppFolder(context, st) }
                    savedMedia = StatusMediaManager.listSavedStatusMedia(context)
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

    renamingFile?.let { item ->
        var newName by remember(item.file.absolutePath) { mutableStateOf(item.file.nameWithoutExtension) }
        AlertDialog(
            onDismissRequest = { renamingFile = null },
            containerColor = colors.popup,
            title = { Text("Rename media", color = colors.textPrimary) },
            text = {
                OutlinedTextField(newName, { newName = it }, label = { Text("File name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = {
                    val res = StatusMediaManager.renameSavedMedia(item.file, newName)
                    res.onSuccess {
                        savedMedia = StatusMediaManager.listSavedStatusMedia(context)
                        onShowToast("Renamed to ${it.name}")
                    }.onFailure {
                        onShowToast(it.message ?: "Rename failed")
                    }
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
                "Tech", "News", "Sports" -> {
                    val kw = dirCategory.lowercase()
                    searched.filter { it.name.lowercase().contains(kw) || it.description.lowercase().contains(kw) }
                        .ifEmpty { searched }
                }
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
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        categories.forEach { cat ->
                            WhatNextChip(label = cat, selected = dirCategory == cat, onClick = { dirCategory = cat })
                        }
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
private fun StatusCardTile(
    title: String,
    status: StatusPost?,
    isMine: Boolean,
    seen: Boolean,
    selected: Boolean,
    showSelection: Boolean,
    countBadge: Int,
    onClick: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberFileBitmap(if (status?.isVideo == false) status.localPath else null)
        ?: rememberAssetBitmap(status?.assetName)
        ?: rememberBase64Bitmap(status?.thumbnailB64)
    val bgColor = status?.backgroundArgb?.let { Color(it.toInt()) } ?: colors.bgTileAlt

    Box(
        modifier = Modifier
            .width(106.dp)
            .height(158.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(
                width = if (selected) 3.dp else if (isMine || seen) 1.dp else 2.dp,
                color = if (selected) colors.accent else if (isMine || seen) colors.border else colors.accent,
                shape = RoundedCornerShape(16.dp),
            )
            .clickable(onClick = onClick),
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        } else if (!status?.body.isNullOrBlank()) {
            Text(
                status!!.body,
                color = Color.White,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
        }
        if (status?.isVideo == true) {
            Box(
                modifier = Modifier.align(Alignment.Center).size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
        if (isMine) {
            Box(Modifier.padding(8.dp).size(32.dp).clip(CircleShape).background(colors.accent).align(Alignment.TopStart), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(18.dp))
            }
        } else if (showSelection) {
            Box(
                Modifier.padding(8.dp).size(22.dp).clip(CircleShape)
                    .background(if (selected) colors.accent else Color.Black.copy(alpha = 0.5f))
                    .align(Alignment.TopEnd),
                contentAlignment = Alignment.Center,
            ) {
                if (selected) Icon(Icons.Filled.Check, null, tint = Color.Black, modifier = Modifier.size(14.dp))
            }
        } else if (countBadge > 1) {
            Box(
                Modifier.padding(8.dp).clip(RoundedCornerShape(10.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp).align(Alignment.TopEnd),
            ) {
                Text("$countBadge", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        Text(
            title,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp),
        )
    }
}

@Composable
private fun StatusThumbCircle(status: StatusPost, avatarB64: String?, seen: Boolean) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberFileBitmap(if (!status.isVideo) status.localPath else null)
        ?: rememberBase64Bitmap(status.thumbnailB64)
        ?: rememberBase64Bitmap(avatarB64)
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .border(2.dp, if (seen) colors.textFaint else colors.accent, CircleShape)
            .padding(3.dp)
            .clip(CircleShape)
            .background(status.backgroundArgb?.let { Color(it.toInt()) } ?: colors.bgTileAlt),
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text(status.authorName.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun TextStatusComposerDialog(onDismiss: () -> Unit, onPost: (String, Long, Int) -> Unit) {
    var text by remember { mutableStateOf("") }
    var bgIdx by remember { mutableIntStateOf(2) }
    var fontIdx by remember { mutableIntStateOf(0) }
    val bg = Color(WhatNextColors.STATUS_BACKGROUNDS[bgIdx].toInt())
    val fontFam = when (fontIdx % 3) {
        1 -> FontFamily.Serif
        2 -> FontFamily.Monospace
        else -> FontFamily.SansSerif
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(modifier = Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
            Row(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, null, tint = Color.White) }
                Row {
                    IconButton(onClick = { fontIdx++ }) { Text("Aa", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
                    IconButton(onClick = { bgIdx = (bgIdx + 1) % WhatNextColors.STATUS_BACKGROUNDS.size }) { Icon(Icons.Filled.Palette, null, tint = Color.White) }
                }
            }
            Box(modifier = Modifier.align(Alignment.Center).padding(32.dp), contentAlignment = Alignment.Center) {
                if (text.isEmpty()) Text("Type a status", color = Color.White.copy(alpha = 0.55f), fontSize = 28.sp, fontFamily = fontFam)
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    textStyle = TextStyle(color = Color.White, fontSize = 28.sp, fontFamily = fontFam, textAlign = TextAlign.Center, fontStyle = if (fontIdx % 2 == 1) FontStyle.Italic else FontStyle.Normal),
                    cursorBrush = SolidColor(Color.White),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            FloatingActionButton(
                onClick = { onPost(text, WhatNextColors.STATUS_BACKGROUNDS[bgIdx], fontIdx) },
                containerColor = Color(0xFF25D366),
                contentColor = Color.Black,
                modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp),
            ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Post") }
        }
    }
}
