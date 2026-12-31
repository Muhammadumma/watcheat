package com.whatnext.android.ui.screens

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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.Countries
import com.whatnext.android.util.Country
import com.whatnext.android.util.FormatUtils

enum class NewChatSubpage {
    PICKER, CONTACT_FORM, GROUP_PARTICIPANTS, GROUP_INFO, BROADCAST_LISTS, BROADCAST_NEW, STARRED_ALL
}

@Composable
fun NewChatFlowScreen(
    state: AppState,
    initialPage: NewChatSubpage = NewChatSubpage.PICKER,
    onBack: () -> Unit,
    onOpenDirect: (String, String) -> Unit,
    onCreateGroup: (String, List<String>) -> Unit,
    onCreateBroadcast: (String, List<String>) -> Unit,
    onDeleteBroadcast: (String) -> Unit,
    onOpenChat: (String) -> Unit,
    onOpenCommunities: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var page by remember { mutableStateOf(initialPage) }
    var search by remember { mutableStateOf("") }
    var groupMembers by remember { mutableStateOf(setOf<String>()) }
    var bcMembers by remember { mutableStateOf(setOf<String>()) }
    var selectedCountry by remember { mutableStateOf(Countries.byIso("ID")) }
    var showCountryPicker by remember { mutableStateOf(false) }

    val contacts = remember(state.chats, state.savedContacts) {
        val dmChats = state.chats.filter { it.kind == ChatKind.DM && !it.metaAi }
        val knownJids = dmChats.map { it.jid }.toSet()
        val extraSaved = state.savedContacts
            .filter { (jid, _) -> jid !in knownJids && !com.whatnext.android.util.FormatUtils.isMetaAiJid(jid) }
            .map { (jid, name) ->
                Chat(
                    jid = jid,
                    title = name,
                    kind = ChatKind.DM,
                    subtitle = "+${jid.substringBefore('@')}",
                    avatarSeed = com.whatnext.android.util.FormatUtils.avatarSeedForJid(jid),
                )
            }
        (dmChats + extraSaved).sortedBy { it.title.lowercase() }
    }
    val filteredContacts = remember(contacts, search) {
        if (search.isBlank()) contacts else contacts.filter { it.title.contains(search, true) || it.jid.contains(search, true) }
    }

    fun stepBack() {
        page = when (page) {
            NewChatSubpage.PICKER -> { onBack(); return }
            NewChatSubpage.GROUP_INFO -> NewChatSubpage.GROUP_PARTICIPANTS
            NewChatSubpage.BROADCAST_NEW -> NewChatSubpage.BROADCAST_LISTS
            else -> if (initialPage == page) { onBack(); return } else NewChatSubpage.PICKER
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = ::stepBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.textPrimary) }
            Column(Modifier.weight(1f)) {
                Text(
                    when (page) {
                        NewChatSubpage.PICKER -> "Select contact"
                        NewChatSubpage.CONTACT_FORM -> "New contact"
                        NewChatSubpage.GROUP_PARTICIPANTS -> "New group"
                        NewChatSubpage.GROUP_INFO -> "New group"
                        NewChatSubpage.BROADCAST_LISTS -> "Broadcast lists"
                        NewChatSubpage.BROADCAST_NEW -> "New broadcast"
                        NewChatSubpage.STARRED_ALL -> "Starred messages"
                    },
                    color = colors.textPrimary,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (page == NewChatSubpage.PICKER) Text("${contacts.size} contacts", color = colors.textSecondary, fontSize = 12.sp)
                if (page == NewChatSubpage.GROUP_PARTICIPANTS) Text("${groupMembers.size} selected", color = colors.textSecondary, fontSize = 12.sp)
            }
        }
        HorizontalDivider(color = colors.border)

        when (page) {
            NewChatSubpage.PICKER -> {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    item {
                        OutlinedTextField(search, { search = it }, placeholder = { Text("Search name or number…") }, leadingIcon = { Icon(Icons.Filled.Search, null) }, singleLine = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().padding(14.dp))
                        NewActionRow(Icons.Filled.GroupAdd, "New group") { page = NewChatSubpage.GROUP_PARTICIPANTS }
                        NewActionRow(Icons.Filled.PersonAdd, "New contact") { page = NewChatSubpage.CONTACT_FORM }
                        NewActionRow(Icons.Filled.Groups, "New community") { onOpenCommunities() }
                        NewActionRow(Icons.Filled.Campaign, "Broadcast lists") { page = NewChatSubpage.BROADCAST_LISTS }
                        NewActionRow(Icons.Filled.Star, "Starred messages") { page = NewChatSubpage.STARRED_ALL }
                        val typedDigits = com.whatnext.android.util.FormatUtils.phoneDigits(search)
                        if (typedDigits != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.chipActive)
                                    .clickable { onOpenDirect("+$typedDigits", typedDigits) }
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Box(
                                    Modifier.size(44.dp).clip(CircleShape).background(colors.accent),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, tint = colors.onAccent)
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("Message +$typedDigits on WhatsApp", color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                    Text("Start a real WhatsApp chat with this number", color = colors.textSecondary, fontSize = 12.5.sp)
                                }
                            }
                        }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        Text("Contacts on P Life", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
                        // Self chat (Message yourself)
                        Row(modifier = Modifier.fillMaxWidth().clickable {
                            val ownJid = state.ownProfile.jid.ifBlank { "me@s.whatsapp.net" }
                            onOpenDirect("${state.ownProfile.name} (You)", ownJid)
                        }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            WhatNextAvatar(state.ownProfile.name, 0, size = 44.dp, isOwn = true)
                            Column {
                                Text("${state.ownProfile.name} (You)", color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("Message yourself", color = colors.textSecondary, fontSize = 13.sp)
                            }
                        }
                    }
                    items(filteredContacts, key = { it.jid }) { c ->
                        ChatRowItem(c, onClick = { onOpenDirect(c.title, c.jid) })
                    }
                }
            }

            NewChatSubpage.CONTACT_FORM -> {
                var first by remember { mutableStateOf("") }
                var last by remember { mutableStateOf("") }
                var phone by remember { mutableStateOf("") }
                var syncPhone by remember { mutableStateOf(true) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(first, { first = it }, label = { Text("First name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(last, { last = it }, label = { Text("Last name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Row(
                            modifier = Modifier.height(54.dp).clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { showCountryPicker = true }.padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("${selectedCountry.flag} +${selectedCountry.dial}", color = colors.textPrimary, fontWeight = FontWeight.Medium)
                        }
                        OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Sync contact to phone", color = colors.textPrimary, fontSize = 15.sp)
                        Switch(checked = syncPhone, onCheckedChange = { syncPhone = it })
                    }
                    val cleanNumber = com.whatnext.android.util.FormatUtils.combineDialAndLocal(selectedCountry.dial, phone)
                    if (cleanNumber != null) {
                        Text("Will message: +$cleanNumber", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                    }
                    Button(
                        onClick = {
                            if (cleanNumber != null) {
                                val fullName = "$first $last".trim().ifBlank { "+$cleanNumber" }
                                onOpenDirect(fullName, cleanNumber)
                            }
                        },
                        enabled = cleanNumber != null,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Save & start chat") }
                }
            }

            NewChatSubpage.GROUP_PARTICIPANTS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (groupMembers.isNotEmpty()) {
                            Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                groupMembers.forEach { jid ->
                                    val c = contacts.firstOrNull { it.jid == jid }
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { groupMembers = groupMembers - jid }) {
                                        WhatNextAvatar(c?.title ?: jid, jid.hashCode(), size = 42.dp)
                                        Text((c?.title ?: jid).substringBefore(' '), color = colors.textPrimary, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                            HorizontalDivider(color = colors.border)
                        }
                        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 84.dp)) {
                            items(contacts, key = { it.jid }) { c ->
                                val sel = c.jid in groupMembers
                                Row(modifier = Modifier.fillMaxWidth().clickable { groupMembers = if (sel) groupMembers - c.jid else groupMembers + c.jid }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        WhatNextAvatar(c.title, c.avatarSeed, size = 42.dp)
                                        Column {
                                            Text(c.title, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                                            Text(c.about ?: c.subtitle, color = colors.textSecondary, fontSize = 12.5.sp, maxLines = 1)
                                        }
                                    }
                                    Checkbox(checked = sel, onCheckedChange = { groupMembers = if (sel) groupMembers - c.jid else groupMembers + c.jid }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                                }
                            }
                        }
                    }
                    FloatingActionButton(
                        onClick = { page = NewChatSubpage.GROUP_INFO },
                        containerColor = colors.accent,
                        contentColor = colors.onAccent,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp),
                    ) { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Next") }
                }
            }

            NewChatSubpage.GROUP_INFO -> {
                var subject by remember { mutableStateOf("") }
                var timer by remember { mutableStateOf(DisappearingTimer.OFF) }
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Box(Modifier.size(60.dp).clip(CircleShape).background(colors.bgTileAlt), contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.CameraAlt, null, tint = colors.accent)
                        }
                        OutlinedTextField(subject, { subject = it }, label = { Text("Group name") }, singleLine = true, modifier = Modifier.weight(1f))
                    }
                    Text("Disappearing messages: ${timer.label}", color = colors.textPrimary, fontSize = 14.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DisappearingTimer.entries.forEach { t ->
                            FilterChip(selected = timer == t, onClick = { timer = t }, label = { Text(t.label) })
                        }
                    }
                    Text("Members: ${groupMembers.size}", color = colors.textSecondary, fontSize = 13.sp)
                    Button(
                        onClick = { onCreateGroup(subject, groupMembers.toList()); onBack() },
                        enabled = subject.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Create group", fontWeight = FontWeight.SemiBold) }
                }
            }

            NewChatSubpage.BROADCAST_LISTS -> {
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        item {
                            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.warning.copy(alpha = 0.16f)).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Filled.Info, null, tint = colors.warning, modifier = Modifier.size(18.dp))
                                Text("Companion-device broadcast sends are restricted by WhatsApp protocol. Lists are managed locally here.", color = colors.textPrimary, fontSize = 12.5.sp)
                            }
                        }
                        if (state.broadcastLists.isEmpty()) item { EmptyPlaceholder(Icons.Filled.Campaign, "No broadcast lists yet") }
                        else items(state.broadcastLists, key = { it.id }) { bc ->
                            Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Column {
                                    Text(bc.name, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 15.5.sp)
                                    Text("${bc.recipientJids.size} recipients", color = colors.textSecondary, fontSize = 12.5.sp)
                                }
                                IconButton(onClick = { onDeleteBroadcast(bc.id) }) { Icon(Icons.Filled.Delete, null, tint = colors.danger) }
                            }
                        }
                    }
                    FloatingActionButton(onClick = { page = NewChatSubpage.BROADCAST_NEW }, containerColor = colors.accent, contentColor = colors.onAccent, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                        Icon(Icons.Filled.Add, null)
                    }
                }
            }

            NewChatSubpage.BROADCAST_NEW -> {
                var name by remember { mutableStateOf("") }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(name, { name = it }, label = { Text("List name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(contacts, key = { it.jid }) { c ->
                            val sel = c.jid in bcMembers
                            Row(modifier = Modifier.fillMaxWidth().clickable { bcMembers = if (sel) bcMembers - c.jid else bcMembers + c.jid }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(c.title, color = colors.textPrimary, fontSize = 15.sp)
                                Checkbox(checked = sel, onCheckedChange = { bcMembers = if (sel) bcMembers - c.jid else bcMembers + c.jid }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                            }
                        }
                    }
                    Button(
                        onClick = { onCreateBroadcast(name, bcMembers.toList()); page = NewChatSubpage.BROADCAST_LISTS },
                        enabled = name.isNotBlank() && bcMembers.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Create broadcast list") }
                }
            }

            NewChatSubpage.STARRED_ALL -> {
                val allStarred = state.messagesByChat.values.flatten().filter { it.starred }.sortedByDescending { it.timestamp }
                if (allStarred.isEmpty()) EmptyPlaceholder(Icons.Filled.Star, "No starred messages", "Long-press any message to star it.")
                else LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(allStarred, key = { "${it.chatJid}:${it.id}" }) { m ->
                        val title = state.chats.firstOrNull { it.jid == m.chatJid }?.title ?: m.chatJid.substringBefore('@')
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).clickable { onOpenChat(m.chatJid) }.padding(12.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(title, color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                Text(FormatUtils.formatChatListTime(m.timestamp), color = colors.textFaint, fontSize = 11.sp)
                            }
                            Text(m.body.ifBlank { "Media message" }, color = colors.textPrimary, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }

    if (showCountryPicker) {
        var q by remember { mutableStateOf("") }
        val filtered = Countries.ALL.filter { q.isBlank() || it.name.contains(q, true) || it.dial.contains(q) }
        Dialog(onDismissRequest = { showCountryPicker = false }) {
            Column(modifier = Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(RoundedCornerShape(18.dp)).background(colors.popup).padding(14.dp)) {
                OutlinedTextField(q, { q = it }, placeholder = { Text("Search country") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                LazyColumn {
                    items(filtered) { c ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { selectedCountry = c; showCountryPicker = false }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${c.flag} ${c.name}", color = colors.textPrimary, modifier = Modifier.weight(1f))
                            Text("+${c.dial}", color = colors.textSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NewActionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(44.dp).clip(CircleShape).background(colors.accent), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = label, tint = colors.onAccent, modifier = Modifier.size(22.dp))
        }
        Text(label, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
