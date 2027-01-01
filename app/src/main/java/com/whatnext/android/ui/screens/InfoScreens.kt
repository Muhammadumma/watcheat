package com.whatnext.android.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import java.security.MessageDigest

private enum class InfoSubpage {
    ROOT, MEDIA, STARRED, NOTIFICATIONS, DISAPPEARING, ENCRYPTION, CHAT_LOCK,
    GROUP_SETTINGS, GROUP_INVITE, ADD_PARTICIPANTS, GROUP_REQUESTS, GROUP_REPORTED,
    CHANNEL_ADMIN, CHANNEL_FOLLOWERS
}

@Composable
fun ChatInfoScreen(
    chat: Chat,
    state: AppState,
    onBack: () -> Unit,
    onStartCall: (Boolean) -> Unit,
    onToggleMute: () -> Unit,
    onToggleBlock: () -> Unit,
    onToggleLock: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSetDisappearing: (Int) -> Unit,
    onSetCustomDisplayName: (String?) -> Unit = {},
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit = {},
    onUpdateGroupPermissions: (GroupPermissions) -> Unit,
    onAddParticipants: (List<String>) -> Unit,
    onReviewJoinRequest: (String, Boolean) -> Unit,
    onResetInviteLink: () -> Unit,
    onUpdateChannelInfo: (String, String) -> Unit,
    onOpenBusinessCatalog: (String) -> Unit,
    onDeleteOrLeave: () -> Unit,
    onUnfollowChannel: (String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current

    var subpage by remember { mutableStateOf(InfoSubpage.ROOT) }
    var mediaTab by remember { mutableIntStateOf(0) } // 0=Media, 1=Docs, 2=Links
    var selectedProduct by remember { mutableStateOf<BusinessProduct?>(null) }
    var showEditDisplayName by remember { mutableStateOf(false) }

    val resolvedDisplay = remember(chat, state.settings.contactNameFormat) {
        if (chat.kind == ChatKind.DM && !chat.metaAi) ContactNameResolver.resolve(chat, state.settings.contactNameFormat)
        else ContactNameResolver.ResolvedDisplayName(chat.title, null, "")
    }

    BackHandler {
        if (showEditDisplayName) showEditDisplayName = false
        else if (subpage != InfoSubpage.ROOT) subpage = InfoSubpage.ROOT
        else onBack()
    }

    val messages = state.messagesByChat[chat.jid].orEmpty()
    val mediaMsgs = messages.filter { it.content is MessageContent.Media && (it.content.mediaKind == MediaKind.PHOTO || it.content.mediaKind == MediaKind.VIDEO) }
    val docMsgs = messages.filter { it.content is MessageContent.Media && it.content.mediaKind == MediaKind.DOCUMENT }
    val linkMsgs = messages.filter { it.linkPreview != null || it.body.contains("http://") || it.body.contains("https://") }
    val starredMsgs = messages.filter { it.starred }
    val bizProfile = state.businessProfiles[chat.jid]
    val catalog = state.businessCatalogs[chat.jid].orEmpty().filter { !it.hidden }
    val channel = state.channels.firstOrNull { it.jid == chat.jid }
    val members = state.groupMembers[chat.jid].orEmpty()
    val inviteLink = state.groupInviteLinks[chat.jid] ?: "https://chat.whatsapp.com/DemoInvite"
    val joinRequests = state.groupJoinRequests[chat.jid].orEmpty()
    val perms = state.groupPermissions[chat.jid] ?: GroupPermissions()

    val headerTitle = when (subpage) {
        InfoSubpage.ROOT -> when (chat.kind) {
            ChatKind.GROUP -> "Group info"
            ChatKind.CHANNEL -> "Channel info"
            else -> "Contact info"
        }
        InfoSubpage.MEDIA -> "Media, links, and docs"
        InfoSubpage.STARRED -> "Starred messages"
        InfoSubpage.NOTIFICATIONS -> "Notifications"
        InfoSubpage.DISAPPEARING -> "Disappearing messages"
        InfoSubpage.ENCRYPTION -> "Encryption"
        InfoSubpage.CHAT_LOCK -> "Chat lock"
        InfoSubpage.GROUP_SETTINGS -> "Group permissions"
        InfoSubpage.GROUP_INVITE -> "Invite via link"
        InfoSubpage.ADD_PARTICIPANTS -> "Add members"
        InfoSubpage.GROUP_REQUESTS -> "Pending participants"
        InfoSubpage.GROUP_REPORTED -> "Reported messages"
        InfoSubpage.CHANNEL_ADMIN -> "Channel settings"
        InfoSubpage.CHANNEL_FOLLOWERS -> "Followers"
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (subpage == InfoSubpage.ROOT) onBack() else subpage = InfoSubpage.ROOT }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }
            Text(headerTitle, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        HorizontalDivider(color = colors.border)

        when (subpage) {
            InfoSubpage.ROOT -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            WhatNextAvatar(
                                name = chat.title,
                                seed = chat.avatarSeed,
                                size = 98.dp,
                                photoB64 = chat.photoB64,
                                isGroup = chat.kind == ChatKind.GROUP,
                                isChannel = chat.kind == ChatKind.CHANNEL,
                                isMetaAi = chat.metaAi,
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(resolvedDisplay.primary, color = colors.textPrimary, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                                if (chat.verified) VerifiedBadge(size = 18.dp, isMetaAi = chat.metaAi)
                            }
                            resolvedDisplay.secondary?.let { sec ->
                                Text(sec, color = colors.textSecondary, fontSize = 13.5.sp)
                            }
                            chat.username?.let { Text("@$it", color = colors.accent, fontSize = 14.sp) }
                            val subtitle = when {
                                channel != null -> "Channel • ${FormatUtils.formatFollowers(channel.followers)} followers"
                                chat.kind == ChatKind.GROUP -> "Group • ${members.size.coerceAtLeast(1)} members"
                                else -> chat.jid.substringBefore('@').let { if (it.all(Char::isDigit)) "+$it" else chat.subtitle }
                            }
                            Text(subtitle, color = colors.textSecondary, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            if (chat.kind != ChatKind.CHANNEL && !chat.metaAi) {
                                Spacer(Modifier.height(18.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                    InfoActionTile(Icons.Filled.Call, "Audio") { onStartCall(false) }
                                    InfoActionTile(Icons.Filled.Videocam, "Video") { onStartCall(true) }
                                    InfoActionTile(Icons.Filled.Favorite, if (chat.favorite) "Favorited" else "Favorite", onToggleFavorite)
                                }
                            }
                        }
                        HorizontalDivider(color = colors.border, thickness = 6.dp)
                    }

                    val aboutText = channel?.description?.ifBlank { null } ?: chat.about
                    if (!aboutText.isNullOrBlank()) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                                Text(if (chat.kind == ChatKind.CHANNEL) "Description" else "About", color = colors.textSecondary, fontSize = 12.5.sp)
                                Spacer(Modifier.height(4.dp))
                                Text(aboutText, color = colors.textPrimary, fontSize = 15.sp)
                            }
                            HorizontalDivider(color = colors.border, thickness = 6.dp)
                        }
                    }

                    if (bizProfile != null) {
                        item {
                            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Business account", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                if (bizProfile.description.isNotBlank()) Text(bizProfile.description, color = colors.textPrimary, fontSize = 14.sp)
                                bizProfile.address?.let { Text("📍 $it", color = colors.textSecondary, fontSize = 13.sp) }
                                bizProfile.email?.let { Text("✉ $it", color = colors.textSecondary, fontSize = 13.sp) }
                                bizProfile.websites.forEach { url ->
                                    Text(url, color = colors.accent, fontSize = 13.sp, modifier = Modifier.clickable { runCatching { uriHandler.openUri(url) } })
                                }
                                if (catalog.isNotEmpty()) {
                                    OutlinedButton(onClick = { onOpenBusinessCatalog(chat.jid) }, shape = RoundedCornerShape(18.dp)) {
                                        Icon(Icons.Filled.Storefront, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("View catalog (${catalog.size})")
                                    }
                                }
                            }
                            HorizontalDivider(color = colors.border, thickness = 6.dp)
                        }
                    }

                    item {
                        if (chat.kind == ChatKind.DM && !chat.metaAi) {
                            InfoRow(
                                Icons.Filled.DriveFileRenameOutline,
                                "Display name",
                                "${resolvedDisplay.primary} • ${resolvedDisplay.sourceLabel}",
                            ) { showEditDisplayName = true }
                        }
                        InfoRow(Icons.Filled.PermMedia, "Media, links, and docs", "${mediaMsgs.size + docMsgs.size + linkMsgs.size}") { subpage = InfoSubpage.MEDIA }
                        InfoRow(Icons.Filled.Star, "Starred messages", "${starredMsgs.size}") { subpage = InfoSubpage.STARRED }
                        InfoRow(Icons.Filled.Notifications, "Notifications", if (chat.muted) "Muted" else "On") { subpage = InfoSubpage.NOTIFICATIONS }
                        if (chat.kind != ChatKind.CHANNEL) {
                            InfoRow(Icons.Filled.Timer, "Disappearing messages", DisappearingTimer.fromSecs(chat.disappearingSecs).label) { subpage = InfoSubpage.DISAPPEARING }
                            InfoRow(Icons.Filled.Lock, "Encryption", "Messages and calls are end-to-end encrypted. Tap to verify.") { subpage = InfoSubpage.ENCRYPTION }
                            InfoRow(Icons.Filled.EnhancedEncryption, "Chat lock", if (chat.locked) "On" else "Off") { subpage = InfoSubpage.CHAT_LOCK }
                        }
                        HorizontalDivider(color = colors.border, thickness = 6.dp)
                    }

                    if (channel != null && channel.role in listOf(ChannelRole.ADMIN, ChannelRole.OWNER)) {
                        item {
                            InfoRow(Icons.Filled.AdminPanelSettings, "Channel settings", "Edit name, description, reactions") { subpage = InfoSubpage.CHANNEL_ADMIN }
                            InfoRow(Icons.Filled.People, "Followers", "${FormatUtils.formatFollowers(channel.followers)} followers") { subpage = InfoSubpage.CHANNEL_FOLLOWERS }
                            HorizontalDivider(color = colors.border, thickness = 6.dp)
                        }
                    }

                    if (chat.kind == ChatKind.GROUP) {
                        item {
                            InfoRow(Icons.Filled.Settings, "Group permissions", "Messages, approvals, edits") { subpage = InfoSubpage.GROUP_SETTINGS }
                            InfoRow(Icons.Filled.Link, "Invite via link", inviteLink) { subpage = InfoSubpage.GROUP_INVITE }
                            InfoRow(Icons.Filled.PersonAdd, "Add members", "Pick from contacts") { subpage = InfoSubpage.ADD_PARTICIPANTS }
                            InfoRow(Icons.Filled.PendingActions, "Pending participants", "${joinRequests.size} request(s)") { subpage = InfoSubpage.GROUP_REQUESTS }
                            InfoRow(Icons.Filled.Report, "Reported messages", "Review flagged messages") { subpage = InfoSubpage.GROUP_REPORTED }
                            HorizontalDivider(color = colors.border, thickness = 6.dp)
                            Text("${members.size} participants", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                        }
                        items(members, key = { it.jid }) { m ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                WhatNextAvatar(m.name, m.jid.hashCode(), size = 40.dp)
                                Column(Modifier.weight(1f)) {
                                    Text(m.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    m.label?.let { Text(it, color = colors.textSecondary, fontSize = 12.sp) }
                                }
                                if (m.isAdmin) {
                                    Text("Admin", color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(colors.chipActive).padding(horizontal = 7.dp, vertical = 3.dp))
                                }
                            }
                        }
                        item { HorizontalDivider(color = colors.border, thickness = 6.dp, modifier = Modifier.padding(top = 6.dp)) }
                    }

                    item {
                        when (chat.kind) {
                            ChatKind.CHANNEL -> {
                                if (channel?.role != ChannelRole.OWNER) {
                                    SheetActionRow(Icons.Filled.ExitToApp, "Unfollow channel", danger = true) { onUnfollowChannel(chat.jid); onBack() }
                                }
                            }
                            ChatKind.GROUP -> {
                                SheetActionRow(Icons.Filled.ExitToApp, "Exit group", danger = true) { onDeleteOrLeave(); onBack() }
                            }
                            else -> {
                                SheetActionRow(Icons.Filled.Block, if (chat.blocked) "Unblock ${chat.title}" else "Block ${chat.title}", danger = true, onClick = onToggleBlock)
                                SheetActionRow(Icons.Filled.ThumbDown, "Report ${chat.title}", danger = true) { onShowToast("Report sent") }
                            }
                        }
                    }
                }
            }

            InfoSubpage.MEDIA -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = mediaTab, containerColor = colors.bgPanel, contentColor = colors.accent) {
                        Tab(selected = mediaTab == 0, onClick = { mediaTab = 0 }, text = { Text("Media (${mediaMsgs.size})") })
                        Tab(selected = mediaTab == 1, onClick = { mediaTab = 1 }, text = { Text("Docs (${docMsgs.size})") })
                        Tab(selected = mediaTab == 2, onClick = { mediaTab = 2 }, text = { Text("Links (${linkMsgs.size})") })
                    }
                    when (mediaTab) {
                        0 -> {
                            if (mediaMsgs.isEmpty()) EmptyPlaceholder(Icons.Filled.Image, "No media yet")
                            else LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                items(mediaMsgs, key = { it.id }) { m ->
                                    val c = m.content as MessageContent.Media
                                    val bmp = rememberAssetBitmap(c.assetName) ?: rememberBase64Bitmap(m.thumbnailB64)
                                    Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(4.dp)).background(colors.bgTile), contentAlignment = Alignment.Center) {
                                        if (bmp != null) Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                        else Icon(Icons.Filled.Image, null, tint = colors.textSecondary)
                                        if (c.mediaKind == MediaKind.VIDEO) {
                                            Box(Modifier.size(30.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                                                Icon(Icons.Filled.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                            }
                                            if (c.seconds > 0) Text(FormatUtils.formatDuration(c.seconds), color = Color.White, fontSize = 10.sp, modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp))
                                        }
                                    }
                                }
                            }
                        }
                        1 -> {
                            if (docMsgs.isEmpty()) EmptyPlaceholder(Icons.Filled.Description, "No documents yet")
                            else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(docMsgs, key = { it.id }) { m ->
                                    val c = m.content as MessageContent.Media
                                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.bgTile).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Icon(Icons.Filled.Description, null, tint = colors.accent, modifier = Modifier.size(28.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(c.fileName ?: "Document", color = colors.textPrimary, fontWeight = FontWeight.Medium)
                                            Text(FormatUtils.formatBytes(c.sizeBytes), color = colors.textSecondary, fontSize = 12.sp)
                                        }
                                    }
                                }
                            }
                        }
                        else -> {
                            if (linkMsgs.isEmpty()) EmptyPlaceholder(Icons.Filled.Link, "No links yet")
                            else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(linkMsgs, key = { it.id }) { m ->
                                    val url = m.linkPreview?.url ?: m.body
                                    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.bgTile).clickable { runCatching { uriHandler.openUri(url) } }.padding(12.dp)) {
                                        Text(m.linkPreview?.title ?: url, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(url, color = colors.accent, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            InfoSubpage.STARRED -> {
                if (starredMsgs.isEmpty()) EmptyPlaceholder(Icons.Filled.Star, "No starred messages", "Long-press a message to star it.")
                else LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(starredMsgs, key = { it.id }) { m ->
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(12.dp)) {
                            Text(if (m.fromMe) "You" else m.sender ?: chat.title, color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            Text(m.body, color = colors.textPrimary, fontSize = 14.5.sp)
                            Text(FormatUtils.formatDateDivider(m.timestamp) + " " + FormatUtils.formatClock(m.timestamp), color = colors.textFaint, fontSize = 11.sp)
                        }
                    }
                }
            }

            InfoSubpage.NOTIFICATIONS -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Mute notifications", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        WhatNextSwitch(chat.muted) { onToggleMute() }
                    }
                    Text("Mute duration", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    listOf("8 hours", "1 week", "Always").forEach { d ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { if (!chat.muted) onToggleMute(); onShowToast("Muted for $d") }.padding(vertical = 10.dp)) {
                            Text(d, color = colors.textPrimary, fontSize = 15.sp)
                        }
                    }
                }
            }

            InfoSubpage.DISAPPEARING -> {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.Timer, null, tint = colors.accent, modifier = Modifier.size(48.dp).align(Alignment.CenterHorizontally))
                    Text("Make messages in this chat disappear", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                    Text("For more privacy and storage, new messages will disappear for everyone after the selected duration.", color = colors.textSecondary, fontSize = 13.5.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(6.dp))
                    DisappearingTimer.entries.forEach { t ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { onSetDisappearing(t.secs) }.padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = chat.disappearingSecs == t.secs, onClick = { onSetDisappearing(t.secs) }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(t.label, color = colors.textPrimary, fontSize = 15.5.sp)
                        }
                    }
                }
            }

            InfoSubpage.ENCRYPTION -> {
                val code60 = remember(chat.jid) { generateSecurityDigits(chat.jid) }
                Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Box(Modifier.size(72.dp).clip(CircleShape).background(colors.chipActive), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Lock, null, tint = colors.accent, modifier = Modifier.size(34.dp))
                    }
                    Text("Verify security code", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    DeterministicPatternQr(seed = chat.jid, modifier = Modifier.size(168.dp))
                    Text(
                        code60.chunked(5).chunked(4).joinToString("\n") { it.joinToString("  ") },
                        color = colors.textPrimary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 16.sp,
                        textAlign = TextAlign.Center,
                        lineHeight = 26.sp,
                    )
                    Text("Compare these 60 digits with ${chat.title}'s device to verify end-to-end encryption.", color = colors.textSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
                }
            }

            InfoSubpage.CHAT_LOCK -> {
                Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Icon(Icons.Filled.EnhancedEncryption, null, tint = colors.accent, modifier = Modifier.size(56.dp))
                    Text("Keep this chat locked and hidden", color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Text("Locked chats move to a separate folder gated by your local lock code.", color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Lock this chat", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                        WhatNextSwitch(chat.locked) { onToggleLock() }
                    }
                }
            }

            InfoSubpage.GROUP_SETTINGS -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupPermRow("Edit group settings", "Only admins can edit name, icon & description", perms.editInfoLocked) { onUpdateGroupPermissions(perms.copy(editInfoLocked = it)) }
                    GroupPermRow("Send messages", "Only admins can send messages (Announce mode)", perms.announceOnly) { onUpdateGroupPermissions(perms.copy(announceOnly = it)) }
                    GroupPermRow("Approve new members", "Admins must approve anyone joining", perms.approvalRequired) { onUpdateGroupPermissions(perms.copy(approvalRequired = it)) }
                    GroupPermRow("Add other members", "Restrict adding members to admins", perms.memberAddAdminsOnly) { onUpdateGroupPermissions(perms.copy(memberAddAdminsOnly = it)) }
                    GroupPermRow("Share invite link", "Only admins can copy/share link", perms.memberLinkAdminsOnly) { onUpdateGroupPermissions(perms.copy(memberLinkAdminsOnly = it)) }
                    GroupPermRow("Limit chat sharing", "Block exporting/auto-saving media", perms.limitSharing) { onUpdateGroupPermissions(perms.copy(limitSharing = it)) }
                    GroupPermRow("Allow admin reports", "Members can report messages to admins", perms.allowAdminReports) { onUpdateGroupPermissions(perms.copy(allowAdminReports = it)) }
                }
            }

            InfoSubpage.GROUP_INVITE -> {
                Column(modifier = Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    DeterministicPatternQr(seed = inviteLink, modifier = Modifier.size(180.dp))
                    Text(inviteLink, color = colors.accent, fontSize = 13.5.sp, textAlign = TextAlign.Center)
                    Button(
                        onClick = { clipboard.setText(AnnotatedString(inviteLink)); onShowToast("Invite link copied") },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Icon(Icons.Filled.ContentCopy, null); Spacer(Modifier.width(8.dp)); Text("Copy link") }
                    OutlinedButton(onClick = onResetInviteLink, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Filled.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Reset link", color = colors.danger)
                    }
                }
            }

            InfoSubpage.ADD_PARTICIPANTS -> {
                val existingJids = members.map { it.jid }.toSet()
                val candidates = state.chats.filter { it.kind == ChatKind.DM && !it.metaAi && it.jid !in existingJids }
                var selected by remember { mutableStateOf(setOf<String>()) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(candidates, key = { it.jid }) { c ->
                            val isSel = c.jid in selected
                            Row(modifier = Modifier.fillMaxWidth().clickable { selected = if (isSel) selected - c.jid else selected + c.jid }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    WhatNextAvatar(c.title, c.avatarSeed, size = 40.dp)
                                    Text(c.title, color = colors.textPrimary, fontSize = 15.sp)
                                }
                                Checkbox(checked = isSel, onCheckedChange = { selected = if (isSel) selected - c.jid else selected + c.jid }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                            }
                        }
                    }
                    Button(
                        onClick = { onAddParticipants(selected.toList()); subpage = InfoSubpage.ROOT },
                        enabled = selected.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Add (${selected.size})") }
                }
            }

            InfoSubpage.GROUP_REQUESTS -> {
                if (joinRequests.isEmpty()) EmptyPlaceholder(Icons.Filled.CheckCircle, "No pending requests", "All join requests have been reviewed.")
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(joinRequests, key = { it.first }) { (jid, name) ->
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                WhatNextAvatar(name, jid.hashCode(), size = 38.dp)
                                Text(name, color = colors.textPrimary, fontWeight = FontWeight.Medium)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                IconButton(onClick = { onReviewJoinRequest(jid, false) }) { Icon(Icons.Filled.Close, null, tint = colors.danger) }
                                IconButton(onClick = { onReviewJoinRequest(jid, true) }) { Icon(Icons.Filled.Check, null, tint = colors.accent) }
                            }
                        }
                    }
                }
            }

            InfoSubpage.GROUP_REPORTED -> {
                EmptyPlaceholder(Icons.Filled.VerifiedUser, "No reported messages", "Messages reported by group members will appear here for admins to review.")
            }

            InfoSubpage.CHANNEL_ADMIN -> {
                var cname by remember { mutableStateOf(channel?.name ?: chat.title) }
                var cdesc by remember { mutableStateOf(channel?.description.orEmpty()) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(cname, { cname = it }, label = { Text("Channel name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(cdesc, { cdesc = it }, label = { Text("Description") }, minLines = 3, modifier = Modifier.fillMaxWidth())
                    Button(
                        onClick = { onUpdateChannelInfo(cname, cdesc); subpage = InfoSubpage.ROOT },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Save channel info") }
                }
            }

            InfoSubpage.CHANNEL_FOLLOWERS -> {
                val sample = channel?.followerSample.orEmpty()
                if (sample.isEmpty()) EmptyPlaceholder(Icons.Filled.People, "${FormatUtils.formatFollowers(channel?.followers ?: 0L)} followers")
                else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(sample) { name ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            WhatNextAvatar(name, name.hashCode(), size = 40.dp)
                            Text(name, color = colors.textPrimary, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }

    selectedProduct?.let { p ->
        AlertDialog(
            onDismissRequest = { selectedProduct = null },
            containerColor = colors.popup,
            title = { Text(p.name, color = colors.textPrimary) },
            text = { Text(p.description, color = colors.textSecondary) },
            confirmButton = { TextButton(onClick = { selectedProduct = null }) { Text("Close", color = colors.accent) } },
        )
    }

    if (showEditDisplayName) {
        var customNameInput by remember(chat.customDisplayName) { mutableStateOf(chat.customDisplayName.orEmpty()) }
        AlertDialog(
            onDismissRequest = { showEditDisplayName = false },
            containerColor = colors.popup,
            title = { Text("Display name", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = customNameInput,
                        onValueChange = { customNameInput = it },
                        label = { Text("Custom name in P Life") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val savedSrc = chat.savedContactName ?: chat.deviceContactName
                    if (!savedSrc.isNullOrBlank()) {
                        Text("Saved contact: $savedSrc", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    if (!chat.pushName.isNullOrBlank()) {
                        Text("WhatsApp profile: ~${chat.pushName}", color = colors.textSecondary, fontSize = 12.sp)
                    }
                    Text("Phone: ${ContactNameResolver.formatPhone(chat)}", color = colors.textSecondary, fontSize = 12.sp)
                    HorizontalDivider(color = colors.border)
                    Text("Global naming preference", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    ContactNameFormat.entries.forEach { fmt ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onUpdateSettings { it.copy(contactNameFormat = fmt) }
                            }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            RadioButton(selected = state.settings.contactNameFormat == fmt, onClick = {
                                onUpdateSettings { it.copy(contactNameFormat = fmt) }
                            })
                            Text(fmt.label, color = colors.textPrimary, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSetCustomDisplayName(customNameInput.trim().ifBlank { null })
                    showEditDisplayName = false
                }) { Text("Save", color = colors.accent) }
            },
            dismissButton = {
                Row {
                    if (!chat.customDisplayName.isNullOrBlank()) {
                        TextButton(onClick = {
                            onSetCustomDisplayName(null)
                            showEditDisplayName = false
                        }) { Text("Reset", color = colors.danger) }
                    }
                    TextButton(onClick = { showEditDisplayName = false }) { Text("Cancel") }
                }
            },
        )
    }
}

@Composable
private fun GroupPermRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = colors.textSecondary, fontSize = 12.5.sp)
        }
        WhatNextSwitch(checked, onChange)
    }
}

@Composable
private fun InfoActionTile(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(modifier = Modifier.width(86.dp).clip(RoundedCornerShape(14.dp)).background(colors.bgTile).clickable(onClick = onClick).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = label, tint = colors.accent, modifier = Modifier.size(22.dp))
        Text(label, color = colors.textPrimary, fontSize = 12.sp)
    }
}

@Composable
private fun InfoRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 15.5.sp)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.textSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronRight, null, tint = colors.textFaint, modifier = Modifier.size(18.dp))
    }
}

