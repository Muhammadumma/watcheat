package com.whatnext.android.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import com.whatnext.android.util.RichTextParser
import kotlinx.coroutines.delay

@Composable
fun NoticePill(text: String, kind: NoticeKind) {
    val colors = LocalWhatNextColors.current
    val (bg, fg, icon) = when (kind) {
        NoticeKind.ENCRYPTION -> Triple(colors.systemChip, colors.systemText, Icons.Filled.Lock)
        NoticeKind.BUSINESS -> Triple(colors.noticeBusiness, colors.noticeBusinessText, Icons.Filled.VerifiedUser)
        NoticeKind.META_AI -> Triple(colors.noticeSystem, colors.noticeSystemText, Icons.Filled.AutoAwesome)
        NoticeKind.ONE_TIME_CODE -> Triple(colors.bubbleIn, colors.textPrimary, Icons.Filled.Password)
    }
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            Text(text, color = fg, fontSize = 11.5.sp, lineHeight = 15.sp)
        }
    }
}

@Composable
fun DateDividerPill(label: String) {
    val colors = LocalWhatNextColors.current
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(colors.bgPanelAlt).padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            Text(label, color = colors.textSecondary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    msg: Message,
    isGroup: Boolean,
    isChannel: Boolean,
    highlighted: Boolean = false,
    selected: Boolean = false,
    senderPhotoB64: String? = null,
    onClick: () -> Unit = {},
    onLongClick: () -> Unit,
    onQuoteClick: (String) -> Unit,
    onReactionClick: (String) -> Unit,
    onVotePoll: (Int) -> Unit,
    onRsvpEvent: (EventRsvp) -> Unit,
    onInteractiveClick: (InteractiveButton) -> Unit,
    onOpenOrder: (MessageContent.Order) -> Unit,
    onOpenMedia: (Message) -> Unit,
    onRequestMediaDownload: (Message) -> Unit = {},
    onViewOnceTap: () -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    val uriHandler = LocalUriHandler.current

    if (msg.content is MessageContent.Notice) {
        NoticePill(msg.body, msg.content.noticeKind)
        return
    }

    val bubbleShape = RoundedCornerShape(
        topStart = 12.dp,
        topEnd = 12.dp,
        bottomStart = if (msg.fromMe) 12.dp else 3.dp,
        bottomEnd = if (msg.fromMe) 3.dp else 12.dp,
    )
    // Authentic restrained WhatsApp bubble colors
    val baseFill = if (msg.fromMe) {
        if (colors.isDark) Color(0xFF005C4B) else Color(0xFFE7FFDB)
    } else {
        if (colors.isDark) Color(0xFF1F2C34) else Color(0xFFFFFFFF)
    }
    val highlightMod = if (highlighted) Modifier.border(1.5.dp, colors.accent, bubbleShape) else Modifier
    val bubbleBgMod = if (msg.fromMe && colors.gradient != null) {
        Modifier.background(Brush.linearGradient(listOf(colors.gradient.from.copy(alpha = 0.45f), colors.gradient.to.copy(alpha = 0.45f))), bubbleShape)
    } else {
        Modifier.background(baseFill, bubbleShape)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) colors.accent.copy(alpha = 0.16f) else Color.Transparent)
            .padding(horizontal = 8.dp, vertical = 1.5.dp),
        horizontalAlignment = if (msg.fromMe) Alignment.End else Alignment.Start,
    ) {
        Surface(
            shape = bubbleShape,
            color = Color.Transparent,
            shadowElevation = if (colors.isDark) 0.dp else 0.7.dp,
            modifier = Modifier
                .widthIn(min = 68.dp, max = 286.dp)
                .then(bubbleBgMod)
                .then(highlightMod)
                .clip(bubbleShape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        ) {
            Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)) {
            if (isGroup && !msg.fromMe && !msg.sender.isNullOrBlank()) {
                val senderColor = colors.avatarPair(msg.sender.hashCode()).glyph
                Text(msg.sender, color = senderColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
            }

            if (msg.forwarded) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(bottom = 2.dp)) {
                    Icon(Icons.Filled.Reply, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(13.dp))
                    Text(
                        text = if (msg.forwardingScore >= FORWARDED_MANY_TIMES_THRESHOLD) "Forwarded many times" else "Forwarded",
                        color = colors.textFaint,
                        fontSize = 11.5.sp,
                        fontStyle = FontStyle.Italic,
                    )
                }
            }

            if (!msg.quotedBody.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(colors.bgPanel.copy(alpha = 0.42f))
                        .clickable { msg.quotedId?.let(onQuoteClick) }
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(4.dp).height(38.dp).background(colors.accent))
                    Spacer(Modifier.width(8.dp))
                    Column(modifier = Modifier.padding(vertical = 4.dp)) {
                        Text(msg.quotedSender ?: "Message", color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(msg.quotedBody, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            // Content body
            if (msg.revoked) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Filled.Block, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(15.dp))
                    Text("This message was deleted", color = colors.textFaint, fontSize = 14.sp, fontStyle = FontStyle.Italic)
                }
            } else if (msg.viewOnce) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onViewOnceTap() }
                        .padding(horizontal = 6.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(22.dp).border(1.5.dp, colors.accent, CircleShape), contentAlignment = Alignment.Center) {
                        Text("1", color = colors.accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                    val voLabel = when (val c = msg.content) {
                        is MessageContent.Media -> when (c.mediaKind) {
                            MediaKind.VIDEO -> "Video (view once)"
                            MediaKind.VOICE, MediaKind.AUDIO -> "Voice message (view once)"
                            else -> "Photo (view once)"
                        }
                        else -> "View once message"
                    }
                    Text(voLabel, color = colors.textPrimary, fontSize = 13.5.sp, fontStyle = FontStyle.Italic)
                }
            } else {
                when (val c = msg.content) {
                    is MessageContent.Media -> MediaContentBlock(msg, c, senderPhotoB64, onOpenMedia, onRequestMediaDownload)
                    is MessageContent.Poll -> PollContentBlock(c, onVotePoll)
                    is MessageContent.Event -> EventContentBlock(c, onRsvpEvent)
                    is MessageContent.Location -> LocationContentBlock(c) {
                        runCatching { uriHandler.openUri("https://maps.google.com/?q=${c.latitude},${c.longitude}") }
                    }
                    is MessageContent.Contact -> ContactContentBlock(c)
                    is MessageContent.Order -> OrderContentBlock(c) { onOpenOrder(c) }
                    is MessageContent.Product -> ProductContentBlock(c)
                    is MessageContent.Carousel -> CarouselContentBlock(c)
                    is MessageContent.Buttons -> ButtonsContentBlock(msg.body, c, onInteractiveClick)
                    is MessageContent.ListMsg -> ListContentBlock(msg.body, c)
                    is MessageContent.Unsupported -> Text("⚠ Unsupported message: ${c.label}", color = colors.textSecondary, fontSize = 13.5.sp, fontStyle = FontStyle.Italic)
                    is MessageContent.Unavailable -> Text("Waiting for this message. This may take a while.", color = colors.textSecondary, fontSize = 13.5.sp, fontStyle = FontStyle.Italic)
                    is MessageContent.Other -> Text(c.label, color = colors.textSecondary, fontSize = 14.sp)
                    is MessageContent.Text, is MessageContent.Notice -> {}
                }

                // Embedded link preview
                msg.linkPreview?.let { lp ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 5.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgPanel.copy(alpha = 0.42f))
                            .clickable { runCatching { uriHandler.openUri(lp.url) } }
                            .padding(10.dp),
                    ) {
                        Text(lp.title, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (lp.description.isNotBlank()) {
                            Text(lp.description, color = colors.textSecondary, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(lp.url, color = colors.accent, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                val showTextBody = msg.body.isNotBlank() && when (msg.content) {
                    is MessageContent.Text, is MessageContent.Other -> true
                    is MessageContent.Media -> msg.content.caption.isNotBlank() && msg.content.mediaKind != MediaKind.VOICE && msg.content.mediaKind != MediaKind.DOCUMENT
                    else -> false
                }
                if (showTextBody) {
                    val parsed = remember(msg.body, colors.accent, colors.isDark) {
                        RichTextParser.parse(
                            raw = msg.body,
                            linkColor = if (colors.isDark) Color(0xFF53BDEB) else Color(0xFF027EB5),
                            mentionColor = colors.accent,
                            codeBgColor = colors.bgPanel.copy(alpha = 0.4f),
                        )
                    }
                    ClickableText(
                        text = parsed,
                        style = TextStyle(color = colors.textPrimary, fontSize = 14.5.sp, lineHeight = 20.sp),
                        onClick = { offset ->
                            parsed.getStringAnnotations("URL", offset, offset).firstOrNull()?.let {
                                runCatching { uriHandler.openUri(it.item) }
                            }
                        },
                    )
                }
            }

            // Meta row (views, pinned, starred, edited, time, ticks)
            Row(
                modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (isChannel && msg.viewsCount != null) {
                    Icon(Icons.Filled.Visibility, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(12.dp))
                    Text(FormatUtils.formatFollowers(msg.viewsCount), color = colors.textFaint, fontSize = 10.5.sp)
                }
                if (msg.expiresAt > 0L) Icon(Icons.Filled.Timer, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(12.dp))
                if (msg.pinned) Icon(Icons.Filled.PushPin, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(12.dp))
                if (msg.starred) Icon(Icons.Filled.Star, contentDescription = null, tint = colors.textFaint, modifier = Modifier.size(12.dp))
                if (msg.edited) Text("Edited", color = colors.textFaint, fontSize = 10.5.sp, fontStyle = FontStyle.Italic)
                Text(FormatUtils.formatClock(msg.timestamp), color = colors.textFaint, fontSize = 10.5.sp)
                if (msg.fromMe && !isChannel) DeliveryTicks(msg.delivery, size = 14.dp)
            }
            }
        }

        // Reaction pills
        if (msg.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.offset(y = (-6).dp).padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                for (rc in msg.reactions) {
                    val mine = msg.myReaction == rc.emoji
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (mine) colors.chipActive else colors.bgPanelAlt)
                            .border(1.dp, if (mine) colors.accent else colors.border, RoundedCornerShape(12.dp))
                            .clickable { onReactionClick(rc.emoji) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(rc.emoji, fontSize = 12.sp)
                        if (rc.count > 1) Text(rc.count.toString(), color = colors.textPrimary, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaContentBlock(
    msg: Message,
    c: MessageContent.Media,
    senderPhotoB64: String?,
    onOpen: (Message) -> Unit,
    onRequestDownload: (Message) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    when (c.mediaKind) {
        MediaKind.PHOTO, MediaKind.VIDEO -> {
            val fileBmp = rememberFileBitmap(if (c.mediaKind == MediaKind.PHOTO) c.localPath else null)
            val assetBmp = rememberAssetBitmap(c.assetName)
            val b64Bmp = rememberBase64Bitmap(msg.thumbnailB64)
            val bmp = fileBmp ?: assetBmp ?: b64Bmp
            val isCached = !c.localPath.isNullOrBlank() && java.io.File(c.localPath).exists()
            Box(
                modifier = Modifier
                    .widthIn(min = 180.dp, max = 264.dp)
                    .heightIn(min = 128.dp, max = 240.dp)
                    .padding(bottom = 3.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.bgTile)
                    .clickable { onOpen(msg) },
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), contentDescription = c.caption, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(if (c.mediaKind == MediaKind.VIDEO) Icons.Filled.Videocam else Icons.Filled.Image, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(40.dp))
                }
                if (c.mediaKind == MediaKind.VIDEO) {
                    Box(Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        Icon(if (isCached || c.downloadState != MediaDownloadState.DOWNLOADING) Icons.Filled.PlayArrow else Icons.Filled.Download, contentDescription = "Play", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                    if (c.seconds > 0) {
                        Text(
                            FormatUtils.formatDuration(c.seconds),
                            color = Color.White,
                            fontSize = 10.5.sp,
                            modifier = Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
                if (!isCached && c.downloadState == MediaDownloadState.DOWNLOADING) {
                    Box(Modifier.size(34.dp).align(Alignment.TopEnd).padding(6.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    }
                } else if (!isCached && c.downloadState == MediaDownloadState.FAILED) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clickable { onRequestDownload(msg) },
                    ) {
                        Text("Retry", color = Color.White, fontSize = 10.sp, modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp))
                    }
                } else if (isCached && c.mediaKind == MediaKind.PHOTO) {
                    // Subtle offline availability dot only for un-thumbnailed or quick visual clarity
                }
            }
        }
        MediaKind.VOICE, MediaKind.AUDIO -> {
            VoiceNotePlayer(
                msg = msg,
                media = c,
                senderPhotoB64 = senderPhotoB64,
                senderName = msg.sender ?: "Contact",
                onRequestDownload = onRequestDownload,
            )
        }
        MediaKind.DOCUMENT -> {
            val isCached = !c.localPath.isNullOrBlank() && java.io.File(c.localPath).exists()
            Row(
                modifier = Modifier
                    .widthIn(min = 190.dp, max = 264.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.bgPanel.copy(alpha = 0.25f))
                    .clickable { if (isCached) onOpen(msg) else onRequestDownload(msg) }
                    .padding(9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Icon(Icons.Filled.Description, contentDescription = null, tint = colors.accent, modifier = Modifier.size(28.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(c.fileName ?: c.caption.ifBlank { "Document" }, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = buildList {
                        if (c.pageCount != null && c.pageCount > 0) add("${c.pageCount} pages")
                        if (c.sizeBytes > 0) add(FormatUtils.formatBytes(c.sizeBytes))
                        if (isCached) add("Saved")
                    }.joinToString(" • ")
                    if (meta.isNotEmpty()) Text(meta, color = colors.textSecondary, fontSize = 11.sp)
                }
                if (c.downloadState == MediaDownloadState.DOWNLOADING) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(if (isCached) Icons.Filled.CheckCircle else Icons.Filled.Download, contentDescription = null, tint = if (isCached) colors.accent else colors.textSecondary, modifier = Modifier.size(18.dp))
                }
            }
        }
        MediaKind.STICKER -> {
            val bmp = rememberBase64Bitmap(msg.thumbnailB64)
            Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                if (bmp != null) Image(bmp.asImageBitmap(), contentDescription = "Sticker", modifier = Modifier.fillMaxSize())
                else Icon(Icons.Filled.EmojiEmotions, contentDescription = "Sticker", tint = colors.accent, modifier = Modifier.size(64.dp))
            }
        }
    }
}

@Composable
private fun PollContentBlock(c: MessageContent.Poll, onVote: (Int) -> Unit) {
    val colors = LocalWhatNextColors.current
    val maxVotes = c.options.maxOfOrNull { it.votes }?.coerceAtLeast(1) ?: 1
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(c.question, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(if (c.multiple) "Select one or more" else "Select one", color = colors.textSecondary, fontSize = 11.5.sp)
        c.options.forEachIndexed { idx, opt ->
            val selected = idx in c.myVotes
            Column(modifier = Modifier.fillMaxWidth().clickable { onVote(idx) }.padding(vertical = 2.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(
                            if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = null,
                            tint = if (selected) colors.accent else colors.textSecondary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(opt.label, color = colors.textPrimary, fontSize = 13.5.sp)
                    }
                    Text(opt.votes.toString(), color = colors.textSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(3.dp))
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(colors.bgPanel.copy(alpha = 0.5f))) {
                    Box(Modifier.fillMaxWidth((opt.votes.toFloat() / maxVotes.toFloat()).coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(if (selected) colors.accent else colors.textSecondary))
                }
            }
        }
    }
}

@Composable
private fun EventContentBlock(c: MessageContent.Event, onRsvp: (EventRsvp) -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(colors.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                Icon(if (c.scheduledCall) Icons.Filled.Videocam else Icons.Filled.Event, contentDescription = null, tint = colors.accent, modifier = Modifier.size(20.dp))
            }
            Column {
                Text(c.name, color = colors.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                if (c.startTime > 0L) Text(FormatUtils.formatDateDivider(c.startTime) + " • " + FormatUtils.formatClock(c.startTime), color = colors.accent, fontSize = 12.sp)
            }
        }
        if (c.description.isNotBlank()) Text(c.description, color = colors.textSecondary, fontSize = 12.5.sp)
        if (c.location.isNotBlank()) Text("📍 ${c.location}", color = colors.textSecondary, fontSize = 12.sp)
        Text("${c.going} going • ${c.maybe} maybe • ${c.notGoing} can't go", color = colors.textFaint, fontSize = 11.5.sp)
        if (!c.canceled) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 2.dp)) {
                EventRsvpPill("Going", c.myRsvp == EventRsvp.GOING) { onRsvp(EventRsvp.GOING) }
                EventRsvpPill("Maybe", c.myRsvp == EventRsvp.MAYBE) { onRsvp(EventRsvp.MAYBE) }
                EventRsvpPill("No", c.myRsvp == EventRsvp.NOT_GOING) { onRsvp(EventRsvp.NOT_GOING) }
            }
        } else {
            Text("Event canceled", color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EventRsvpPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) colors.accent else colors.bgPanel.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(label, color = if (selected) colors.onAccent else colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LocationContentBlock(c: MessageContent.Location, onOpen: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.bgPanel.copy(alpha = 0.4f)).clickable(onClick = onOpen)) {
        Box(Modifier.fillMaxWidth().height(92.dp).background(colors.chipActive), contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.LocationOn, contentDescription = null, tint = colors.danger, modifier = Modifier.size(38.dp))
        }
        Column(modifier = Modifier.padding(8.dp)) {
            Text(c.name.ifBlank { "Shared location" }, color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(String.format("%.4f, %.4f", c.latitude, c.longitude), color = colors.textSecondary, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun ContactContentBlock(c: MessageContent.Contact) {
    val colors = LocalWhatNextColors.current
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.bgPanel.copy(alpha = 0.4f)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        WhatNextAvatar(c.name, c.name.hashCode(), size = 38.dp)
        Column {
            Text(c.name, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(c.phone, color = colors.textSecondary, fontSize = 12.sp)
        }
    }
}

@Composable
private fun OrderContentBlock(c: MessageContent.Order, onOpen: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.bgPanel.copy(alpha = 0.42f)).clickable(onClick = onOpen).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.Filled.ShoppingBag, contentDescription = null, tint = colors.accent, modifier = Modifier.size(18.dp))
            Text("Order #${c.orderId}", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Text("${c.itemCount} items • ${FormatUtils.formatMoney(c.totalAmount1000, c.currency)}", color = colors.textSecondary, fontSize = 12.5.sp)
        Text("View order details →", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProductContentBlock(c: MessageContent.Product) {
    val colors = LocalWhatNextColors.current
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.bgPanel.copy(alpha = 0.4f)).padding(10.dp)) {
        Text(c.title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        if (c.description.isNotBlank()) Text(c.description, color = colors.textSecondary, fontSize = 12.sp, maxLines = 2)
        c.priceAmount1000?.let { Text(FormatUtils.formatMoney(it, c.currency), color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
    }
}

@Composable
private fun CarouselContentBlock(c: MessageContent.Carousel) {
    val colors = LocalWhatNextColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (c.body.isNotBlank()) Text(c.body, color = colors.textPrimary, fontSize = 14.sp)
        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (card in c.cards) {
                Column(
                    modifier = Modifier.width(168.dp).clip(RoundedCornerShape(10.dp)).background(colors.bgPanel.copy(alpha = 0.5f)).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(card.title, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(card.body, color = colors.textSecondary, fontSize = 11.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    card.buttons.firstOrNull()?.let { b ->
                        Text(b, color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun ButtonsContentBlock(body: String, c: MessageContent.Buttons, onClick: (InteractiveButton) -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (body.isNotBlank()) Text(body, color = colors.textPrimary, fontSize = 14.sp)
        if (c.footer.isNotBlank()) Text(c.footer, color = colors.textFaint, fontSize = 11.5.sp)
        HorizontalDivider(color = colors.border)
        c.buttons.forEach { btn ->
            Box(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onClick(btn) }.padding(vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(btn.text, color = colors.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ListContentBlock(body: String, c: MessageContent.ListMsg) {
    val colors = LocalWhatNextColors.current
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (body.isNotBlank()) Text(body, color = colors.textPrimary, fontSize = 14.sp)
        if (c.description.isNotBlank()) Text(c.description, color = colors.textSecondary, fontSize = 12.5.sp)
        Text("≡ ${c.buttonLabel}", color = colors.accent, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 4.dp))
    }
}
