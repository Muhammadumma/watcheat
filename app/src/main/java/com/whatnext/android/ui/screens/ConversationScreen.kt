package com.whatnext.android.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.compose.ui.viewinterop.AndroidView
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.status.StatusMediaManager
import java.io.File
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.WallpaperPreset
import com.whatnext.android.ui.theme.wallpaperBackground
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@androidx.annotation.OptIn(UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    chat: Chat,
    state: AppState,
    onBack: () -> Unit,
    onOpenInfo: () -> Unit,
    onStartCall: (Boolean) -> Unit,
    onSendText: (String, Message?) -> Unit,
    onSendMedia: (MediaKind, ByteArray, String, String, String?, Int, Boolean) -> Unit,
    onSendLocation: (String, Double, Double) -> Unit,
    onSendContact: (String, String) -> Unit,
    onCreatePoll: (String, List<String>, Boolean) -> Unit,
    onVotePoll: (String, Int) -> Unit,
    onCreateEvent: (String, String, Long, String, Boolean) -> Unit,
    onRsvpEvent: (String, EventRsvp) -> Unit,
    onInteractiveAnswer: (Message, InteractiveButton) -> Unit,
    onReact: (Message, String) -> Unit,
    onEditMessage: (String, String) -> Unit,
    onRevokeMessage: (Message) -> Unit,
    onDeleteForMe: (Message) -> Unit,
    onToggleStar: (Message) -> Unit,
    onTogglePinMessage: (Message, PinDuration) -> Unit,
    onForward: (Message, String) -> Unit,
    onSaveDraft: (String) -> Unit,
    onClearChat: () -> Unit,
    onFollowChannel: (Channel) -> Unit,
    onShowToast: (String) -> Unit,
    onRequestMediaDownload: (Message) -> Unit = {},
    onLoadOlderMessages: () -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val scope = rememberCoroutineScope()

    val messages = state.messagesByChat[chat.jid].orEmpty()
    val listState = rememberLazyListState()
    val isChannel = chat.kind == ChatKind.CHANNEL
    val channelInfo = if (isChannel) state.channels.firstOrNull { it.jid == chat.jid } else null
    val canPost = !isChannel || channelInfo?.role in listOf(ChannelRole.ADMIN, ChannelRole.OWNER)
    val resolvedChatName = remember(chat, state.settings.contactNameFormat) {
        if (chat.kind == ChatKind.DM && !chat.metaAi) ContactNameResolver.resolve(chat, state.settings.contactNameFormat).primary
        else chat.title
    }

    var draft by remember(chat.jid) { mutableStateOf(chat.draft) }
    var replyingTo by remember { mutableStateOf<Message?>(null) }
    var editingMsg by remember { mutableStateOf<Message?>(null) }
    var menuMsg by remember { mutableStateOf<Message?>(null) }
    val selectedMsgIds = remember { mutableStateListOf<String>() }
    val multiSelectMode = selectedMsgIds.isNotEmpty()
    var forwardMsg by remember { mutableStateOf<Message?>(null) }
    var infoMsg by remember { mutableStateOf<Message?>(null) }
    var mediaViewerMsg by remember { mutableStateOf<Message?>(null) }
    var showMediaDetails by remember { mutableStateOf(false) }
    var openOrder by remember { mutableStateOf<MessageContent.Order?>(null) }

    var showSearch by remember { mutableStateOf(false) }
    var searchText by remember { mutableStateOf("") }
    var searchHitIdx by remember { mutableIntStateOf(0) }
    var highlightedMsgId by remember { mutableStateOf<String?>(null) }

    var showAttach by remember { mutableStateOf(false) }
    var showEmojiPicker by remember { mutableStateOf(false) }
    var showPollBuilder by remember { mutableStateOf(false) }
    var showEventBuilder by remember { mutableStateOf(false) }
    var showLocationBuilder by remember { mutableStateOf(false) }
    var showContactBuilder by remember { mutableStateOf(false) }
    var showHeaderMenu by remember { mutableStateOf(false) }
    var recording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var activeRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeVoiceFile by remember { mutableStateOf<File?>(null) }
    var stagedUri by remember { mutableStateOf<Pair<Uri, MediaKind>?>(null) }

    val audioPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) recording = true else onShowToast("Microphone permission required to record voice notes")
    }

    fun stopAndReleaseRecorder(deleteFile: Boolean = false): File? {
        val f = activeVoiceFile
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        activeVoiceFile = null
        if (deleteFile && f != null) runCatching { f.delete() }
        return if (deleteFile) null else f
    }

    DisposableEffect(Unit) {
        onDispose { stopAndReleaseRecorder(deleteFile = true) }
    }

    // Proper hierarchical Back handling inside Conversation
    BackHandler {
        when {
            showMediaDetails -> showMediaDetails = false
            mediaViewerMsg != null -> mediaViewerMsg = null
            stagedUri != null -> stagedUri = null
            menuMsg != null -> menuMsg = null
            infoMsg != null -> infoMsg = null
            forwardMsg != null -> forwardMsg = null
            showAttach -> showAttach = false
            showHeaderMenu -> showHeaderMenu = false
            multiSelectMode -> selectedMsgIds.clear()
            showSearch -> { showSearch = false; searchText = "" }
            showEmojiPicker -> showEmojiPicker = false
            recording -> { recording = false; stopAndReleaseRecorder(deleteFile = true) }
            else -> { onSaveDraft(draft); onBack() }
        }
    }

    val searchHits = remember(messages, searchText) {
        if (searchText.isBlank()) emptyList()
        else messages.mapIndexedNotNull { idx, m ->
            if (m.body.contains(searchText, ignoreCase = true)) idx else null
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) stagedUri = uri to MediaKind.PHOTO
    }
    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val name = uri.lastPathSegment?.substringAfterLast('/') ?: "document"
                onSendMedia(MediaKind.DOCUMENT, bytes, mime, "", name, 0, false)
            }
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty() && !showSearch) {
            listState.scrollToItem(messages.lastIndex)
        }
    }

    LaunchedEffect(recording) {
        if (recording) {
            recordSeconds = 0
            val outFile = File(context.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val started = runCatching {
                val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                mr.setAudioEncodingBitRate(64_000)
                mr.setAudioSamplingRate(44_100)
                mr.setOutputFile(outFile.absolutePath)
                mr.prepare()
                mr.start()
                activeRecorder = mr
                activeVoiceFile = outFile
            }.isSuccess
            if (!started) {
                recording = false
                onShowToast("Could not start microphone recording")
                return@LaunchedEffect
            }
            while (recording) {
                delay(1000L)
                recordSeconds++
            }
        }
    }

    val pinnedMsg = messages.lastOrNull { it.pinned }
    val bgColor = when (colors.wallpaper) {
        WallpaperPreset.DEFAULT, WallpaperPreset.DOODLE -> if (colors.isDark) Color(0xFF0B141A) else Color(0xFFEFEAE2)
        else -> wallpaperBackground(colors)
    }

    Column(modifier = Modifier.fillMaxSize().background(bgColor).imePadding()) {
        // Compact Conversation Header (switches to multi-select action bar when messages selected)
        if (multiSelectMode) {
            val selectedMsgs = messages.filter { it.id in selectedMsgIds }
            Row(
                modifier = Modifier.fillMaxWidth().height(54.dp).background(colors.chipActive).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { selectedMsgIds.clear() }) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = colors.textPrimary)
                    }
                    Text("${selectedMsgIds.size}", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                }
                Row {
                    if (selectedMsgs.size == 1) {
                        IconButton(onClick = { replyingTo = selectedMsgs.first(); selectedMsgIds.clear() }) {
                            Icon(Icons.Filled.Reply, contentDescription = "Reply", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { infoMsg = selectedMsgs.first(); selectedMsgIds.clear() }) {
                            Icon(Icons.Filled.Info, contentDescription = "Info", tint = colors.textPrimary)
                        }
                    }
                    IconButton(onClick = {
                        val txt = selectedMsgs.joinToString("\n") { it.body }.trim()
                        if (txt.isNotEmpty()) { clipboard.setText(AnnotatedString(txt)); onShowToast("Copied") }
                        selectedMsgIds.clear()
                    }) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = "Copy", tint = colors.textPrimary)
                    }
                    IconButton(onClick = {
                        selectedMsgs.forEach(onToggleStar)
                        selectedMsgIds.clear()
                    }) {
                        Icon(Icons.Filled.Star, contentDescription = "Star", tint = colors.textPrimary)
                    }
                    IconButton(onClick = {
                        selectedMsgs.firstOrNull { !it.viewOnce }?.let { forwardMsg = it }
                        selectedMsgIds.clear()
                    }) {
                        Icon(Icons.Filled.Forward, contentDescription = "Forward", tint = colors.textPrimary)
                    }
                    IconButton(onClick = {
                        selectedMsgs.forEach(onDeleteForMe)
                        selectedMsgIds.clear()
                    }) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete", tint = colors.danger)
                    }
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .background(colors.bgPanel)
                    .padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { onSaveDraft(draft); onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
                }
                Row(
                    modifier = Modifier.weight(1f).clickable(onClick = onOpenInfo).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    WhatNextAvatar(
                        name = resolvedChatName,
                        seed = chat.avatarSeed,
                        size = 36.dp,
                        photoB64 = chat.photoB64,
                        isGroup = chat.kind == ChatKind.GROUP,
                        isChannel = isChannel,
                        isMetaAi = chat.metaAi,
                        online = chat.online,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(resolvedChatName, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (chat.verified) VerifiedBadge(size = 13.dp, isMetaAi = chat.metaAi)
                        }
                        val sub = when {
                            chat.typing -> "typing…"
                            chat.online -> "online"
                            chat.lastSeen != null && chat.lastSeen > 0L -> "last seen ${FormatUtils.formatChatListTime(chat.lastSeen)}"
                            channelInfo != null -> "${FormatUtils.formatFollowers(channelInfo.followers)} followers"
                            else -> chat.subtitle
                        }
                        if (sub.isNotBlank()) {
                            Text(
                                sub,
                                color = if (chat.typing || chat.online) colors.accent else colors.textSecondary,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (!isChannel && !chat.metaAi) {
                    IconButton(onClick = { onStartCall(true) }) {
                        Icon(Icons.Filled.Videocam, contentDescription = "Video call", tint = colors.textPrimary, modifier = Modifier.size(22.dp))
                    }
                    IconButton(onClick = { onStartCall(false) }) {
                        Icon(Icons.Filled.Call, contentDescription = "Voice call", tint = colors.textPrimary, modifier = Modifier.size(21.dp))
                    }
                }
                Box {
                    IconButton(onClick = { showHeaderMenu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = colors.textPrimary, modifier = Modifier.size(21.dp))
                    }
                    DropdownMenu(expanded = showHeaderMenu, onDismissRequest = { showHeaderMenu = false }, containerColor = colors.popup) {
                        DropdownMenuItem(text = { Text("Contact info", color = colors.textPrimary) }, onClick = { showHeaderMenu = false; onOpenInfo() })
                        DropdownMenuItem(text = { Text("Search", color = colors.textPrimary) }, onClick = { showHeaderMenu = false; showSearch = true })
                        DropdownMenuItem(text = { Text("Clear chat", color = colors.danger) }, onClick = { showHeaderMenu = false; onClearChat() })
                    }
                }
            }
        }

        // In-chat Search Strip
        if (showSearch) {
            Row(
                modifier = Modifier.fillMaxWidth().background(colors.bgPanelAlt).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicTextField(
                    value = searchText,
                    onValueChange = { searchText = it; searchHitIdx = 0 },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(colors.bgSearch).padding(horizontal = 12.dp, vertical = 8.dp),
                )
                if (searchHits.isNotEmpty()) {
                    Text("${searchHitIdx + 1}/${searchHits.size}", color = colors.textSecondary, fontSize = 12.sp)
                    IconButton(onClick = {
                        searchHitIdx = (searchHitIdx - 1 + searchHits.size) % searchHits.size
                        scope.launch { listState.animateScrollToItem(searchHits[searchHitIdx]) }
                    }, modifier = Modifier.size(30.dp)) { Icon(Icons.Filled.KeyboardArrowUp, null, tint = colors.textPrimary) }
                    IconButton(onClick = {
                        searchHitIdx = (searchHitIdx + 1) % searchHits.size
                        scope.launch { listState.animateScrollToItem(searchHits[searchHitIdx]) }
                    }, modifier = Modifier.size(30.dp)) { Icon(Icons.Filled.KeyboardArrowDown, null, tint = colors.textPrimary) }
                }
                IconButton(onClick = { showSearch = false; searchText = "" }, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Filled.Close, null, tint = colors.textSecondary)
                }
            }
        }

        // Pinned message bar
        pinnedMsg?.let { pm ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.bgPanelAlt)
                    .clickable {
                        val idx = messages.indexOfFirst { it.id == pm.id }
                        if (idx >= 0) scope.launch { listState.animateScrollToItem(idx); highlightedMsgId = pm.id; delay(1200); highlightedMsgId = null }
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(Icons.Filled.PushPin, contentDescription = null, tint = colors.accent, modifier = Modifier.size(16.dp))
                Text(pm.body.ifBlank { "Pinned message" }, color = colors.textPrimary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        }

        // Message stream
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (colors.wallpaper == WallpaperPreset.DOODLE) {
                DoodleBandBackground(modifier = Modifier.fillMaxSize())
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                if (chat.jid in state.chatsWithMoreHistory || (messages.isNotEmpty() && !state.isDemo && !state.isLocalOnly && chat.kind != ChatKind.CHANNEL)) {
                    item(key = "load_older_history") {
                        val isLoading = chat.jid in state.loadingHistoryChats
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Surface(
                                color = colors.bgPanelAlt,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.clickable(enabled = !isLoading) { onLoadOlderMessages() },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (isLoading) {
                                        CircularProgressIndicator(
                                            color = colors.accent,
                                            strokeWidth = 2.dp,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text("Loading older messages…", color = colors.textSecondary, fontSize = 12.sp)
                                    } else {
                                        Text("Load older messages", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                        }
                    }
                }
                itemsIndexed(messages, key = { _, m -> m.id }) { idx, msg ->
                    val prev = messages.getOrNull(idx - 1)
                    val curDay = FormatUtils.formatDateDivider(msg.timestamp)
                    val prevDay = prev?.let { FormatUtils.formatDateDivider(it.timestamp) }
                    if (curDay != prevDay && curDay.isNotBlank()) {
                        DateDividerPill(curDay)
                    }
                    val isSelected = msg.id in selectedMsgIds
                    val senderPhoto = if (msg.fromMe) state.ownProfile.photoB64 else chat.photoB64
                    MessageBubble(
                        msg = msg,
                        isGroup = chat.kind == ChatKind.GROUP,
                        isChannel = isChannel,
                        highlighted = highlightedMsgId == msg.id,
                        selected = isSelected,
                        senderPhotoB64 = senderPhoto,
                        onClick = {
                            if (multiSelectMode) {
                                if (isSelected) selectedMsgIds.remove(msg.id) else selectedMsgIds.add(msg.id)
                            }
                        },
                        onLongClick = {
                            if (msg.content !is MessageContent.Notice) {
                                if (multiSelectMode) {
                                    if (isSelected) selectedMsgIds.remove(msg.id) else selectedMsgIds.add(msg.id)
                                } else {
                                    menuMsg = msg
                                }
                            }
                        },
                        onQuoteClick = { qid ->
                            val target = messages.indexOfFirst { it.id == qid }
                            if (target >= 0) {
                                scope.launch {
                                    listState.animateScrollToItem(target)
                                    highlightedMsgId = qid
                                    delay(1200)
                                    highlightedMsgId = null
                                }
                            }
                        },
                        onReactionClick = { emoji -> onReact(msg, emoji) },
                        onVotePoll = { optIdx -> onVotePoll(msg.id, optIdx) },
                        onRsvpEvent = { rsvp -> onRsvpEvent(msg.id, rsvp) },
                        onInteractiveClick = { btn ->
                            when (btn.action?.type) {
                                "Url" -> runCatching { uriHandler.openUri(btn.action.value) }
                                "CopyCode" -> {
                                    clipboard.setText(AnnotatedString(btn.action.value))
                                    onShowToast("Code copied")
                                }
                                "Call" -> runCatching { uriHandler.openUri("tel:${btn.action.value}") }
                                else -> onInteractiveAnswer(msg, btn)
                            }
                        },
                        onOpenOrder = { openOrder = it },
                        onOpenMedia = { clicked ->
                            if ((clicked.content as? MessageContent.Media)?.localPath.isNullOrBlank()) {
                                onRequestMediaDownload(clicked)
                            }
                            mediaViewerMsg = clicked
                        },
                        onRequestMediaDownload = onRequestMediaDownload,
                        onViewOnceTap = {
                            onShowToast("View once media is protected by WhatsApp and cannot be saved on linked devices.")
                        },
                    )
                }
            }
        }

        // /quick-reply suggestions
        if (draft.startsWith("/") && state.quickReplies.isNotEmpty() && canPost) {
            val query = draft.removePrefix("/").lowercase()
            val matches = state.quickReplies.filter { it.shortcut.lowercase().contains(query) || it.message.lowercase().contains(query) }
            if (matches.isNotEmpty()) {
                Column(modifier = Modifier.fillMaxWidth().background(colors.popup).padding(vertical = 4.dp)) {
                    matches.take(4).forEach { qr ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { draft = qr.message }.padding(horizontal = 16.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text("/${qr.shortcut}", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                            Text(qr.message, color = colors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }

        // Reply / Edit Banner
        if (replyingTo != null || editingMsg != null) {
            Row(
                modifier = Modifier.fillMaxWidth().background(colors.bgPanelAlt).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.width(4.dp).height(34.dp).background(colors.accent))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (editingMsg != null) "Editing message" else (if (replyingTo?.fromMe == true) "You" else replyingTo?.sender ?: chat.title),
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text((editingMsg ?: replyingTo)?.body.orEmpty(), color = colors.textSecondary, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                IconButton(onClick = { replyingTo = null; editingMsg = null }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Close, null, tint = colors.textSecondary)
                }
            }
        }

        // Bottom bar: Composer or Follower explainer bar
        if (!canPost && channelInfo != null) {
            Row(
                modifier = Modifier.fillMaxWidth().background(colors.bgPanel).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    if (channelInfo.role == ChannelRole.GUEST) "Follow this channel to get updates." else "Only admins can post updates.",
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                if (channelInfo.role == ChannelRole.GUEST) {
                    Button(
                        onClick = { onFollowChannel(channelInfo) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(20.dp),
                    ) { Text("Follow") }
                }
            }
        } else if (recording) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(26.dp)).background(colors.bgPanelAlt).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = { recording = false; stopAndReleaseRecorder(deleteFile = true) }) {
                    Icon(Icons.Filled.Delete, contentDescription = "Cancel", tint = colors.danger)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(10.dp).clip(CircleShape).background(colors.danger))
                    Text("Recording ${FormatUtils.formatDuration(recordSeconds)}", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
                IconButton(
                    onClick = {
                        val secs = recordSeconds.coerceAtLeast(1)
                        recording = false
                        val file = stopAndReleaseRecorder(deleteFile = false)
                        val bytes = file?.let { runCatching { it.readBytes() }.getOrNull() }
                        if (bytes != null && bytes.isNotEmpty()) {
                            onSendMedia(MediaKind.VOICE, bytes, "audio/mp4", "", file.name, secs, false)
                            runCatching { file.delete() }
                        } else {
                            onShowToast("Voice recording was empty")
                        }
                    },
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(colors.accent),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice note", tint = colors.onAccent)
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp, max = 124.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(colors.bgPanelAlt)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = { showEmojiPicker = !showEmojiPicker }, modifier = Modifier.size(38.dp)) {
                        Icon(if (showEmojiPicker) Icons.Filled.Keyboard else Icons.Filled.EmojiEmotions, contentDescription = "Emoji", tint = colors.textSecondary)
                    }
                    Box(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                        if (draft.isEmpty()) Text("Message", color = colors.textFaint, fontSize = 15.5.sp)
                        BasicTextField(
                            value = draft,
                            onValueChange = { draft = it },
                            textStyle = TextStyle(color = colors.textPrimary, fontSize = 15.5.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    IconButton(onClick = { showAttach = true }, modifier = Modifier.size(38.dp)) {
                        Icon(Icons.Filled.AttachFile, contentDescription = "Attach", tint = colors.textSecondary)
                    }
                    if (draft.isEmpty()) {
                        IconButton(onClick = { photoPicker.launch("image/*") }, modifier = Modifier.size(38.dp)) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = "Camera", tint = colors.textSecondary)
                        }
                    }
                }
                val hasText = draft.isNotBlank()
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .clickable {
                            if (hasText) {
                                val em = editingMsg
                                if (em != null) {
                                    onEditMessage(em.id, draft)
                                    editingMsg = null
                                } else {
                                    onSendText(draft, replyingTo)
                                    replyingTo = null
                                }
                                draft = ""
                                showEmojiPicker = false
                            } else {
                                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                                    recording = true
                                } else {
                                    audioPermLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (hasText) (if (editingMsg != null) Icons.Filled.Check else Icons.AutoMirrored.Filled.Send) else Icons.Filled.Mic,
                        contentDescription = if (hasText) "Send" else "Record",
                        tint = colors.onAccent,
                    )
                }
            }
        }

        // Inline 3-Tab Emoji / Stickers / GIFs Picker
        if (showEmojiPicker) {
            var pickerTab by remember { mutableIntStateOf(0) }
            var pickerQuery by remember { mutableStateOf("") }
            val emojis = remember {
                listOf(
                    "😀" to "smile", "😂" to "laugh", "🥰" to "love", "😍" to "heart eyes",
                    "🤩" to "star", "😎" to "cool", "🤔" to "think", "😭" to "cry",
                    "🔥" to "fire", "❤️" to "heart", "👍" to "thumbs up", "👎" to "thumbs down",
                    "🙏" to "pray thanks", "🎉" to "party congrats", "🚀" to "rocket ship", "☕" to "coffee",
                    "💯" to "100", "✨" to "sparkle magic", "😮" to "wow", "😢" to "sad",
                    "😅" to "sweat", "🙌" to "celebrate", "👏" to "clap", "💪" to "strong",
                    "🤝" to "handshake", "🎯" to "target", "⚡" to "bolt", "🌟" to "glow",
                    "💎" to "gem", "📌" to "pin", "📍" to "location", "✅" to "check done",
                )
            }
            val stickers = remember {
                listOf(
                    "🔥" to "On fire", "🎉" to "Congrats", "☕" to "Coffee", "🚀" to "Ship it",
                    "👍" to "Approved", "❤️" to "Love", "😂" to "LOL", "🙏" to "Thanks",
                    "💯" to "100%", "✨" to "Magic", "📌" to "Noted", "🎯" to "Bullseye",
                )
            }
            val gifs = remember {
                listOf(
                    "Thumbs Up" to Color(0xFF00A884),
                    "Mind Blown" to Color(0xFF7F66FF),
                    "Party Time" to Color(0xFFF58C3D),
                    "Coffee Break" to Color(0xFF6B4F3B),
                    "High Five" to Color(0xFF3D9BF5),
                    "Typing..." to Color(0xFFBF59CF),
                )
            }
            Column(modifier = Modifier.fillMaxWidth().height(258.dp).background(colors.bgPanel)) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(colors.bgPanelAlt).padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    listOf("Emoji", "Stickers", "GIFs").forEachIndexed { idx, label ->
                        Text(
                            label,
                            color = if (pickerTab == idx) colors.accent else colors.textSecondary,
                            fontSize = 13.5.sp,
                            fontWeight = if (pickerTab == idx) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (pickerTab == idx) colors.chipActive else Color.Transparent)
                                .clickable { pickerTab = idx }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .height(34.dp)
                        .clip(RoundedCornerShape(17.dp))
                        .background(colors.bgSearch)
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(16.dp))
                    Box(Modifier.weight(1f)) {
                        if (pickerQuery.isEmpty()) Text("Search ${listOf("emoji", "stickers", "GIFs")[pickerTab]}", color = colors.textFaint, fontSize = 13.sp)
                        BasicTextField(
                            value = pickerQuery,
                            onValueChange = { pickerQuery = it },
                            singleLine = true,
                            textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.sp),
                            cursorBrush = SolidColor(colors.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                val q = pickerQuery.trim().lowercase()
                when (pickerTab) {
                    0 -> {
                        val list = if (q.isEmpty()) emojis else emojis.filter { it.second.contains(q) || it.first.contains(q) }
                        LazyVerticalGrid(columns = GridCells.Fixed(8), modifier = Modifier.fillMaxSize().padding(horizontal = 6.dp)) {
                            items(list) { (e, _) ->
                                Box(Modifier.aspectRatio(1f).clickable { draft += e }, contentAlignment = Alignment.Center) {
                                    Text(e, fontSize = 24.sp)
                                }
                            }
                        }
                    }
                    1 -> {
                        val list = if (q.isEmpty()) stickers else stickers.filter { it.second.lowercase().contains(q) }
                        LazyVerticalGrid(columns = GridCells.Fixed(4), modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list) { (icon, lbl) ->
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.bgTile)
                                        .clickable {
                                            onSendMedia(MediaKind.STICKER, ByteArray(128), "image/webp", "$icon $lbl", "$lbl.webp", 0, false)
                                            showEmojiPicker = false
                                        }
                                        .padding(vertical = 10.dp, horizontal = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(icon, fontSize = 28.sp)
                                    Text(lbl, color = colors.textSecondary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    else -> {
                        val list = if (q.isEmpty()) gifs else gifs.filter { it.first.lowercase().contains(q) }
                        LazyVerticalGrid(columns = GridCells.Fixed(2), modifier = Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(list) { (lbl, bg) ->
                                Box(
                                    modifier = Modifier
                                        .height(68.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(bg)
                                        .clickable {
                                            onSendText("[GIF] $lbl", replyingTo)
                                            replyingTo = null
                                            showEmojiPicker = false
                                        }
                                        .padding(10.dp),
                                ) {
                                    Text("GIF", color = Color.White.copy(alpha = 0.85f), fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopEnd).clip(RoundedCornerShape(4.dp)).background(Color.Black.copy(alpha = 0.35f)).padding(horizontal = 5.dp, vertical = 1.dp))
                                    Text(lbl, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomStart))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Message Long-Press Menu
    menuMsg?.let { msg ->
        ModalBottomSheet(onDismissRequest = { menuMsg = null }, containerColor = colors.popup) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    QUICK_REACTIONS.forEach { emoji ->
                        Text(emoji, fontSize = 26.sp, modifier = Modifier.clickable { onReact(msg, emoji); menuMsg = null }.padding(6.dp))
                    }
                }
                HorizontalDivider(color = colors.border)
                SheetActionRow(Icons.Filled.Reply, "Reply") { replyingTo = msg; menuMsg = null }
                SheetActionRow(Icons.Filled.ContentCopy, "Copy") { clipboard.setText(AnnotatedString(msg.body)); onShowToast("Copied"); menuMsg = null }
                SheetActionRow(Icons.Filled.CheckBox, "Select") { selectedMsgIds.add(msg.id); menuMsg = null }
                if (!msg.viewOnce) SheetActionRow(Icons.Filled.Forward, "Forward") { forwardMsg = msg; menuMsg = null }
                val mContent = msg.content as? MessageContent.Media
                if (mContent != null && !msg.viewOnce) {
                    val hasLocal = !mContent.localPath.isNullOrBlank() && File(mContent.localPath).exists()
                    SheetActionRow(Icons.Filled.Download, if (hasLocal) "Save to Gallery" else "Download attachment") {
                        if (hasLocal) {
                            val f = File(mContent.localPath!!)
                            val res = StatusMediaManager.saveFileToGallery(context, f, StatusMediaManager.mimeForExtension(f.extension))
                            onShowToast(res.message)
                        } else {
                            onRequestMediaDownload(msg)
                            onShowToast("Downloading attachment…")
                        }
                        menuMsg = null
                    }
                    if (hasLocal) {
                        SheetActionRow(Icons.Filled.Share, "Share media") {
                            val f = File(mContent.localPath!!)
                            StatusMediaManager.shareMediaFile(context, f, StatusMediaManager.mimeForExtension(f.extension))
                            menuMsg = null
                        }
                    }
                }
                SheetActionRow(Icons.Filled.PushPin, if (msg.pinned) "Unpin" else "Pin (24 hours)") { onTogglePinMessage(msg, PinDuration.HOURS_24); menuMsg = null }
                SheetActionRow(if (msg.starred) Icons.Filled.StarOutline else Icons.Filled.Star, if (msg.starred) "Unstar" else "Star") { onToggleStar(msg); menuMsg = null }
                SheetActionRow(Icons.Filled.Info, "Message info") { infoMsg = msg; menuMsg = null }
                if (msg.fromMe && !msg.revoked) {
                    SheetActionRow(Icons.Filled.Edit, "Edit") { editingMsg = msg; draft = msg.body; menuMsg = null }
                }
                SheetActionRow(Icons.Filled.Delete, "Delete for me") { onDeleteForMe(msg); menuMsg = null }
                if (msg.fromMe && !msg.revoked) {
                    SheetActionRow(Icons.Filled.DeleteForever, "Delete for everyone", danger = true) { onRevokeMessage(msg); menuMsg = null }
                }
            }
        }
    }

    // Attach Menu Sheet
    if (showAttach) {
        ModalBottomSheet(onDismissRequest = { showAttach = false }, containerColor = colors.popup) {
            Column(modifier = Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("Attach", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    AttachTile(Icons.Filled.Description, "Document", Color(0xFF7F66FF)) { showAttach = false; docPicker.launch("*/*") }
                    AttachTile(Icons.Filled.PhotoLibrary, "Gallery", Color(0xFFBF59CF)) { showAttach = false; photoPicker.launch("image/*") }
                    AttachTile(Icons.Filled.Poll, "Poll", Color(0xFF00A884)) { showAttach = false; showPollBuilder = true }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    AttachTile(Icons.Filled.Event, "Event", Color(0xFFF58C3D)) { showAttach = false; showEventBuilder = true }
                    AttachTile(Icons.Filled.LocationOn, "Location", Color(0xFF25D366)) { showAttach = false; showLocationBuilder = true }
                    AttachTile(Icons.Filled.Person, "Contact", Color(0xFF3D9BF5)) { showAttach = false; showContactBuilder = true }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    // Poll Builder
    if (showPollBuilder) {
        PollBuilderDialog(
            onDismiss = { showPollBuilder = false },
            onCreate = { q, opts, mult -> onCreatePoll(q, opts, mult); showPollBuilder = false },
        )
    }

    // Event Builder
    if (showEventBuilder) {
        EventBuilderDialog(
            onDismiss = { showEventBuilder = false },
            onCreate = { name, desc, start, loc, call -> onCreateEvent(name, desc, start, loc, call); showEventBuilder = false },
        )
    }

    // Location Builder
    if (showLocationBuilder) {
        var name by remember { mutableStateOf("Central Jakarta") }
        var lat by remember { mutableStateOf("-6.1754") }
        var lng by remember { mutableStateOf("106.8272") }
        AlertDialog(
            onDismissRequest = { showLocationBuilder = false },
            containerColor = colors.popup,
            title = { Text("Share location", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Place name") }, singleLine = true)
                    OutlinedTextField(lat, { lat = it }, label = { Text("Latitude") }, singleLine = true)
                    OutlinedTextField(lng, { lng = it }, label = { Text("Longitude") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSendLocation(name, lat.toDoubleOrNull() ?: 0.0, lng.toDoubleOrNull() ?: 0.0)
                    showLocationBuilder = false
                }) { Text("Send", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { showLocationBuilder = false }) { Text("Cancel") } },
        )
    }

    // Contact Builder
    if (showContactBuilder) {
        var cname by remember { mutableStateOf("") }
        var cphone by remember { mutableStateOf("+62 ") }
        AlertDialog(
            onDismissRequest = { showContactBuilder = false },
            containerColor = colors.popup,
            title = { Text("Share contact", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(cname, { cname = it }, label = { Text("Full name") }, singleLine = true)
                    OutlinedTextField(cphone, { cphone = it }, label = { Text("Phone number") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (cname.isNotBlank()) onSendContact(cname, cphone)
                    showContactBuilder = false
                }) { Text("Send", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { showContactBuilder = false }) { Text("Cancel") } },
        )
    }

    // Forward Picker
    forwardMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = { forwardMsg = null },
            containerColor = colors.popup,
            title = { Text("Forward to…", color = colors.textPrimary) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    itemsIndexed(state.chats.filter { it.kind != ChatKind.CHANNEL }) { _, target ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onForward(msg, target.jid); forwardMsg = null }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            WhatNextAvatar(target.title, target.avatarSeed, size = 34.dp, isGroup = target.kind == ChatKind.GROUP)
                            Text(target.title, color = colors.textPrimary, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwardMsg = null }) { Text("Close") } },
        )
    }

    // Message Info Detailed Receipt Timeline Dialog
    infoMsg?.let { msg ->
        val tsLabel = "${FormatUtils.formatDateDivider(msg.timestamp)} ${FormatUtils.formatClock(msg.timestamp)}"
        val isRead = msg.delivery == DeliveryState.READ
        val isDelivered = msg.delivery == DeliveryState.DELIVERED || isRead
        AlertDialog(
            onDismissRequest = { infoMsg = null },
            containerColor = colors.popup,
            title = { Text("Message info", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (msg.fromMe) colors.bubbleOut else colors.bubbleIn)
                            .padding(10.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(msg.body.ifBlank { "Media message" }, color = colors.textPrimary, fontSize = 13.5.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            Text(FormatUtils.formatClock(msg.timestamp), color = colors.textFaint, fontSize = 11.sp, modifier = Modifier.align(Alignment.End))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (msg.edited) Text("Edited", color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(colors.chipActive).padding(horizontal = 6.dp, vertical = 2.dp))
                        if (msg.forwarded) Text("Forwarded", color = colors.textSecondary, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(colors.bgTile).padding(horizontal = 6.dp, vertical = 2.dp))
                        if (msg.expiresAt > 0L) Text("Ephemeral", color = colors.warning, fontSize = 11.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(colors.bgTile).padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                    HorizontalDivider(color = colors.border)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.DoneAll, contentDescription = null, tint = if (isRead) colors.tickRead else colors.textFaint, modifier = Modifier.size(18.dp))
                            Text("Read", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(if (isRead) tsLabel else "—", color = colors.textSecondary, fontSize = 12.5.sp)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.DoneAll, contentDescription = null, tint = if (isDelivered) colors.textSecondary else colors.textFaint, modifier = Modifier.size(18.dp))
                            Text("Delivered", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(if (isDelivered) tsLabel else "Pending", color = colors.textSecondary, fontSize = 12.5.sp)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Filled.Check, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            Text("Sent", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        Text(tsLabel, color = colors.textSecondary, fontSize = 12.5.sp)
                    }
                    HorizontalDivider(color = colors.border)
                    Text("ID: ${msg.id}", color = colors.textFaint, fontSize = 11.sp)
                }
            },
            confirmButton = { TextButton(onClick = { infoMsg = null }) { Text("Close", color = colors.accent) } },
        )
    }

    // Order Details Dialog
    openOrder?.let { order ->
        val details = state.orderDetails[order.orderId]
        AlertDialog(
            onDismissRequest = { openOrder = null },
            containerColor = colors.popup,
            title = { Text("Order #${order.orderId}", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Status: ${order.status}", color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    if (details != null) {
                        details.items.forEach { item ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("${item.quantity}x ${item.name}", color = colors.textPrimary, fontSize = 13.sp)
                                Text(FormatUtils.formatMoney(item.priceAmount1000, item.currency), color = colors.textSecondary, fontSize = 13.sp)
                            }
                        }
                        HorizontalDivider(color = colors.border)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Total", color = colors.textPrimary, fontWeight = FontWeight.Bold)
                            Text(FormatUtils.formatMoney(details.total1000, details.currency), color = colors.accent, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        Text("${order.itemCount} items • ${FormatUtils.formatMoney(order.totalAmount1000, order.currency)}", color = colors.textPrimary)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { openOrder = null }) { Text("Done", color = colors.accent) } },
        )
    }

    // Photo/Video Fullscreen Viewer with ExoPlayer, Save to Gallery, Share, and Media Details
    mediaViewerMsg?.let { initialMsg ->
        val msg = messages.firstOrNull { it.id == initialMsg.id } ?: initialMsg
        val c = msg.content as? MessageContent.Media
        val localFile = c?.localPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
        val isVideo = c?.mediaKind == MediaKind.VIDEO && localFile != null
        val bmp = rememberFileBitmap(if (c?.mediaKind == MediaKind.PHOTO) localFile?.absolutePath else null)
            ?: rememberAssetBitmap(c?.assetName)
            ?: rememberBase64Bitmap(msg.thumbnailB64)

        val viewerPlayer = remember(msg.id, localFile?.absolutePath, isVideo) {
            if (isVideo && localFile != null) {
                ExoPlayer.Builder(context).build().apply {
                    setMediaItem(MediaItem.fromUri(Uri.fromFile(localFile)))
                    prepare()
                    playWhenReady = true
                }
            } else null
        }
        DisposableEffect(viewerPlayer) {
            onDispose { viewerPlayer?.release() }
        }

        Dialog(
            onDismissRequest = {
                if (showMediaDetails) showMediaDetails = false else mediaViewerMsg = null
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
                when {
                    isVideo && viewerPlayer != null -> {
                        AndroidView(
                            factory = { ctx ->
                                PlayerView(ctx).apply {
                                    useController = true
                                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    layoutParams = FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    player = viewerPlayer
                                }
                            },
                            update = { it.player = viewerPlayer },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    bmp != null -> {
                        Image(bmp.asImageBitmap(), contentDescription = c?.caption, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                    }
                    c?.downloadState == MediaDownloadState.FAILED -> {
                        Column(modifier = Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(c.mediaError ?: "Media could not be downloaded", color = Color.White, fontSize = 14.sp)
                            OutlinedButton(onClick = { onRequestMediaDownload(msg) }) {
                                Text("Retry", color = Color(0xFF25D366))
                            }
                        }
                    }
                    else -> {
                        CircularProgressIndicator(color = Color(0xFF25D366), modifier = Modifier.align(Alignment.Center))
                    }
                }

                // Top toolbar
                Row(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .systemBarsPadding()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { mediaViewerMsg = null }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close", tint = Color.White)
                        }
                        Column {
                            Text(if (msg.fromMe) "You" else resolvedChatName, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text(FormatUtils.formatChatListTime(msg.timestamp), color = Color.White.copy(alpha = 0.75f), fontSize = 11.5.sp)
                        }
                    }
                    Row {
                        if (localFile != null && !msg.viewOnce) {
                            IconButton(onClick = {
                                val res = StatusMediaManager.saveFileToGallery(context, localFile, StatusMediaManager.mimeForExtension(localFile.extension))
                                onShowToast(res.message)
                            }) {
                                Icon(Icons.Filled.Download, contentDescription = "Save to Gallery", tint = Color.White)
                            }
                            IconButton(onClick = {
                                StatusMediaManager.shareMediaFile(context, localFile, StatusMediaManager.mimeForExtension(localFile.extension))
                            }) {
                                Icon(Icons.Filled.Share, contentDescription = "Share", tint = Color.White)
                            }
                        }
                        IconButton(onClick = { showMediaDetails = true }) {
                            Icon(Icons.Filled.Info, contentDescription = "Media details", tint = Color.White)
                        }
                    }
                }

                if (!c?.caption.isNullOrBlank()) {
                    Text(
                        c!!.caption,
                        color = Color.White,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                    )
                }

                if (showMediaDetails) {
                    AlertDialog(
                        onDismissRequest = { showMediaDetails = false },
                        containerColor = Color(0xFF1F2C34),
                        title = { Text("Media details", color = Color.White) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Type: ${c?.mediaKind?.name ?: "MEDIA"}", color = Color.LightGray, fontSize = 13.sp)
                                if (localFile != null) {
                                    Text("Saved offline: ${FormatUtils.formatBytes(localFile.length())}", color = Color(0xFF25D366), fontSize = 13.sp)
                                    Text("File: ${localFile.name}", color = Color.LightGray, fontSize = 12.sp)
                                } else {
                                    Text("Status: ${c?.downloadState?.name ?: "Not downloaded"}", color = Color.LightGray, fontSize = 13.sp)
                                }
                                if (c?.width != null && c.height != null) {
                                    Text("Resolution: ${c.width}×${c.height}", color = Color.LightGray, fontSize = 13.sp)
                                }
                                if (c?.seconds ?: 0 > 0) {
                                    Text("Duration: ${FormatUtils.formatDuration(c!!.seconds)}", color = Color.LightGray, fontSize = 13.sp)
                                }
                                Text("Timestamp: ${FormatUtils.formatDateDivider(msg.timestamp)} ${FormatUtils.formatClock(msg.timestamp)}", color = Color.LightGray, fontSize = 12.sp)
                            }
                        },
                        confirmButton = { TextButton(onClick = { showMediaDetails = false }) { Text("Close", color = Color(0xFF25D366)) } },
                    )
                }
            }
        }
    }

    // Staged Photo Editor Screen
    stagedUri?.let { (uri, kind) ->
        PhotoStagingEditor(
            uri = uri,
            onCancel = { stagedUri = null },
            onSend = { caption, viewOnce ->
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    onSendMedia(kind, bytes, mime, caption, "photo.jpg", 0, viewOnce)
                }
                stagedUri = null
            },
        )
    }
}

@Composable
private fun AttachTile(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, color: Color, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(label, color = colors.textSecondary, fontSize = 12.sp)
    }
}

@Composable
private fun PollBuilderDialog(onDismiss: () -> Unit, onCreate: (String, List<String>, Boolean) -> Unit) {
    val colors = LocalWhatNextColors.current
    var q by remember { mutableStateOf("") }
    var opt1 by remember { mutableStateOf("") }
    var opt2 by remember { mutableStateOf("") }
    var opt3 by remember { mutableStateOf("") }
    var mult by remember { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.popup,
        title = { Text("Create poll", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(q, { q = it }, label = { Text("Question") }, singleLine = true)
                OutlinedTextField(opt1, { opt1 = it }, label = { Text("Option 1") }, singleLine = true)
                OutlinedTextField(opt2, { opt2 = it }, label = { Text("Option 2") }, singleLine = true)
                OutlinedTextField(opt3, { opt3 = it }, label = { Text("Option 3 (optional)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Allow multiple answers", color = colors.textPrimary, fontSize = 14.sp)
                    WhatNextSwitch(mult) { mult = it }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onCreate(q, listOf(opt1, opt2, opt3), mult) }) { Text("Send", color = colors.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun EventBuilderDialog(onDismiss: () -> Unit, onCreate: (String, String, Long, String, Boolean) -> Unit) {
    val colors = LocalWhatNextColors.current
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var loc by remember { mutableStateOf("") }
    var videoCall by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.popup,
        title = { Text("Create event", color = colors.textPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Event name") }, singleLine = true)
                OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                OutlinedTextField(loc, { loc = it }, label = { Text("Location") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Video call link", color = colors.textPrimary, fontSize = 14.sp)
                    WhatNextSwitch(videoCall) { videoCall = it }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val start = (System.currentTimeMillis() / 1000L) + 3600L
                onCreate(name, desc, start, loc, videoCall)
            }) { Text("Create", color = colors.accent) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PhotoStagingEditor(uri: Uri, onCancel: () -> Unit, onSend: (String, Boolean) -> Unit) {
    val context = LocalContext.current
    var caption by remember { mutableStateOf("") }
    var viewOnce by remember { mutableStateOf(false) }
    var hd by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf("none") } // none | crop | pen | text | sticker
    var cropRatioIdx by remember { mutableIntStateOf(0) }
    val cropRatios = listOf("Free", "1:1", "4:3", "16:9")
    var rotation by remember { mutableFloatStateOf(0f) }
    val penColors = listOf(Color(0xFF25D366), Color.White, Color(0xFFFF3B30), Color(0xFFFFCC00), Color(0xFF007AFF), Color.Black)
    var selectedColor by remember { mutableStateOf(penColors[0]) }
    val strokes = remember { mutableStateListOf<Pair<Path, Color>>() }
    val redoStrokes = remember { mutableStateListOf<Pair<Path, Color>>() }
    var showTextDialog by remember { mutableStateOf(false) }
    var overlayText by remember { mutableStateOf("") }
    var showStickerRow by remember { mutableStateOf(false) }
    val overlayStickers = remember { mutableStateListOf<String>() }
    val bmp = remember(uri) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }

    Dialog(onDismissRequest = onCancel, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(modifier = Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
            // Top Toolbar: 4 tools + Rotate + Undo + Redo + HD
            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = Color.White) }
                Text(
                    "HD",
                    color = if (hd) Color(0xFF25D366) else Color.White,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { hd = !hd }.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                IconButton(onClick = {
                    activeTool = if (activeTool == "crop") "none" else "crop"
                    if (activeTool == "crop") cropRatioIdx = (cropRatioIdx + 1) % cropRatios.size
                }) {
                    Icon(Icons.Filled.Crop, contentDescription = "Crop", tint = if (activeTool == "crop") Color(0xFF25D366) else Color.White)
                }
                IconButton(onClick = { activeTool = if (activeTool == "pen") "none" else "pen" }) {
                    Icon(Icons.Filled.Edit, contentDescription = "Pen", tint = if (activeTool == "pen") Color(0xFF25D366) else Color.White)
                }
                IconButton(onClick = { activeTool = "text"; showTextDialog = true }) {
                    Icon(Icons.Filled.TextFields, contentDescription = "Text", tint = if (overlayText.isNotBlank()) Color(0xFF25D366) else Color.White)
                }
                IconButton(onClick = { showStickerRow = !showStickerRow; activeTool = if (showStickerRow) "sticker" else "none" }) {
                    Icon(Icons.Filled.EmojiEmotions, contentDescription = "Sticker", tint = if (showStickerRow) Color(0xFF25D366) else Color.White)
                }
                IconButton(onClick = { rotation = (rotation + 90f) % 360f }) {
                    Icon(Icons.Filled.RotateRight, contentDescription = "Rotate 90°", tint = Color.White)
                }
                if (strokes.isNotEmpty()) {
                    IconButton(onClick = { redoStrokes.add(strokes.removeAt(strokes.lastIndex)) }) {
                        Icon(Icons.Filled.Undo, contentDescription = "Undo", tint = Color.White)
                    }
                }
                if (redoStrokes.isNotEmpty()) {
                    IconButton(onClick = { strokes.add(redoStrokes.removeAt(redoStrokes.lastIndex)) }) {
                        Icon(Icons.Filled.Redo, contentDescription = "Redo", tint = Color.White)
                    }
                }
            }

            if (activeTool == "pen") {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ink:", color = Color.LightGray, fontSize = 12.sp)
                    penColors.forEach { c ->
                        Box(
                            Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(c)
                                .border(if (selectedColor == c) 2.dp else 1.dp, if (selectedColor == c) Color.White else Color.Gray, CircleShape)
                                .clickable { selectedColor = c },
                        )
                    }
                }
            }
            if (showStickerRow) {
                Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    listOf("🔥", "😂", "❤️", "🎉", "⭐", "💯").forEach { s ->
                        Text(s, fontSize = 24.sp, modifier = Modifier.clickable { overlayStickers.add(s) })
                    }
                }
            }
            if (activeTool == "crop") {
                Text(
                    "Crop ratio: ${cropRatios[cropRatioIdx]} (tap Crop to cycle)",
                    color = Color(0xFF25D366),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(activeTool, selectedColor) {
                        if (activeTool == "pen") {
                            detectDragGestures(
                                onDragStart = { offset ->
                                    redoStrokes.clear()
                                    strokes.add(Path().apply { moveTo(offset.x, offset.y) } to selectedColor)
                                },
                                onDrag = { change, _ ->
                                    strokes.lastOrNull()?.first?.lineTo(change.position.x, change.position.y)
                                },
                            )
                        }
                    },
            ) {
                if (bmp != null) {
                    Image(
                        bmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = rotation },
                    )
                }
                if (activeTool == "crop" && cropRatioIdx > 0) {
                    val ratio = when (cropRatioIdx) { 1 -> 1f; 2 -> 4f / 3f; else -> 16f / 9f }
                    Box(
                        Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth(0.86f)
                            .aspectRatio(ratio)
                            .border(2.dp, Color(0xFF25D366), RoundedCornerShape(4.dp)),
                    )
                }
                Canvas(modifier = Modifier.fillMaxSize()) {
                    strokes.forEach { (p, col) -> drawPath(p, col, style = Stroke(width = 8f, cap = StrokeCap.Round)) }
                }
                if (overlayText.isNotBlank()) {
                    Text(
                        overlayText,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
                if (overlayStickers.isNotEmpty()) {
                    Row(modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        overlayStickers.forEach { Text(it, fontSize = 36.sp) }
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = caption,
                    onValueChange = { caption = it },
                    placeholder = { Text("Add a caption…", color = Color.LightGray) },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewOnce = !viewOnce }) {
                    Text("1", color = if (viewOnce) Color(0xFF25D366) else Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                }
                FloatingActionButton(
                    onClick = { onSend(caption, viewOnce) },
                    containerColor = Color(0xFF25D366),
                    contentColor = Color.Black,
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send") }
            }
        }
    }

    if (showTextDialog) {
        var temp by remember { mutableStateOf(overlayText) }
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            containerColor = Color(0xFF202C33),
            title = { Text("Add text overlay", color = Color.White) },
            text = { OutlinedTextField(temp, { temp = it }, singleLine = true, placeholder = { Text("Text…") }) },
            confirmButton = { TextButton(onClick = { overlayText = temp; showTextDialog = false }) { Text("Apply", color = Color(0xFF25D366)) } },
            dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("Cancel", color = Color.LightGray) } },
        )
    }
}
