package com.whatnext.android.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.*
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils

@Composable
fun GlobalSearchScreen(
    state: AppState,
    onBack: () -> Unit,
    onOpenChat: (String) -> Unit,
    onAddRecent: (String) -> Unit,
    onRemoveRecent: (String) -> Unit,
    onClearRecent: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var q by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(SearchFilter.ALL) }

    val matchingChats = remember(q, state.chats, filter) {
        if (filter != SearchFilter.ALL || q.isBlank()) emptyList()
        else state.chats.filter { it.title.contains(q, true) || it.preview.contains(q, true) }
    }

    val matchingMsgs = remember(q, filter, state.messagesByChat) {
        val all = state.messagesByChat.values.flatten()
        all.filter { m ->
            val kindOk = when (filter) {
                SearchFilter.ALL -> true
                SearchFilter.PHOTOS -> m.content is MessageContent.Media && m.content.mediaKind == MediaKind.PHOTO
                SearchFilter.VIDEOS -> m.content is MessageContent.Media && m.content.mediaKind == MediaKind.VIDEO
                SearchFilter.LINKS -> m.linkPreview != null || m.body.contains("http://") || m.body.contains("https://")
                SearchFilter.GIFS -> m.content is MessageContent.Media && m.content.gifPlayback
                SearchFilter.AUDIO -> m.content is MessageContent.Media && (m.content.mediaKind == MediaKind.VOICE || m.content.mediaKind == MediaKind.AUDIO)
                SearchFilter.DOCUMENTS -> m.content is MessageContent.Media && m.content.mediaKind == MediaKind.DOCUMENT
                SearchFilter.POLLS -> m.content is MessageContent.Poll
            }
            val textOk = q.isBlank() || m.body.contains(q, true)
            kindOk && textOk && (q.isNotBlank() || filter != SearchFilter.ALL)
        }.sortedByDescending { it.timestamp }.take(60)
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.textPrimary) }
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("Search chats, messages, media…") },
                singleLine = true,
                trailingIcon = {
                    if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Filled.Close, null) }
                },
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.weight(1f),
            )
        }

        // Kind filter chips (exact search.rs set)
        Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SearchFilter.entries.forEach { sf ->
                WhatNextChip(
                    label = sf.name.lowercase().replaceFirstChar { it.uppercase() },
                    selected = filter == sf,
                    onClick = { filter = sf },
                )
            }
        }

        HorizontalDivider(color = colors.border)

        LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (q.isBlank() && filter == SearchFilter.ALL) {
                if (state.recentSearches.isNotEmpty()) {
                    item {
                        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Recent searches", color = colors.textSecondary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Text("Clear all", color = colors.accent, fontSize = 12.5.sp, modifier = Modifier.clickable(onClick = onClearRecent))
                        }
                    }
                    items(state.recentSearches) { rec ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { q = rec }.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Icon(Icons.Filled.History, null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                                Text(rec, color = colors.textPrimary, fontSize = 15.sp)
                            }
                            Icon(Icons.Filled.Close, null, tint = colors.textFaint, modifier = Modifier.size(18.dp).clickable { onRemoveRecent(rec) })
                        }
                    }
                } else {
                    item { EmptyPlaceholder(Icons.Filled.Search, "Search everything", "Filter by photos, videos, links, GIFs, audio, documents, or polls.") }
                }
            } else {
                if (matchingChats.isNotEmpty()) {
                    item { Text("Chats", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    items(matchingChats, key = { "c-${it.jid}" }) { chat ->
                        ChatRowItem(chat, onClick = { onAddRecent(q); onOpenChat(chat.jid) })
                    }
                }
                if (matchingMsgs.isNotEmpty()) {
                    item { Text("Messages (${matchingMsgs.size})", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    items(matchingMsgs, key = { "${it.chatJid}:${it.id}" }) { m ->
                        val title = state.chats.firstOrNull { it.jid == m.chatJid }?.title ?: m.chatJid.substringBefore('@')
                        Column(modifier = Modifier.fillMaxWidth().clickable { onAddRecent(q); onOpenChat(m.chatJid) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(title, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                Text(FormatUtils.formatChatListTime(m.timestamp), color = colors.textFaint, fontSize = 11.5.sp)
                            }
                            Text(m.body.ifBlank { "Media attachment" }, color = colors.textSecondary, fontSize = 13.5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = colors.border)
                    }
                }
                if (matchingChats.isEmpty() && matchingMsgs.isEmpty()) {
                    item { EmptyPlaceholder(Icons.Filled.SearchOff, "No results found") }
                }
            }
        }
    }
}
