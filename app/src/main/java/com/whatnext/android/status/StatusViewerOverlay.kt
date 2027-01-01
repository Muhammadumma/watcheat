package com.whatnext.android.status

import android.net.Uri
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.model.Chat
import com.whatnext.android.model.ContactNameFormat
import com.whatnext.android.model.MediaDownloadState
import com.whatnext.android.model.StatusPost
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.components.rememberAssetBitmap
import com.whatnext.android.ui.components.rememberBase64Bitmap
import com.whatnext.android.ui.components.rememberFileBitmap
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.delay
import java.io.File

/**
 * Full-screen WhatsApp status viewer supporting grouped multi-item playback,
 * real Media3 ExoPlayer video playback, swipe/tap navigation, hold-to-pause,
 * mute/unmute audio, smooth transitions, save to Gallery / app folder, share,
 * repost, and open-in-Studio editor handoff.
 */
@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalComposeUiApi::class)
@Composable
fun StatusViewerOverlay(
    items: List<StatusPost>,
    initialIndex: Int,
    chats: List<Chat> = emptyList(),
    nameFormat: ContactNameFormat = ContactNameFormat.SAVED_NAME,
    authorPhotoByJid: Map<String, String?> = emptyMap(),
    onDismiss: () -> Unit,
    onMarkSeen: (String) -> Unit,
    onRequestFullMedia: (StatusPost) -> Unit,
    onCancelMediaFetch: (String) -> Unit = {},
    onHeart: (String) -> Unit,
    onReply: (String, String) -> Unit,
    onToggleMuteAuthor: (String) -> Unit,
    onSaveGallery: (StatusPost) -> Unit,
    onSaveAppFolder: (StatusPost) -> Unit,
    onShare: (StatusPost) -> Unit,
    onRepost: (StatusPost) -> Unit,
    onOpenInEditor: (StatusPost) -> Unit,
) {
    val context = LocalContext.current
    var currentIndex by remember { mutableIntStateOf(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))) }
    var isPaused by remember { mutableStateOf(false) }
    var isAudioMuted by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var replyText by remember { mutableStateOf("") }
    var showActionsMenu by remember { mutableStateOf(false) }
    var swipeAccum by remember { mutableFloatStateOf(0f) }

    val status = items.getOrNull(currentIndex)
    if (status == null) {
        LaunchedEffect(Unit) { onDismiss() }
        return
    }

    val hasLocalVideo = status.isVideo && !status.localPath.isNullOrBlank() && File(status.localPath).exists()
    val displayAuthor = remember(status.authorJid, status.authorName, chats, nameFormat) {
        if (status.fromMe) "My status"
        else ContactNameResolver.resolveForJid(chats, status.authorJid, nameFormat, status.authorName)
    }

    BackHandler {
        onCancelMediaFetch(status.id)
        onDismiss()
    }

    // Mark seen & fetch full media when entering a status item; cancel abandoned request on leave/switch
    LaunchedEffect(status.id) {
        progress = 0f
        onMarkSeen(status.id)
        if ((status.isPhoto || status.isVideo) && (status.localPath.isNullOrBlank() || !File(status.localPath).exists())) {
            onRequestFullMedia(status)
        }
    }
    DisposableEffect(status.id) {
        onDispose { onCancelMediaFetch(status.id) }
    }

    // Real ExoPlayer for video statuses
    val exoPlayer = remember(status.id, hasLocalVideo) {
        if (hasLocalVideo) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.fromFile(File(status.localPath!!))))
                volume = if (isAudioMuted) 0f else 1f
                repeatMode = Player.REPEAT_MODE_OFF
                prepare()
                playWhenReady = !isPaused
            }
        } else null
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    LaunchedEffect(exoPlayer, isPaused) {
        exoPlayer?.playWhenReady = !isPaused
    }

    LaunchedEffect(exoPlayer, isAudioMuted) {
        exoPlayer?.volume = if (isAudioMuted) 0f else 1f
    }

    // Automatic playback progress + auto-advance
    LaunchedEffect(status.id, isPaused, exoPlayer, replyText.isNotEmpty(), showActionsMenu) {
        val paused = isPaused || replyText.isNotEmpty() || showActionsMenu
        if (paused) return@LaunchedEffect
        if (exoPlayer != null) {
            while (true) {
                val dur = exoPlayer.duration.takeIf { it > 0L } ?: 6000L
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                progress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                if (exoPlayer.playbackState == Player.STATE_ENDED) {
                    if (currentIndex < items.lastIndex) currentIndex++ else onDismiss()
                    return@LaunchedEffect
                }
                delay(50L)
            }
        } else {
            val stepMs = 50L
            val totalMs = 6000L
            while (progress < 1f) {
                delay(stepMs)
                progress = (progress + stepMs.toFloat() / totalMs.toFloat()).coerceAtMost(1f)
            }
            if (currentIndex < items.lastIndex) currentIndex++ else onDismiss()
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(status.backgroundArgb?.let { Color(it.toInt()) } ?: Color(0xFF0B1014))
                .systemBarsPadding()
                .pointerInput(currentIndex, items.size) {
                    detectHorizontalDragGestures(
                        onDragStart = { swipeAccum = 0f },
                        onDragEnd = {
                            if (swipeAccum < -90f) {
                                if (currentIndex < items.lastIndex) currentIndex++ else onDismiss()
                            } else if (swipeAccum > 90f) {
                                if (currentIndex > 0) currentIndex--
                            }
                        },
                        onHorizontalDrag = { _, delta -> swipeAccum += delta },
                    )
                },
        ) {
            // Animated content transition between status items
            AnimatedContent(
                targetState = status,
                transitionSpec = {
                    (fadeIn() + slideInHorizontally { if (targetState.timestamp >= initialState.timestamp) it / 6 else -it / 6 })
                        .togetherWith(fadeOut() + slideOutHorizontally { if (targetState.timestamp >= initialState.timestamp) -it / 6 else it / 6 })
                },
                label = "status_transition",
                modifier = Modifier.fillMaxSize(),
            ) { item ->
                val itemLocalVideo = item.isVideo && !item.localPath.isNullOrBlank() && File(item.localPath).exists()
                val bmp = rememberFileBitmap(if (!item.isVideo) item.localPath else null)
                    ?: rememberAssetBitmap(item.assetName)
                    ?: rememberBase64Bitmap(item.thumbnailB64)

                Box(modifier = Modifier.fillMaxSize()) {
                    when {
                        itemLocalVideo && exoPlayer != null && item.id == status.id -> {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        layoutParams = FrameLayout.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                        )
                                        player = exoPlayer
                                    }
                                },
                                update = { it.player = exoPlayer },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        bmp != null -> {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = item.body,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        else -> {
                            val fontFam = when (item.fontStyle % 3) {
                                1 -> FontFamily.Serif
                                2 -> FontFamily.Monospace
                                else -> FontFamily.SansSerif
                            }
                            Text(
                                text = item.body.ifBlank { if (item.isVideo) "Video status" else "Status update" },
                                color = Color.White,
                                fontSize = 26.sp,
                                fontFamily = fontFam,
                                fontStyle = if (item.fontStyle % 2 == 1) FontStyle.Italic else FontStyle.Normal,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.align(Alignment.Center).padding(32.dp),
                            )
                        }
                    }

                    // Never block an already-visible thumbnail/preview with a centered modal spinner!
                    if (item.mediaLoading && bmp == null && !itemLocalVideo) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.65f))
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                                Text(if (item.isVideo) "Downloading video…" else "Downloading photo…", color = Color.White, fontSize = 13.sp)
                                Text(
                                    "Cancel",
                                    color = Color(0xFF25D366),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { onCancelMediaFetch(item.id) },
                                )
                            }
                        }
                    }

                    // Non-blocking top-right pill when upgrading an already visible preview to HD
                    if (item.mediaLoading && bmp != null && !itemLocalVideo) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 74.dp, end = 12.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.Black.copy(alpha = 0.6f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 1.5.dp, modifier = Modifier.size(12.dp))
                            Text("HD…", color = Color.White, fontSize = 11.sp)
                            Icon(
                                Icons.Filled.Close,
                                contentDescription = "Cancel HD",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(14.dp).clickable { onCancelMediaFetch(item.id) },
                            )
                        }
                    }

                    if ((item.isVideo && !itemLocalVideo && !item.mediaLoading) || (item.mediaState == MediaDownloadState.FAILED && !item.mediaLoading)) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.68f),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.align(Alignment.Center).clickable { onRequestFullMedia(item) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(if (item.mediaState == MediaDownloadState.FAILED) Icons.Filled.Refresh else Icons.Filled.PlayArrow, null, tint = Color.White)
                                Text(
                                    item.mediaError?.takeIf { item.mediaState == MediaDownloadState.FAILED }
                                        ?: if (item.isVideo) "Tap to load video" else "Retry full quality",
                                    color = Color.White,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }

            // Hold-to-pause + Left/Right tap navigation zones (underneath top/bottom chrome)
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 84.dp, bottom = 116.dp)
                    .pointerInteropFilter { ev ->
                        when (ev.action) {
                            MotionEvent.ACTION_DOWN -> isPaused = true
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isPaused = false
                        }
                        false
                    },
            ) {
                Box(
                    modifier = Modifier.weight(0.32f).fillMaxHeight().clickable(
                        interactionSource = null,
                        indication = null,
                    ) { if (currentIndex > 0) currentIndex-- },
                )
                Box(
                    modifier = Modifier.weight(0.36f).fillMaxHeight().clickable(
                        interactionSource = null,
                        indication = null,
                    ) { isPaused = !isPaused },
                )
                Box(
                    modifier = Modifier.weight(0.32f).fillMaxHeight().clickable(
                        interactionSource = null,
                        indication = null,
                    ) { if (currentIndex < items.lastIndex) currentIndex++ else onDismiss() },
                )
            }

            // Top gradient + segmented progress + contact header
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items.forEachIndexed { idx, _ ->
                        val segProgress = when {
                            idx < currentIndex -> 1f
                            idx == currentIndex -> progress
                            else -> 0f
                        }
                        LinearProgressIndicator(
                            progress = { segProgress },
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        WhatNextAvatar(
                            name = displayAuthor,
                            seed = status.authorJid.hashCode(),
                            size = 36.dp,
                            photoB64 = authorPhotoByJid[status.authorJid],
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                displayAuthor,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(FormatUtils.formatChatListTime(status.timestamp), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                                val stateTag = when {
                                    status.localPath != null && File(status.localPath).exists() -> "Cached"
                                    status.mediaState == MediaDownloadState.PREVIEW_ONLY -> "Preview"
                                    status.mediaState == MediaDownloadState.FAILED -> "Retry"
                                    else -> null
                                }
                                if (stateTag != null) {
                                    Text("• $stateTag", color = Color.White.copy(alpha = 0.7f), fontSize = 11.sp)
                                }
                                if (isPaused) {
                                    Text("• Paused", color = Color(0xFF25D366), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { isPaused = !isPaused }) {
                            Icon(if (isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause, contentDescription = if (isPaused) "Resume" else "Pause", tint = Color.White)
                        }
                        if (status.isVideo) {
                            IconButton(onClick = { isAudioMuted = !isAudioMuted }) {
                                Icon(if (isAudioMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, contentDescription = if (isAudioMuted) "Unmute audio" else "Mute audio", tint = Color.White)
                            }
                        }
                        Box {
                            IconButton(onClick = { showActionsMenu = true }) {
                                Icon(Icons.Filled.MoreVert, contentDescription = "More actions", tint = Color.White)
                            }
                            DropdownMenu(expanded = showActionsMenu, onDismissRequest = { showActionsMenu = false }) {
                                if (status.isPhoto || status.isVideo) {
                                    DropdownMenuItem(
                                        text = { Text("Save to Gallery") },
                                        leadingIcon = { Icon(Icons.Filled.Download, null) },
                                        onClick = { showActionsMenu = false; onSaveGallery(status) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Save to P Life folder") },
                                        leadingIcon = { Icon(Icons.Filled.FolderOpen, null) },
                                        onClick = { showActionsMenu = false; onSaveAppFolder(status) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Open in Studio Editor") },
                                        leadingIcon = { Icon(Icons.Filled.MovieCreation, null) },
                                        onClick = { showActionsMenu = false; onOpenInEditor(status) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Share") },
                                        leadingIcon = { Icon(Icons.Filled.Share, null) },
                                        onClick = { showActionsMenu = false; onShare(status) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Repost status") },
                                        leadingIcon = { Icon(Icons.Filled.Repeat, null) },
                                        onClick = { showActionsMenu = false; onRepost(status) },
                                    )
                                }
                                if (!status.fromMe) {
                                    DropdownMenuItem(
                                        text = { Text(if (status.muted) "Unmute author" else "Mute author") },
                                        leadingIcon = { Icon(if (status.muted) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff, null) },
                                        onClick = { showActionsMenu = false; onToggleMuteAuthor(status.authorJid) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Bottom gradient: caption + quick save/share/edit strip + reply bar
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if ((status.isPhoto || status.isVideo) && status.body.isNotBlank()) {
                    Text(
                        text = status.body,
                        color = Color.White,
                        fontSize = 14.5.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                    )
                }

                if (status.isPhoto || status.isVideo) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        StatusActionPill(Icons.Filled.Download, "Save") { onSaveGallery(status) }
                        StatusActionPill(Icons.Filled.Share, "Share") { onShare(status) }
                        StatusActionPill(Icons.Filled.Repeat, "Repost") { onRepost(status) }
                        StatusActionPill(Icons.Filled.AutoFixHigh, "Edit") { onOpenInEditor(status) }
                    }
                }

                if (!status.fromMe) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedTextField(
                            value = replyText,
                            onValueChange = { replyText = it },
                            placeholder = { Text("Reply to status…", color = Color.White.copy(alpha = 0.7f)) },
                            singleLine = true,
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                unfocusedBorderColor = Color.White.copy(alpha = 0.5f),
                                focusedBorderColor = Color(0xFF25D366),
                            ),
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onHeart(status.id) }) {
                            Icon(
                                if (status.myReaction == "❤️") Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                contentDescription = "Heart",
                                tint = if (status.myReaction == "❤️") Color(0xFFFF4D6D) else Color.White,
                            )
                        }
                        if (replyText.isNotBlank()) {
                            IconButton(
                                onClick = {
                                    onReply(status.authorJid, replyText.trim())
                                    replyText = ""
                                },
                                modifier = Modifier.clip(CircleShape).background(Color(0xFF25D366)),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send reply", tint = Color.Black)
                            }
                        }
                    }
                } else if (status.viewers.isNotEmpty()) {
                    Row(
                        modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(Icons.Filled.Visibility, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Text("${status.viewers.size} views", color = Color.White, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusActionPill(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Surface(
        color = Color.White.copy(alpha = 0.16f),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(16.dp))
            Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}