@Composable
fun DeterministicPatternQr(seed: String, modifier: Modifier = Modifier) {
    val digest = remember(seed) {
        MessageDigest.getInstance("SHA-256").digest(seed.encodeToByteArray())
    }
    Box(modifier = modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(12.dp)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val n = 21
            val cell = size.minDimension / n
            for (y in 0 until n) {
                for (x in 0 until n) {
                    val inFinder = (x < 7 && y < 7) || (x >= n - 7 && y < 7) || (x < 7 && y >= n - 7)
                    val dark = if (inFinder) {
                        val lx = if (x >= n - 7) x - (n - 7) else x
                        val ly = if (y >= n - 7) y - (n - 7) else y
                        lx == 0 || lx == 6 || ly == 0 || ly == 6 || (lx in 2..4 && ly in 2..4)
                    } else {
                        val b = digest[((x * 31 + y * 17) and 0x7FFFFFFF) % digest.size].toInt() and 0xFF
                        ((b shr ((x + y) % 8)) and 1) == 1
                    }
                    if (dark) {
                        drawRect(Color(0xFF193234), Offset(x * cell, y * cell), Size(cell + 0.5f, cell + 0.5f))
                    }
                }
            }
        }
    }
}

private fun generateSecurityDigits(jid: String): String {
    val h1 = MessageDigest.getInstance("SHA-256").digest("WN:$jid:1".encodeToByteArray())
    val h2 = MessageDigest.getInstance("SHA-256").digest("WN:$jid:2".encodeToByteArray())
    val bytes = h1 + h2
    return buildString(60) {
        for (i in 0 until 60) append(((bytes[i % bytes.size].toInt() and 0xFF) % 10))
    }
}
