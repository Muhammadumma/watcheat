package com.whatnext.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils

@Composable
fun CallsTab(
    state: AppState,
    onStartCall: (String, String, Boolean) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var showDialpad by remember { mutableStateOf(false) }
    var showFavoritesAll by remember { mutableStateOf(false) }
    var showLinkCreate by remember { mutableStateOf(false) }
    var showMissedOnly by remember { mutableStateOf(false) }
    var selectedCallPeer by remember { mutableStateOf<CallLogEntry?>(null) }
    val displayedCalls = remember(state.calls, showMissedOnly) {
        if (showMissedOnly) state.calls.filter { it.missed } else state.calls
    }
    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Calls", color = colors.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = !showMissedOnly, onClick = { showMissedOnly = false }, label = { Text("All") })
                FilterChip(selected = showMissedOnly, onClick = { showMissedOnly = true }, label = { Text("Missed") })
            }
        }

        // Native Calls Quick Action Tiles (bgTile / bgTileAlt measured from WhatNext)
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CallQuickTile(Icons.Filled.Call, "Call", colors.bgTile, Modifier.weight(1f)) {
                state.chats.firstOrNull { it.kind == ChatKind.DM }?.let { onStartCall(it.jid, it.title, false) }
            }
            CallQuickTile(Icons.Filled.Link, "Call link", colors.bgTileAlt, Modifier.weight(1f)) {
                showLinkCreate = true
            }
            CallQuickTile(Icons.Filled.Dialpad, "Keypad", colors.bgTileAlt, Modifier.weight(1f)) {
                showDialpad = true
            }
            CallQuickTile(Icons.Filled.Favorite, "Favorites", colors.bgTileAlt, Modifier.weight(1f)) {
                showFavoritesAll = true
            }
        }

        Text("Recent", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))

        if (displayedCalls.isEmpty()) {
            EmptyPlaceholder(Icons.Filled.Call, if (showMissedOnly) "No missed calls" else "No recent calls", "Start a voice or video call from any conversation.")
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 100.dp)) {
                items(displayedCalls, key = { it.id }) { call ->
                    val resolvedName = ContactNameResolver.resolveForJid(state.chats, call.chatJid, state.settings.contactNameFormat, call.displayName)
                    val photo = state.chats.firstOrNull { it.jid == call.chatJid }?.photoB64
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { selectedCallPeer = call }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        WhatNextAvatar(resolvedName, call.chatJid.hashCode(), size = 46.dp, photoB64 = photo)
                        Column(Modifier.weight(1f)) {
                            Text(resolvedName, color = if (call.missed) colors.danger else colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(
                                    if (call.outgoing) Icons.AutoMirrored.Filled.CallMade else Icons.AutoMirrored.Filled.CallReceived,
                                    contentDescription = null,
                                    tint = if (call.missed) colors.danger else colors.accent,
                                    modifier = Modifier.size(15.dp),
                                )
                                val dur = if (call.durationSecs > 0) " • ${FormatUtils.formatDuration(call.durationSecs)}" else ""
                                Text("${FormatUtils.formatChatListTime(call.startedAt)}$dur", color = colors.textSecondary, fontSize = 12.5.sp)
                            }
                        }
                        IconButton(onClick = { onStartCall(call.chatJid, resolvedName, call.video) }) {
                            Icon(if (call.video) Icons.Filled.Videocam else Icons.Filled.Call, null, tint = colors.accent)
                        }
                    }
                }
            }
        }
    }

    if (showDialpad) {
        var digits by remember { mutableStateOf("+62 ") }
        AlertDialog(
            onDismissRequest = { showDialpad = false },
            containerColor = colors.popup,
            title = { Text(digits.ifBlank { "Dialpad" }, color = colors.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    listOf(listOf("1","2","3"), listOf("4","5","6"), listOf("7","8","9"), listOf("*","0","#")).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            row.forEach { k ->
                                Box(Modifier.size(56.dp).clip(CircleShape).background(colors.bgTile).clickable { digits += k }, contentAlignment = Alignment.Center) {
                                    Text(k, color = colors.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val clean = digits.filter { it.isDigit() }
                    if (clean.length >= 7) onStartCall("$clean@s.whatsapp.net", "+$clean", false)
                    showDialpad = false
                }) { Text("Call", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = { if (digits.isNotEmpty()) digits = digits.dropLast(1) else showDialpad = false }) { Text("⌫ / Close") }
            },
        )
    }

    if (showFavoritesAll) {
        val favs = state.chats.filter { it.favorite }
        AlertDialog(
            onDismissRequest = { showFavoritesAll = false },
            containerColor = colors.popup,
            title = { Text("Favorites (${favs.size})", color = colors.textPrimary) },
            text = {
                if (favs.isEmpty()) Text("Mark chats as Favorites from their menu to call quickly.", color = colors.textSecondary)
                else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    favs.forEach { c ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(c.title, color = colors.textPrimary, fontSize = 15.sp)
                            Row {
                                IconButton(onClick = { onStartCall(c.jid, c.title, false); showFavoritesAll = false }) { Icon(Icons.Filled.Call, null, tint = colors.accent) }
                                IconButton(onClick = { onStartCall(c.jid, c.title, true); showFavoritesAll = false }) { Icon(Icons.Filled.Videocam, null, tint = colors.accent) }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showFavoritesAll = false }) { Text("Close", color = colors.accent) } },
        )
    }

    if (showLinkCreate) {
        val url = remember { "https://call.whatsapp.com/video/WN${(100000..999999).random()}" }
        AlertDialog(
            onDismissRequest = { showLinkCreate = false },
            containerColor = colors.popup,
            title = { Text("Create call link", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Anyone on P Life/WhatsApp can use this link to join your call.", color = colors.textSecondary, fontSize = 13.sp)
                    Text(url, color = colors.accent, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                }
            },
            confirmButton = { TextButton(onClick = { onShowToast("Call link ready"); showLinkCreate = false }) { Text("Share", color = colors.accent) } },
            dismissButton = { TextButton(onClick = { showLinkCreate = false }) { Text("Close") } },
        )
    }

    selectedCallPeer?.let { entry ->
        val history = state.calls.filter { it.chatJid == entry.chatJid }
        AlertDialog(
            onDismissRequest = { selectedCallPeer = null },
            containerColor = colors.popup,
            title = { Text(entry.displayName, color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    history.forEach { h ->
                        Text(
                            "${if (h.outgoing) "Outgoing" else if (h.missed) "Missed" else "Incoming"} ${if (h.video) "video" else "voice"} • ${FormatUtils.formatChatListTime(h.startedAt)}",
                            color = if (h.missed) colors.danger else colors.textSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { onStartCall(entry.chatJid, entry.displayName, entry.video); selectedCallPeer = null }) { Text("Call again", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { selectedCallPeer = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun CallQuickTile(icon: ImageVector, label: String, bg: Color, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(icon, contentDescription = label, tint = colors.accent, modifier = Modifier.size(22.dp))
        Text(label, color = colors.textPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun ActiveCallOverlay(
    call: ActiveCall,
    onToggleMute: () -> Unit,
    onToggleSpeaker: () -> Unit,
    onToggleCamera: () -> Unit,
    onEnd: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    Dialog(onDismissRequest = {}, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            modifier = Modifier.fillMaxSize().background(Color(0xFF0B1014)).systemBarsPadding().padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 48.dp)) {
                Text(if (call.video) "End-to-end encrypted video call" else "End-to-end encrypted voice call", color = Color(0xFF989CA0), fontSize = 13.sp)
                Spacer(Modifier.height(28.dp))
                WhatNextAvatar(call.displayName, call.chatJid.hashCode(), size = 124.dp)
                Spacer(Modifier.height(20.dp))
                Text(call.displayName, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                val statusLabel = when (call.phase) {
                    CallPhase.INCOMING -> "Incoming call…"
                    CallPhase.RINGING -> "Ringing…"
                    CallPhase.CONNECTING -> "Connecting…"
                    CallPhase.ACTIVE -> FormatUtils.formatDuration(call.seconds)
                    else -> "Call ended"
                }
                Text(statusLabel, color = colors.accent, fontSize = 16.sp)
            }

            Row(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0xFF1D1F1F)).padding(vertical = 18.dp, horizontal = 16.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CallControlCircle(if (call.speaker) Icons.Filled.VolumeUp else Icons.Filled.VolumeDown, "Speaker", call.speaker, onToggleSpeaker)
                CallControlCircle(if (call.cameraOn) Icons.Filled.Videocam else Icons.Filled.VideocamOff, "Video", call.cameraOn, onToggleCamera)
                CallControlCircle(if (call.muted) Icons.Filled.MicOff else Icons.Filled.Mic, "Mute", call.muted, onToggleMute)
                Box(
                    modifier = Modifier.size(56.dp).clip(CircleShape).background(Color(0xFFEA0038)).clickable(onClick = onEnd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.CallEnd, contentDescription = "End call", tint = Color.White, modifier = Modifier.size(26.dp))
                }
            }
        }
    }
}

@Composable
private fun CallControlCircle(icon: ImageVector, label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier.size(52.dp).clip(CircleShape).background(if (active) Color.White else Color(0xFF2E2F2F)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(24.dp))
    }
}
