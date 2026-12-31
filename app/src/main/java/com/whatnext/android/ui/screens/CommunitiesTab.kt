package com.whatnext.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.AppState
import com.whatnext.android.model.Community
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.theme.LocalWhatNextColors

@Composable
fun CommunitiesTab(
    state: AppState,
    onOpenGroup: (String) -> Unit,
    onCreateCommunity: (String, String) -> Unit,
    onAddSubgroup: (String, String) -> Unit = { _, _ -> },
    onLeaveCommunity: (String) -> Unit = {},
    onJoinViaLink: (String) -> Unit = {},
    onShowToast: (String) -> Unit = {},
) {
    val colors = LocalWhatNextColors.current
    val clipboard = LocalClipboardManager.current
    var showCreate by remember { mutableStateOf(false) }
    var showJoinLink by remember { mutableStateOf(false) }
    var selectedCommunityJid by remember { mutableStateOf<String?>(null) }

    val selectedCommunity = selectedCommunityJid?.let { jid -> state.communities.firstOrNull { it.jid == jid } }

    if (selectedCommunity != null) {
        CommunityHomeScreen(
            community = selectedCommunity,
            onBack = { selectedCommunityJid = null },
            onOpenGroup = onOpenGroup,
            onAddSubgroup = { name -> onAddSubgroup(selectedCommunity.jid, name) },
            onCopyInviteLink = {
                clipboard.setText(AnnotatedString("https://chat.whatsapp.com/COM-${selectedCommunity.jid.take(8)}"))
                onShowToast("Invite link copied")
            },
            onLeaveCommunity = {
                onLeaveCommunity(selectedCommunity.jid)
                selectedCommunityJid = null
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Communities", color = colors.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { showJoinLink = true }) {
                    Icon(Icons.Filled.Link, contentDescription = "Join via link", tint = colors.textPrimary)
                }
                IconButton(onClick = { showCreate = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "New community", tint = colors.textPrimary)
                }
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 100.dp)) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showCreate = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(colors.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.GroupAdd, contentDescription = null, tint = colors.accent, modifier = Modifier.size(26.dp))
                    }
                    Text("New community", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = colors.border, thickness = 6.dp)
            }

            if (state.communities.isEmpty()) {
                item {
                    EmptyPlaceholder(
                        Icons.Filled.Groups,
                        "Stay connected with a community",
                        "Bring members together in topic-based groups and send admin announcements.",
                    )
                }
            } else {
                items(state.communities, key = { it.jid }) { com ->
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedCommunityJid = com.jid }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp)).background(colors.bgTileAlt), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Groups, null, tint = colors.accent, modifier = Modifier.size(26.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(com.name, color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                                Text("${com.participantCount} members", color = colors.textSecondary, fontSize = 12.5.sp)
                            }
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = colors.textFaint)
                        }
                        com.subgroups.forEach { sg ->
                            Row(
                                modifier = Modifier.fillMaxWidth().clickable { onOpenGroup(sg.jid) }.padding(horizontal = 20.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                WhatNextAvatar(sg.subject, sg.jid.hashCode(), size = 38.dp, isGroup = !sg.isDefault, isChannel = sg.isDefault)
                                Column(Modifier.weight(1f)) {
                                    Text(sg.subject, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                    sg.participantCount?.let { Text("$it members", color = colors.textSecondary, fontSize = 12.sp) }
                                }
                                if (sg.unread > 0) {
                                    Box(Modifier.clip(RoundedCornerShape(10.dp)).background(colors.badgeBg).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                        Text(sg.unread.toString(), color = colors.badgeText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedCommunityJid = com.jid }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                            Text("View all", color = colors.textSecondary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        }
                        HorizontalDivider(color = colors.border, thickness = 6.dp, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var desc by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCreate = false },
            containerColor = colors.popup,
            title = { Text("New community", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("Community name") }, singleLine = true)
                    OutlinedTextField(desc, { desc = it }, label = { Text("Description") })
                }
            },
            confirmButton = {
                TextButton(onClick = { if (name.isNotBlank()) onCreateCommunity(name, desc); showCreate = false }) {
                    Text("Create", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } },
        )
    }

    if (showJoinLink) {
        var link by remember { mutableStateOf("https://chat.whatsapp.com/") }
        AlertDialog(
            onDismissRequest = { showJoinLink = false },
            containerColor = colors.popup,
            title = { Text("Join community via link", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paste a community invite link to preview and join.", color = colors.textSecondary, fontSize = 13.sp)
                    OutlinedTextField(link, { link = it }, label = { Text("Invite link") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = { if (link.isNotBlank()) onJoinViaLink(link); showJoinLink = false }) {
                    Text("Join", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { showJoinLink = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CommunityHomeScreen(
    community: Community,
    onBack: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onAddSubgroup: (String) -> Unit,
    onCopyInviteLink: () -> Unit,
    onLeaveCommunity: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var showMenu by remember { mutableStateOf(false) }
    var showAddGroup by remember { mutableStateOf(false) }
    var expandDesc by remember { mutableStateOf(false) }

    val announcements = community.subgroups.filter { it.isDefault }
    val otherGroups = community.subgroups.filterNot { it.isDefault }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary)
            }
            Text(
                community.name,
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Box {
                IconButton(onClick = { showMenu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "More", tint = colors.textPrimary)
                }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }, containerColor = colors.popup) {
                    DropdownMenuItem(text = { Text("Add group", color = colors.textPrimary) }, onClick = { showMenu = false; showAddGroup = true })
                    DropdownMenuItem(text = { Text("Copy invite link", color = colors.textPrimary) }, onClick = { showMenu = false; onCopyInviteLink() })
                    DropdownMenuItem(text = { Text("Exit community", color = colors.danger) }, onClick = { showMenu = false; onLeaveCommunity() })
                }
            }
        }

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 80.dp)) {
            item {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(colors.bgTileAlt), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Groups, contentDescription = null, tint = colors.accent, modifier = Modifier.size(40.dp))
                    }
                    Text(community.name, color = colors.textPrimary, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    Text("Community • ${community.participantCount} members • ${community.subgroups.size} groups", color = colors.textSecondary, fontSize = 13.sp)
                    if (community.description.isNotBlank()) {
                        Text(
                            community.description,
                            color = colors.textSecondary,
                            fontSize = 13.5.sp,
                            maxLines = if (expandDesc) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.clickable { expandDesc = !expandDesc }.padding(top = 4.dp),
                        )
                    }
                }
                HorizontalDivider(color = colors.border, thickness = 6.dp)
            }

            if (announcements.isNotEmpty()) {
                items(announcements, key = { it.jid }) { sg ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { onOpenGroup(sg.jid) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(colors.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Campaign, contentDescription = null, tint = colors.accent, modifier = Modifier.size(24.dp))
                        }
                        Column(Modifier.weight(1f)) {
                            Text(sg.subject, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                            Text("Admin updates for all members", color = colors.textSecondary, fontSize = 12.5.sp)
                        }
                        if (sg.unread > 0) {
                            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(colors.badgeBg).padding(horizontal = 7.dp, vertical = 2.dp)) {
                                Text(sg.unread.toString(), color = colors.badgeText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                item { HorizontalDivider(color = colors.border, thickness = 6.dp) }
            }

            item {
                Text(
                    "Groups you're in",
                    color = colors.textSecondary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }

            items(otherGroups, key = { it.jid }) { sg ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onOpenGroup(sg.jid) }.padding(horizontal = 16.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    WhatNextAvatar(sg.subject, sg.jid.hashCode(), size = 42.dp, isGroup = true)
                    Column(Modifier.weight(1f)) {
                        Text(sg.subject, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        sg.participantCount?.let { Text("$it members", color = colors.textSecondary, fontSize = 12.sp) }
                    }
                    if (sg.unread > 0) {
                        Box(Modifier.clip(RoundedCornerShape(10.dp)).background(colors.badgeBg).padding(horizontal = 7.dp, vertical = 2.dp)) {
                            Text(sg.unread.toString(), color = colors.badgeText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { showAddGroup = true }.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Box(Modifier.size(42.dp).clip(RoundedCornerShape(21.dp)).background(colors.accent.copy(alpha = 0.2f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, contentDescription = null, tint = colors.accent)
                    }
                    Text("Add group", color = colors.accent, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                }
                HorizontalDivider(color = colors.border, thickness = 6.dp)
                Row(
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onLeaveCommunity).padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(Icons.Filled.ExitToApp, contentDescription = null, tint = colors.danger)
                    Text("Exit community", color = colors.danger, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }

    if (showAddGroup) {
        var subject by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddGroup = false },
            containerColor = colors.popup,
            title = { Text("Add group to community", color = colors.textPrimary) },
            text = {
                OutlinedTextField(subject, { subject = it }, label = { Text("Group name") }, singleLine = true)
            },
            confirmButton = {
                TextButton(onClick = { if (subject.isNotBlank()) onAddSubgroup(subject); showAddGroup = false }) {
                    Text("Add", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { showAddGroup = false }) { Text("Cancel") } },
        )
    }
}
