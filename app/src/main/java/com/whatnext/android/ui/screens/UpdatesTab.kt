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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.WhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.delay

@Composable
fun UpdatesTab(
    state: AppState,
    onOpenChannel: (String) -> Unit,
    onFollowChannel: (Channel) -> Unit,
    onCreateChannel: (String, String) -> Unit,
    onPostTextStatus: (String, Long, Int) -> Unit,
    onMarkStatusSeen: (String) -> Unit,
    onToggleStatusHeart: (String) -> Unit,
    onReplyStatus: (String, String) -> Unit,
    onToggleStatusMute: (String) -> Unit = {},
    onUpdateStatusPrivacy: (StatusAudienceMode) -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    var viewingStatus by remember { mutableStateOf<StatusPost?>(null) }
    var showTextComposer by remember { mutableStateOf(false) }
    var showCreateChannel by remember { mutableStateOf(false) }
    var showDirectory by remember { mutableStateOf(false) }
    var channelQuery by remember { mutableStateOf("") }

    val ownStatuses = state.statuses.filter { it.fromMe }
    val otherStatuses = state.statuses.filter { !it.fromMe && !it.muted }
    val mutedStatuses = state.statuses.filter { !it.fromMe && it.muted }
    var showMuted by remember { mutableStateOf(false) }
    var showStatusPrivacy by remember { mutableStateOf(false) }
    var dirCategory by remember { mutableStateOf("Most active") }
    val filteredChannels = remember(state.channels, channelQuery) {
        if (channelQuery.isBlank()) state.channels
        else state.channels.filter { it.name.contains(channelQuery, ignoreCase = true) }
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

            item {
                Text("Status", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Add / My status card
                    StatusCardTile(
                        title = if (ownStatuses.isEmpty()) "Add status" else "My status",
                        bgColor = colors.bgTile,
                        isMine = ownStatuses.isEmpty(),
                        seen = true,
                        bodyPreview = ownStatuses.firstOrNull()?.body,
                        assetName = ownStatuses.firstOrNull()?.assetName,
                        onClick = {
                            if (ownStatuses.isNotEmpty()) viewingStatus = ownStatuses.first()
                            else showTextComposer = true
                        },
                    )
                    for (st in otherStatuses) {
                        StatusCardTile(
                            title = st.authorName.substringBefore(' '),
                            bgColor = st.backgroundArgb?.let { Color(it.toInt()) } ?: colors.bgTileAlt,
                            isMine = false,
                            seen = st.seen,
                            bodyPreview = st.body,
                            assetName = st.assetName,
                            onClick = { onMarkStatusSeen(st.id); viewingStatus = st },
                        )
                    }
                }
                if (mutedStatuses.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showMuted = !showMuted }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Muted updates (${mutedStatuses.size})",
                            color = colors.textSecondary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            if (showMuted) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = colors.textSecondary,
                        )
                    }
                    if (showMuted) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            mutedStatuses.forEach { st ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onMarkStatusSeen(st.id); viewingStatus = st }
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        Modifier.size(44.dp).clip(CircleShape)
                                            .background(st.backgroundArgb?.let { Color(it.toInt()).copy(alpha = 0.55f) } ?: colors.bgTileAlt),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(st.authorName.take(1).uppercase(), color = Color.White.copy(alpha = 0.8f), fontWeight = FontWeight.Bold)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(st.authorName, color = colors.textSecondary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                        Text(FormatUtils.formatClock(st.timestamp), color = colors.textFaint, fontSize = 12.sp)
                                    }
                                    IconButton(onClick = { onToggleStatusMute(st.authorJid) }) {
                                        Icon(Icons.Filled.VolumeUp, contentDescription = "Unmute", tint = colors.textSecondary)
                                    }
                                }
                            }
                        }
                    }
                }
            }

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

        FloatingActionButton(
            onClick = { showTextComposer = true },
            containerColor = colors.accent,
            contentColor = colors.onAccent,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
        ) { Icon(Icons.Filled.Edit, contentDescription = "Post status") }
    }

    viewingStatus?.let { st ->
        StatusViewerDialog(
            status = st,
            onDismiss = { viewingStatus = null },
            onHeart = { onToggleStatusHeart(st.id) },
            onReply = { text -> onReplyStatus(st.authorJid, text); viewingStatus = null },
            onToggleMute = { onToggleStatusMute(st.authorJid); viewingStatus = null },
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
    bgColor: Color,
    isMine: Boolean,
    seen: Boolean,
    bodyPreview: String?,
    assetName: String?,
    onClick: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberAssetBitmap(assetName)
    Box(
        modifier = Modifier
            .width(102.dp)
            .height(152.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .border(if (isMine || seen) 1.dp else 2.dp, if (isMine || seen) colors.border else colors.accent, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        if (bmp != null) {
            Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)))
        } else if (!bodyPreview.isNullOrBlank()) {
            Text(
                bodyPreview,
                color = Color.White,
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(8.dp),
            )
        }
        if (isMine) {
            Box(Modifier.padding(8.dp).size(32.dp).clip(CircleShape).background(colors.accent).align(Alignment.TopStart), contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Add, contentDescription = null, tint = colors.onAccent, modifier = Modifier.size(18.dp))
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
private fun StatusViewerDialog(
    status: StatusPost,
    onDismiss: () -> Unit,
    onHeart: () -> Unit,
    onReply: (String) -> Unit,
    onToggleMute: () -> Unit = {},
) {
    val bmp = rememberAssetBitmap(status.assetName) ?: rememberBase64Bitmap(status.thumbnailB64)
    var progress by remember { mutableFloatStateOf(0f) }
    var reply by remember { mutableStateOf("") }
    LaunchedEffect(status.id) {
        while (progress < 1f) {
            delay(50L)
            progress += 0.01f
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(status.backgroundArgb?.let { Color(it.toInt()) } ?: Color(0xFF0B1014))
                .systemBarsPadding(),
        ) {
            if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Column(modifier = Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(12.dp)) {
                LinearProgressIndicator(progress = { progress }, color = Color.White, trackColor = Color.White.copy(alpha = 0.3f), modifier = Modifier.fillMaxWidth().height(3.dp))
                Spacer(Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                        WhatNextAvatar(status.authorName, status.authorJid.hashCode(), size = 34.dp)
                        Column {
                            Text(status.authorName, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text(FormatUtils.formatClock(status.timestamp), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        }
                    }
                    if (!status.fromMe) {
                        IconButton(onClick = onToggleMute) {
                            Icon(
                                if (status.muted) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                                contentDescription = if (status.muted) "Unmute" else "Mute",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
            if (bmp == null) {
                Text(
                    status.body,
                    color = Color.White,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            } else if (status.body.isNotBlank()) {
                Text(
                    status.body,
                    color = Color.White,
                    fontSize = 15.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp, start = 24.dp, end = 24.dp),
                )
            }
            if (!status.fromMe) {
                Row(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = reply,
                        onValueChange = { reply = it },
                        placeholder = { Text("Reply…", color = Color.White.copy(alpha = 0.7f)) },
                        singleLine = true,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White, unfocusedBorderColor = Color.White.copy(alpha = 0.5f)),
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onHeart) {
                        Icon(if (status.myReaction == "❤️") Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = if (status.myReaction == "❤️") Color(0xFFFF4D6D) else Color.White)
                    }
                    if (reply.isNotBlank()) {
                        IconButton(onClick = { onReply(reply) }) { Icon(Icons.AutoMirrored.Filled.Send, null, tint = Color.White) }
                    }
                }
            } else if (status.viewers.isNotEmpty()) {
                Row(modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.Visibility, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text("${status.viewers.size} views", color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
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
