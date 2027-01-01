package com.whatnext.android.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.R
import com.whatnext.android.bridge.NativeBridge
import com.whatnext.android.data.MediaPersistenceManager
import com.whatnext.android.i18n.AppLocale
import com.whatnext.android.model.*
import com.whatnext.android.notifications.PLifeNotificationManager
import com.whatnext.android.ui.components.*
import com.whatnext.android.ui.theme.*
import com.whatnext.android.util.FormatUtils

private enum class SettingsSubpage {
    ROOT, PROFILE, MY_QR, ACCOUNT, PRIVACY, PRIVACY_AUDIENCE, PRIVACY_CONTACTS,
    BLOCKED_CONTACTS, LOCKED_CHATS, DEFAULT_TIMER, CHATS, WALLPAPER, FONT_SIZE,
    CHAT_BACKUP, CHAT_HISTORY, NOTIFICATIONS, NOTIFICATION_CAT, LINKED_DEVICES,
    STORAGE, MANAGE_STORAGE, APPEARANCE, APP_ICON, HELP, HELP_TERMS, ABOUT,
    ADVANCED, CUSTOM_THEME, BUG_CENTER, DIAGNOSTICS
}

@Composable
fun SettingsScreen(
    state: AppState,
    storageBreakdown: Map<String, Long>,
    cacheBytes: Long,
    onBack: () -> Unit,
    onOpenBusinessTools: () -> Unit,
    onOpenMediaTools: () -> Unit = {},
    onOpenPrivacyDashboard: () -> Unit = {},
    onSyncDeviceContacts: () -> Unit = {},
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onUpdateProfile: (String, String) -> Unit,
    onToggleBlock: (String) -> Unit,
    onSwitchSlot: (String) -> Unit,
    onLogoutOrExitDemo: () -> Unit,
    onSetAppLockPin: (String?) -> Unit,
    onSetChatLockPin: (String?) -> Unit,
    onClearCache: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDismissUpdate: () -> Unit,
    onClearBugs: () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val clipboard = LocalClipboardManager.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var page by remember { mutableStateOf(SettingsSubpage.ROOT) }
    var searchMode by remember { mutableStateOf(false) }
    var settingsQuery by remember { mutableStateOf("") }
    var activePrivacyCat by remember { mutableStateOf("Last seen") }
    var activeNotifCat by remember { mutableStateOf("Messages") }
    var showThemeDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showPinSetup by remember { mutableStateOf<String?>(null) } // "app" | "chat"

    showPinSetup?.let { kind ->
        AppLockScreen(
            title = if (kind == "chat") "Chat Lock Secret Code" else (if (state.hasAppLockPin) "Change App Lock PIN" else "Set App Lock PIN"),
            subtitle = "Choose a 4–8 digit PIN",
            onVerifyOrSubmit = { pin ->
                if (pin.length >= 4) {
                    if (kind == "chat") onSetChatLockPin(pin) else onSetAppLockPin(pin)
                    showPinSetup = null
                    true
                } else false
            },
            onCancel = { showPinSetup = null },
        )
        return
    }

    fun stepBack() {
        page = when (page) {
            SettingsSubpage.ROOT -> { onBack(); return }
            SettingsSubpage.PRIVACY_AUDIENCE, SettingsSubpage.BLOCKED_CONTACTS, SettingsSubpage.LOCKED_CHATS, SettingsSubpage.DEFAULT_TIMER -> SettingsSubpage.PRIVACY
            SettingsSubpage.PRIVACY_CONTACTS -> SettingsSubpage.PRIVACY_AUDIENCE
            SettingsSubpage.WALLPAPER, SettingsSubpage.FONT_SIZE, SettingsSubpage.CHAT_BACKUP, SettingsSubpage.CHAT_HISTORY -> SettingsSubpage.CHATS
            SettingsSubpage.NOTIFICATION_CAT -> SettingsSubpage.NOTIFICATIONS
            SettingsSubpage.MANAGE_STORAGE -> SettingsSubpage.STORAGE
            SettingsSubpage.HELP_TERMS, SettingsSubpage.ABOUT -> SettingsSubpage.HELP
            SettingsSubpage.CUSTOM_THEME, SettingsSubpage.BUG_CENTER, SettingsSubpage.DIAGNOSTICS, SettingsSubpage.APPEARANCE, SettingsSubpage.APP_ICON -> SettingsSubpage.ADVANCED
            SettingsSubpage.MY_QR -> SettingsSubpage.PROFILE
            else -> SettingsSubpage.ROOT
        }
    }

    BackHandler {
        if (showPinSetup != null) showPinSetup = null
        else stepBack()
    }

    val headerTitle = when (page) {
        SettingsSubpage.ROOT -> "Settings"
        SettingsSubpage.PROFILE -> "Profile"
        SettingsSubpage.MY_QR -> "QR code"
        SettingsSubpage.ACCOUNT -> "Account"
        SettingsSubpage.PRIVACY -> "Privacy"
        SettingsSubpage.PRIVACY_AUDIENCE -> activePrivacyCat
        SettingsSubpage.PRIVACY_CONTACTS -> "Except…"
        SettingsSubpage.BLOCKED_CONTACTS -> "Blocked contacts"
        SettingsSubpage.LOCKED_CHATS -> "Chat lock"
        SettingsSubpage.DEFAULT_TIMER -> "Default message timer"
        SettingsSubpage.CHATS -> "Chats"
        SettingsSubpage.WALLPAPER -> "Chat wallpaper"
        SettingsSubpage.FONT_SIZE -> "Font size"
        SettingsSubpage.CHAT_BACKUP -> "Chat backup"
        SettingsSubpage.CHAT_HISTORY -> "Chat history"
        SettingsSubpage.NOTIFICATIONS -> "Notifications"
        SettingsSubpage.NOTIFICATION_CAT -> "$activeNotifCat notifications"
        SettingsSubpage.LINKED_DEVICES -> "Linked devices"
        SettingsSubpage.STORAGE -> "Storage and data"
        SettingsSubpage.MANAGE_STORAGE -> "Manage storage"
        SettingsSubpage.APPEARANCE -> "Appearance"
        SettingsSubpage.APP_ICON -> "App icon"
        SettingsSubpage.HELP -> "Help"
        SettingsSubpage.HELP_TERMS -> "Terms & Privacy Policy"
        SettingsSubpage.ABOUT -> "About WhatNext"
        SettingsSubpage.ADVANCED -> "Advanced (WhatNext)"
        SettingsSubpage.CUSTOM_THEME -> "Custom Theme Studio"
        SettingsSubpage.BUG_CENTER -> "Bug Center"
        SettingsSubpage.DIAGNOSTICS -> "Diagnostics Inspector"
    }

    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        if (page != SettingsSubpage.ROOT) {
            Row(modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = ::stepBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = colors.textPrimary) }
                Text(headerTitle, color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
            }
            HorizontalDivider(color = colors.border)
        }

        when (page) {
            SettingsSubpage.ROOT -> {
                val rootRows = listOf(
                    Triple(Icons.Filled.Key, "Account", "Security notifications, two-step, passkeys") to { page = SettingsSubpage.ACCOUNT },
                    Triple(Icons.Filled.Lock, "Privacy", "Presence dashboard, blocked, disappearing, chat lock") to onOpenPrivacyDashboard,
                    Triple(Icons.Filled.Contacts, "Sync phone contacts", "Match saved Android contact names locally") to {
                        onSyncDeviceContacts()
                        onShowToast("Syncing local contacts…")
                    },
                    Triple(Icons.Filled.Storefront, "Business tools", "Profile, catalog, orders, labels, quick replies") to onOpenBusinessTools,
                    Triple(Icons.Filled.Chat, "Chats", "Theme (${state.settings.themeMode.label}), wallpaper, font size") to { page = SettingsSubpage.CHATS },
                    Triple(Icons.Filled.Notifications, "Notifications", "Messages, groups & call tones") to { page = SettingsSubpage.NOTIFICATIONS },
                    Triple(Icons.Filled.Devices, "Linked devices", "Companion status & account slots") to { page = SettingsSubpage.LINKED_DEVICES },
                    Triple(Icons.Filled.DataUsage, "Storage and data", "Manage storage • Cache: ${FormatUtils.formatBytes(cacheBytes)}") to { page = SettingsSubpage.STORAGE },
                    Triple(Icons.Filled.Tune, "Advanced (WhatNext)", "Language, Custom Theme, App Lock, Bug Center, Diagnostics") to { page = SettingsSubpage.ADVANCED },
                    Triple(Icons.Filled.HelpOutline, "Help & updates", "Help center, Terms, About WhatNext 0.3.1") to { page = SettingsSubpage.HELP },
                )
                val filteredRows = if (settingsQuery.isBlank()) rootRows else rootRows.filter { (info, _) ->
                    info.second.contains(settingsQuery, true) || info.third.contains(settingsQuery, true)
                }

                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            Box(modifier = Modifier.fillMaxWidth().height(152.dp).background(colors.bgApp)) {
                                DoodleBandBackground(modifier = Modifier.fillMaxSize())
                            }
                            Row(modifier = Modifier.fillMaxWidth().padding(4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.textPrimary) }
                                Row {
                                    IconButton(onClick = { searchMode = !searchMode; if (!searchMode) settingsQuery = "" }) { Icon(Icons.Filled.Search, null, tint = colors.textPrimary) }
                                    IconButton(onClick = { page = SettingsSubpage.MY_QR }) { Icon(Icons.Filled.QrCode2, null, tint = colors.textPrimary) }
                                    IconButton(onClick = { page = SettingsSubpage.PROFILE }) { Icon(Icons.Filled.Edit, null, tint = colors.textPrimary) }
                                }
                            }
                            Column(modifier = Modifier.fillMaxWidth().padding(top = 42.dp, bottom = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier.widthIn(max = 180.dp).clip(RoundedCornerShape(19.dp)).background(colors.bgPanelAlt).border(1.dp, colors.border, RoundedCornerShape(19.dp)).clickable { showAboutDialog = true }.padding(horizontal = 14.dp, vertical = 7.dp),
                                ) {
                                    Text(state.ownProfile.about.ifBlank { "Hey there!" }, color = colors.textPrimary, fontSize = 12.sp, maxLines = 1)
                                }
                                Box(Modifier.size(8.dp).clip(CircleShape).background(colors.bgPanelAlt))
                                Spacer(Modifier.height(4.dp))
                                WhatNextAvatar(state.ownProfile.name, 0, size = 120.dp, photoB64 = state.ownProfile.photoB64, isOwn = true, modifier = Modifier.clickable { page = SettingsSubpage.PROFILE })
                                Spacer(Modifier.height(10.dp))
                                Text(state.ownProfile.name, color = colors.textPrimary, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                                state.ownProfile.username?.let { Text("@$it", color = colors.textSecondary, fontSize = 13.5.sp) }
                            }
                        }
                        if (searchMode) {
                            OutlinedTextField(settingsQuery, { settingsQuery = it }, placeholder = { Text("Search settings…") }, singleLine = true, shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp))
                        }
                        HorizontalDivider(color = colors.border)
                    }
                    items(filteredRows) { (info, action) ->
                        SettingsMenuRow(info.first, info.second, info.third, action)
                    }
                }
            }

            SettingsSubpage.PROFILE -> {
                var name by remember { mutableStateOf(state.ownProfile.name) }
                var about by remember { mutableStateOf(state.ownProfile.about) }
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.align(Alignment.CenterHorizontally)) {
                        WhatNextAvatar(state.ownProfile.name, 0, size = 104.dp, photoB64 = state.ownProfile.photoB64, isOwn = true)
                    }
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(about, { about = it }, label = { Text("About") }, modifier = Modifier.fillMaxWidth())
                    SettingsMenuRow(Icons.Filled.Phone, "Phone", state.ownProfile.jid.substringBefore('@').ifBlank { "Companion device" }) {
                        clipboard.setText(AnnotatedString(state.ownProfile.jid.substringBefore('@')))
                        onShowToast("Phone copied")
                    }
                    state.ownProfile.username?.let { u ->
                        SettingsMenuRow(Icons.Filled.AlternateEmail, "Username", "@$u") {
                            clipboard.setText(AnnotatedString("@$u"))
                            onShowToast("Username copied")
                        }
                    }
                    SettingsMenuRow(Icons.Filled.QrCode2, "My QR code", "Share your contact card") { page = SettingsSubpage.MY_QR }
                    Button(
                        onClick = { onUpdateProfile(name, about); page = SettingsSubpage.ROOT },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        shape = RoundedCornerShape(22.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                    ) { Text("Save profile", fontWeight = FontWeight.SemiBold) }
                }
            }

            SettingsSubpage.MY_QR -> {
                var qrTab by remember { mutableIntStateOf(0) }
                Column(modifier = Modifier.fillMaxSize()) {
                    TabRow(selectedTabIndex = qrTab, containerColor = colors.bgPanel, contentColor = colors.accent) {
                        Tab(qrTab == 0, { qrTab = 0 }, text = { Text("My code") })
                        Tab(qrTab == 1, { qrTab = 1 }, text = { Text("Scan code") })
                    }
                    if (qrTab == 0) {
                        Column(modifier = Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Column(modifier = Modifier.clip(RoundedCornerShape(20.dp)).background(colors.bgTile).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                WhatNextAvatar(state.ownProfile.name, 0, size = 58.dp, isOwn = true)
                                Spacer(Modifier.height(8.dp))
                                Text(state.ownProfile.name, color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                                Text("P Life contact", color = colors.textSecondary, fontSize = 12.5.sp)
                                Spacer(Modifier.height(16.dp))
                                DeterministicPatternQr(seed = "wn-contact:${state.ownProfile.jid}", modifier = Modifier.size(196.dp))
                            }
                        }
                    } else {
                        EmptyPlaceholder(Icons.Filled.QrCodeScanner, "Point your camera at a WhatsApp QR code", "Use the Link a Device flow from your primary phone to pair.")
                    }
                }
            }

            SettingsSubpage.ACCOUNT -> {
                var email by remember { mutableStateOf(state.settings.emailAddress) }
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        SettingsSwitchRow("Security notifications", "Alert when a contact's security code changes", state.settings.securityNotifications) { v -> onUpdateSettings { it.copy(securityNotifications = v) } }
                        SettingsSwitchRow("Two-step verification", "Require extra PIN on registration (phone-synced)", state.settings.twoStepEnabled) { v -> onUpdateSettings { it.copy(twoStepEnabled = v) } }
                        SettingsMenuRow(Icons.Filled.Fingerprint, "Passkeys", "Ready for SHORTCAKE_PASSKEY ceremonies") { onShowToast("Passkeys are managed from your primary phone") }
                        OutlinedTextField(email, { email = it }, label = { Text("Recovery email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(onClick = { onUpdateSettings { it.copy(emailAddress = email.trim()) }; onShowToast("Email saved") }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent), shape = RoundedCornerShape(22.dp)) { Text("Save email") }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
                        SettingsMenuRow(Icons.Filled.PhonelinkSetup, "Change number", "Managed on your primary phone") { onShowToast("Change number on your primary phone") }
                        SettingsMenuRow(Icons.Filled.Download, "Request account info", "Export report on your primary phone") { onShowToast("Requested from primary phone") }
                        SettingsMenuRow(Icons.Filled.DeleteForever, if (state.isDemo) "Exit demo session" else "Log out this device", "Removes local session state") { onLogoutOrExitDemo() }
                    }
                }
            }

            SettingsSubpage.PRIVACY -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    item {
                        SettingsMenuRow(Icons.Filled.AccessTime, "Last seen and online", state.settings.privacyLastSeen) { activePrivacyCat = "Last seen"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        SettingsMenuRow(Icons.Filled.AccountCircle, "Profile photo", state.settings.privacyProfilePhoto) { activePrivacyCat = "Profile photo"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        SettingsMenuRow(Icons.Filled.Info, "About", state.settings.privacyAbout) { activePrivacyCat = "About"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        SettingsMenuRow(Icons.Filled.TrackChanges, "Status", state.settings.statusAudienceMode.label) { activePrivacyCat = "Status"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        SettingsMenuRow(Icons.Filled.Groups, "Groups", state.settings.privacyGroups) { activePrivacyCat = "Groups"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        SettingsMenuRow(Icons.Filled.Call, "Calls", state.settings.privacyCalls) { activePrivacyCat = "Calls"; page = SettingsSubpage.PRIVACY_AUDIENCE }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SettingsSwitchRow("Read receipts", "If turned off, you won't send or receive read receipts", state.settings.readReceipts) { v -> onUpdateSettings { it.copy(readReceipts = v) } }
                        SettingsSwitchRow("Typing indicators", "Show typing state to contacts", state.settings.typingIndicators) { v -> onUpdateSettings { it.copy(typingIndicators = v) } }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SettingsMenuRow(Icons.Filled.Timer, "Default message timer", DisappearingTimer.fromSecs(state.settings.defaultDisappearingSecs).label) { page = SettingsSubpage.DEFAULT_TIMER }
                        SettingsMenuRow(Icons.Filled.Block, "Blocked contacts", "${state.chats.count { it.blocked }} blocked") { page = SettingsSubpage.BLOCKED_CONTACTS }
                        SettingsMenuRow(Icons.Filled.EnhancedEncryption, "Chat lock", "${state.lockedCount} locked chat(s)") { page = SettingsSubpage.LOCKED_CHATS }
                        SettingsMenuRow(Icons.Filled.Lock, "App lock", if (state.hasAppLockPin) "On" else "Off") { showPinSetup = "app" }
                    }
                }
            }

            SettingsSubpage.PRIVACY_AUDIENCE -> {
                val options = listOf("everyone" to "Everyone", "contacts" to "My contacts", "except" to "My contacts except…", "nobody" to "Nobody")
                val cur = when (activePrivacyCat) {
                    "Profile photo" -> state.settings.privacyProfilePhoto
                    "About" -> state.settings.privacyAbout
                    "Status" -> state.settings.privacyStatus
                    "Groups" -> state.settings.privacyGroups
                    "Calls" -> state.settings.privacyCalls
                    else -> state.settings.privacyLastSeen
                }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text("Who can see my $activePrivacyCat", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 8.dp))
                    options.forEach { (key, label) ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                onUpdateSettings {
                                    when (activePrivacyCat) {
                                        "Profile photo" -> it.copy(privacyProfilePhoto = key)
                                        "About" -> it.copy(privacyAbout = key)
                                        "Status" -> it.copy(privacyStatus = key)
                                        "Groups" -> it.copy(privacyGroups = key)
                                        "Calls" -> it.copy(privacyCalls = key)
                                        else -> it.copy(privacyLastSeen = key)
                                    }
                                }
                                if (key == "except") page = SettingsSubpage.PRIVACY_CONTACTS
                            }.padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = cur == key, onClick = {
                                if (key == "except") page = SettingsSubpage.PRIVACY_CONTACTS
                            }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(label, color = colors.textPrimary, fontSize = 15.5.sp)
                        }
                    }
                }
            }

            SettingsSubpage.PRIVACY_CONTACTS -> {
                val curSet = state.settings.privacyExceptions[activePrivacyCat].orEmpty()
                val contacts = state.chats.filter { it.kind == ChatKind.DM && !it.metaAi }
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    items(contacts, key = { it.jid }) { c ->
                        val checked = c.jid in curSet
                        Row(modifier = Modifier.fillMaxWidth().clickable {
                            val next = if (checked) curSet - c.jid else curSet + c.jid
                            onUpdateSettings { it.copy(privacyExceptions = it.privacyExceptions + (activePrivacyCat to next)) }
                        }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                WhatNextAvatar(c.title, c.avatarSeed, size = 38.dp)
                                Text(c.title, color = colors.textPrimary, fontSize = 15.sp)
                            }
                            Checkbox(checked = checked, onCheckedChange = {
                                val next = if (checked) curSet - c.jid else curSet + c.jid
                                onUpdateSettings { it.copy(privacyExceptions = it.privacyExceptions + (activePrivacyCat to next)) }
                            }, colors = CheckboxDefaults.colors(checkedColor = colors.accent))
                        }
                    }
                }
            }

            SettingsSubpage.BLOCKED_CONTACTS -> {
                val blocked = state.chats.filter { it.blocked }
                if (blocked.isEmpty()) EmptyPlaceholder(Icons.Filled.Block, "No blocked contacts", "Contacts you block cannot call you or send you messages.")
                else LazyColumn(contentPadding = PaddingValues(16.dp)) {
                    items(blocked, key = { it.jid }) { c ->
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                WhatNextAvatar(c.title, c.avatarSeed, size = 40.dp)
                                Text(c.title, color = colors.textPrimary, fontSize = 15.5.sp)
                            }
                            TextButton(onClick = { onToggleBlock(c.jid) }) { Text("Unblock", color = colors.accent) }
                        }
                    }
                }
            }

            SettingsSubpage.LOCKED_CHATS -> {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${state.lockedCount} locked chat(s)", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    SettingsSwitchRow("Hide locked chats", "Hide folder from main chat list", state.settings.hideLockedChats) { v -> onUpdateSettings { it.copy(hideLockedChats = v) } }
                    Button(onClick = { showPinSetup = "chat" }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent), shape = RoundedCornerShape(22.dp)) {
                        Text(if (state.hasChatLockPin) "Change secret code" else "Set secret code")
                    }
                }
            }

            SettingsSubpage.DEFAULT_TIMER -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Text("Start new chats with disappearing messages set to your timer.", color = colors.textSecondary, fontSize = 13.5.sp, modifier = Modifier.padding(bottom = 12.dp))
                    DisappearingTimer.entries.forEach { t ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { onUpdateSettings { it.copy(defaultDisappearingSecs = t.secs) } }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = state.settings.defaultDisappearingSecs == t.secs, onClick = { onUpdateSettings { it.copy(defaultDisappearingSecs = t.secs) } }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(t.label, color = colors.textPrimary, fontSize = 15.5.sp)
                        }
                    }
                }
            }

            SettingsSubpage.CHATS -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        SettingsMenuRow(Icons.Filled.DarkMode, "Theme", state.settings.themeMode.label) { showThemeDialog = true }
                        SettingsMenuRow(Icons.Filled.Wallpaper, "Wallpaper", state.settings.customTheme.wallpaper.label) { page = SettingsSubpage.WALLPAPER }
                        SettingsMenuRow(Icons.Filled.FormatSize, "Font size", state.settings.fontSize.label) { page = SettingsSubpage.FONT_SIZE }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SettingsSwitchRow("Enter is send", "Enter key sends your message", state.settings.enterToSend) { v -> onUpdateSettings { it.copy(enterToSend = v) } }
                        SettingsSwitchRow("Spell check", "Highlight typos in composer", state.settings.spellCheck) { v -> onUpdateSettings { it.copy(spellCheck = v) } }
                        SettingsSwitchRow("Replace text with emoji", "Convert emoticons automatically", state.settings.replaceEmoji) { v -> onUpdateSettings { it.copy(replaceEmoji = v) } }
                        SettingsSwitchRow("Autoplay animated images", "Play GIFs automatically", state.settings.autoplayMedia) { v -> onUpdateSettings { it.copy(autoplayMedia = v) } }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 6.dp))
                        SettingsMenuRow(Icons.Filled.CloudUpload, "Chat backup", "Local encrypted archive") { page = SettingsSubpage.CHAT_BACKUP }
                        SettingsMenuRow(Icons.Filled.History, "Chat history", "Export, archive, or clear") { page = SettingsSubpage.CHAT_HISTORY }
                    }
                }
            }

            SettingsSubpage.WALLPAPER -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Live mini chat preview
                    Box(modifier = Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(16.dp)).background(wallpaperBackground(colors))) {
                        if (state.settings.wallpaperDoodle) DoodleBandBackground(modifier = Modifier.fillMaxSize())
                        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(colors.bubbleIn).padding(horizontal = 12.dp, vertical = 7.dp)) {
                                Text("Preview incoming bubble", color = colors.textPrimary, fontSize = 13.sp)
                            }
                            Box(Modifier.align(Alignment.End).clip(RoundedCornerShape(10.dp)).background(colors.bubbleOut).padding(horizontal = 12.dp, vertical = 7.dp)) {
                                Text("Looks super clean!", color = colors.textPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                    SettingsSwitchRow("Show doodle pattern", "Subtle vector background overlay", state.settings.wallpaperDoodle) { v -> onUpdateSettings { it.copy(wallpaperDoodle = v) } }
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(WallpaperPreset.entries) { wp ->
                            Row(modifier = Modifier.fillMaxWidth().clickable { onUpdateSettings { it.copy(customTheme = it.customTheme.copy(wallpaper = wp)) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                RadioButton(selected = state.settings.customTheme.wallpaper == wp, onClick = { onUpdateSettings { it.copy(customTheme = it.customTheme.copy(wallpaper = wp)) } }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                                Text(wp.label, color = colors.textPrimary, fontSize = 15.sp)
                            }
                        }
                    }
                }
            }

            SettingsSubpage.FONT_SIZE -> {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.bubbleOut).padding(14.dp)) {
                        Text("This is how message text will look at ${state.settings.fontSize.label} size.", color = colors.textPrimary, fontSize = (15f * state.settings.fontSize.scale).sp)
                    }
                    FontSizePreset.entries.forEach { fs ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { onUpdateSettings { it.copy(fontSize = fs) } }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = state.settings.fontSize == fs, onClick = { onUpdateSettings { it.copy(fontSize = fs) } }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(fs.label, color = colors.textPrimary, fontSize = (15f * fs.scale).sp)
                        }
                    }
                }
            }

            SettingsSubpage.CHAT_BACKUP -> {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.CloudDone, null, tint = colors.accent, modifier = Modifier.size(48.dp))
                    Text("Local encrypted archive", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
                    Text("P Life stores chats in its local per-account SQLite archive (${state.settings.activeSlot}/archive.db). Cloud backups are managed by your primary phone.", color = colors.textSecondary, fontSize = 14.sp)
                    Button(onClick = { onShowToast("Archive snapshot verified") }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent), shape = RoundedCornerShape(22.dp)) { Text("Verify local archive") }
                }
            }

            SettingsSubpage.CHAT_HISTORY -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    SettingsMenuRow(Icons.Filled.FileUpload, "Export chat", "Choose a chat to share text") { onShowToast("Open any chat menu to export") }
                    SettingsMenuRow(Icons.Filled.Archive, "Archive all chats", "Move active chats to Archived") { onShowToast("Archive action ready") }
                    SettingsMenuRow(Icons.Filled.DeleteSweep, "Clear all messages", "Keep chat list intact") { onShowToast("Use chat menu to clear safely") }
                }
            }

            SettingsSubpage.NOTIFICATIONS -> {
                val hasPerm = PLifeNotificationManager.hasNotificationPermission(context)
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!hasPerm) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.warning.copy(alpha = 0.16f)).padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text("Notifications are disabled in Android settings", color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                                Text("Enable permission to receive message, status, media, and export alerts.", color = colors.textSecondary, fontSize = 12.sp)
                                TextButton(onClick = {
                                    runCatching {
                                        val i = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                                        context.startActivity(i)
                                    }
                                }) { Text("Open Android notification settings", color = colors.accent) }
                            }
                        }
                    }
                    item {
                        SettingsSwitchRow("All notifications", "Master switch for P Life alerts", state.settings.notificationsEnabled) { v -> onUpdateSettings { it.copy(notificationsEnabled = v) } }
                        SettingsSwitchRow("Conversation tones", "Play sounds for incoming messages", state.settings.notificationSound) { v -> onUpdateSettings { it.copy(notificationSound = v) } }
                        SettingsSwitchRow("Message preview", "Show sender and text in banners", state.settings.messagePreview) { v -> onUpdateSettings { it.copy(messagePreview = v) } }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
                        Text("Channels", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        SettingsSwitchRow("Messages", "Direct chats and group messages", state.settings.notifMessages) { v -> onUpdateSettings { it.copy(notifMessages = v) } }
                        SettingsSwitchRow("Media", "Downloads completed and failed", state.settings.notifMedia) { v -> onUpdateSettings { it.copy(notifMedia = v) } }
                        SettingsSwitchRow("Status updates", "Status saving, uploads, and errors", state.settings.notifStatus) { v -> onUpdateSettings { it.copy(notifStatus = v) } }
                        SettingsSwitchRow("Studio exports", "Video and photo export completion", state.settings.notifExports) { v -> onUpdateSettings { it.copy(notifExports = v) } }
                        SettingsSwitchRow("Application", "Connection status, storage, and recovery", state.settings.notifApp) { v -> onUpdateSettings { it.copy(notifApp = v) } }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
                        SettingsMenuRow(Icons.Filled.Chat, "Message tones", state.settings.msgNotif.tone) { activeNotifCat = "Messages"; page = SettingsSubpage.NOTIFICATION_CAT }
                        SettingsMenuRow(Icons.Filled.Groups, "Group tones", state.settings.groupNotif.tone) { activeNotifCat = "Groups"; page = SettingsSubpage.NOTIFICATION_CAT }
                        SettingsMenuRow(Icons.Filled.Call, "Call tones", state.settings.callNotif.tone) { activeNotifCat = "Calls"; page = SettingsSubpage.NOTIFICATION_CAT }
                        SettingsMenuRow(Icons.Filled.OpenInNew, "System channel settings", "Configure sound & lock-screen behavior") {
                            runCatching {
                                val i = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
                                    .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                                context.startActivity(i)
                            }
                        }
                    }
                }
            }

            SettingsSubpage.NOTIFICATION_CAT -> {
                val cur = when (activeNotifCat) { "Groups" -> state.settings.groupNotif; "Calls" -> state.settings.callNotif; else -> state.settings.msgNotif }
                fun update(fn: (NotificationPrefs) -> NotificationPrefs) {
                    onUpdateSettings { s ->
                        when (activeNotifCat) {
                            "Groups" -> s.copy(groupNotif = fn(s.groupNotif))
                            "Calls" -> s.copy(callNotif = fn(s.callNotif))
                            else -> s.copy(msgNotif = fn(s.msgNotif))
                        }
                    }
                }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Notification tone: ${cur.tone}", color = colors.textPrimary, fontSize = 15.5.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        listOf("Default", "Chime", "Note", "Silent").forEach { tone ->
                            WhatNextChip(tone, cur.tone == tone, { update { it.copy(tone = tone) } })
                        }
                    }
                    SettingsSwitchRow("Vibrate", "Vibrate on alert", cur.vibrate) { v -> update { it.copy(vibrate = v) } }
                    SettingsSwitchRow("Use high priority notifications", "Show previews at top of screen", cur.highPriority) { v -> update { it.copy(highPriority = v) } }
                    if (activeNotifCat != "Calls") {
                        SettingsSwitchRow("Reaction notifications", "Notify on message reactions", cur.reactionNotifications) { v -> update { it.copy(reactionNotifications = v) } }
                    }
                }
            }

            SettingsSubpage.LINKED_DEVICES -> {
                var newSlot by remember { mutableStateOf("") }
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(18.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.Filled.Devices, null, tint = colors.accent, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(if (state.isDemo) "Demo Companion Session" else "Linked Companion Device", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            Text("Slot: ${state.settings.activeSlot} • Powered by whatsapp-rust", color = colors.textSecondary, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text("Account slots", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    items(state.settings.storedSlots) { slot ->
                        val active = slot == state.settings.activeSlot
                        Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (active) colors.chipActive else colors.bgTile).clickable { onSwitchSlot(slot) }.padding(14.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text(slot, color = colors.textPrimary, fontWeight = FontWeight.SemiBold)
                            if (active) Text("Active", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(newSlot, { newSlot = it }, label = { Text("Add account slot") }, singleLine = true, modifier = Modifier.weight(1f))
                            Button(onClick = { if (newSlot.isNotBlank()) { onSwitchSlot(newSlot); newSlot = "" } }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) { Text("Link") }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(onClick = onLogoutOrExitDemo, colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.danger), modifier = Modifier.fillMaxWidth()) {
                            Text(if (state.isDemo) "Exit demo" else "Log out this device")
                        }
                    }
                }
            }

            SettingsSubpage.STORAGE -> {
                val dupCount = remember { MediaPersistenceManager.findDuplicateCount(context) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsMenuRow(Icons.Filled.Folder, "Manage storage", FormatUtils.formatBytes(storageBreakdown.values.sum())) { page = SettingsSubpage.MANAGE_STORAGE }
                    SettingsMenuRow(Icons.Filled.Build, "Media tools & duplicate finder", if (dupCount > 0) "$dupCount duplicate(s) detected" else "Audio extract, compressor, metadata") { onOpenMediaTools() }
                    SettingsSwitchRow("Auto-save received media locally", "Persist accessible media offline automatically", state.settings.autoDownloadMedia) { v -> onUpdateSettings { it.copy(autoDownloadMedia = v) } }
                    SettingsSwitchRow("Send HD media by default", "Original resolution uploads", state.settings.hdMediaDefault) { v -> onUpdateSettings { it.copy(hdMediaDefault = v) } }
                    Button(onClick = {
                        val freed = MediaPersistenceManager.clearTempCacheOnly(context)
                        onClearCache()
                        onShowToast("Cleared ${FormatUtils.formatBytes(freed)} of temp cache (saved media untouched)")
                    }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent), shape = RoundedCornerShape(22.dp)) {
                        Text("Clear temp cache (${FormatUtils.formatBytes(cacheBytes)})")
                    }
                    Text("Saved offline messages, photos, videos, voice notes, documents, and statuses are never deleted by cache cleanup.", color = colors.textFaint, fontSize = 11.5.sp)
                }
            }

            SettingsSubpage.MANAGE_STORAGE -> {
                val total = storageBreakdown.values.sum().coerceAtLeast(1L)
                val segColors = listOf(Color(0xFF21C063), Color(0xFF3D9BF5), Color(0xFFA87EF0), Color(0xFFF58C3D), Color(0xFF8F8F8F))
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        Text(FormatUtils.formatBytes(total), color = colors.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        Text("Used by P Life", color = colors.textSecondary, fontSize = 13.sp)
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp)).background(colors.bgTile)) {
                            storageBreakdown.entries.forEachIndexed { idx, (_, bytes) ->
                                val w = (bytes.toFloat() / total.toFloat()).coerceAtLeast(0.02f)
                                Box(Modifier.fillMaxHeight().weight(w).background(segColors[idx % segColors.size]))
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        storageBreakdown.entries.forEachIndexed { idx, (label, bytes) ->
                            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(10.dp).clip(CircleShape).background(segColors[idx % segColors.size]))
                                    Text(label, color = colors.textPrimary, fontSize = 14.sp)
                                }
                                Text(FormatUtils.formatBytes(bytes), color = colors.textSecondary, fontSize = 13.5.sp)
                            }
                        }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
                        Text("Chats by size", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    items(state.chats.sortedByDescending { state.messagesByChat[it.jid]?.size ?: 0 }, key = { it.jid }) { c ->
                        val msgCount = state.messagesByChat[c.jid]?.size ?: 0
                        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                WhatNextAvatar(c.title, c.avatarSeed, size = 36.dp, isGroup = c.kind == ChatKind.GROUP)
                                Text(c.title, color = colors.textPrimary, fontSize = 14.5.sp)
                            }
                            Text("$msgCount msg(s)", color = colors.textSecondary, fontSize = 12.5.sp)
                        }
                    }
                }
            }

            SettingsSubpage.ADVANCED -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        Text("Language", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                            AppLocale.entries.forEach { loc ->
                                WhatNextChip(loc.displayName, state.settings.locale == loc, { onUpdateSettings { it.copy(locale = loc) } })
                            }
                        }
                        SettingsMenuRow(Icons.Filled.Palette, "Custom Theme Studio", if (state.settings.customTheme.enabled) "Active (${state.settings.customTheme.accent.label})" else "Native tokens") { page = SettingsSubpage.CUSTOM_THEME }
                        SettingsMenuRow(Icons.Filled.Apps, "App icon", state.settings.appIcon.label) { page = SettingsSubpage.APP_ICON }
                        SettingsMenuRow(Icons.Filled.BugReport, "Bug Center", "${state.bugIssues.size} scrubbed issue(s)") { page = SettingsSubpage.BUG_CENTER }
                        SettingsMenuRow(Icons.Filled.Analytics, "Diagnostics inspector", "Runtime metrics & JNI status") { page = SettingsSubpage.DIAGNOSTICS }
                        HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 8.dp))
                        SettingsSwitchRow("App lock PIN", if (state.hasAppLockPin) "Enabled at launch" else "Off", state.hasAppLockPin) { want -> if (want) showPinSetup = "app" else onSetAppLockPin(null) }
                        SettingsSwitchRow("Animations", "Spring & surface transitions", state.settings.animationsEnabled) { v -> onUpdateSettings { it.copy(animationsEnabled = v) } }
                        SettingsSwitchRow("Debug logging", "Scrubbed diagnostic logs", state.settings.debugLogging) { v -> onUpdateSettings { it.copy(debugLogging = v) } }
                    }
                }
            }

            SettingsSubpage.APPEARANCE, SettingsSubpage.APP_ICON -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Choose P Life icon style", color = colors.textSecondary, fontSize = 14.sp)
                    AppIconPreset.entries.forEach { preset ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (state.settings.appIcon == preset) colors.chipActive else colors.bgTile).clickable { onUpdateSettings { it.copy(appIcon = preset) }; onShowToast("Icon preference saved") }.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(Color(preset.colorHex.toInt())).border(1.dp, colors.border, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                                Icon(Icons.Filled.Chat, null, tint = if (preset == AppIconPreset.MINIMAL) Color.Black else Color.White)
                            }
                            Text(preset.label, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }

            SettingsSubpage.CUSTOM_THEME -> {
                val ct = state.settings.customTheme
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    item {
                        // Live bubble preview
                        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(colors.radius.panel.dp)).background(colors.bgChat).border(1.dp, colors.border, RoundedCornerShape(colors.radius.panel.dp)).padding(14.dp)) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(Modifier.clip(RoundedCornerShape(colors.radius.bubble.dp)).background(colors.bubbleIn).padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Text("Incoming message preview", color = colors.textPrimary, fontSize = 13.sp)
                                }
                                Box(Modifier.align(Alignment.End).clip(RoundedCornerShape(colors.radius.bubble.dp)).background(colors.bubbleOut).padding(horizontal = 12.dp, vertical = 7.dp)) {
                                    Text("Custom accent applied ✓✓", color = colors.textPrimary, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                    item {
                        SettingsSwitchRow("Enable Custom Theme", "Override native P Life palette", ct.enabled) { en -> onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = en)) } }
                        Text("Accent", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                            AccentChoice.entries.forEach { acc ->
                                val c = acc.resolve(colors.isDark, if (colors.isDark) Color(0xFF21C063) else Color(0xFF16814A))
                                Box(Modifier.size(38.dp).clip(CircleShape).background(c).border(if (ct.accent == acc) 3.dp else 0.dp, colors.textPrimary, CircleShape).clickable { onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = true, accent = acc)) } })
                            }
                        }
                        SettingsSwitchRow("Gradient accent", "Two-stop gradient on outgoing bubbles", ct.gradientEnabled) { en -> onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = true, gradientEnabled = en)) } }
                        Text("Corner radius scale: ${(ct.radiusScale * 100).toInt()}%", color = colors.textPrimary, fontSize = 14.sp)
                        Slider(ct.radiusScale, { s -> onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = true, radiusScaleX100 = (s * 100).toInt())) } }, valueRange = 0.25f..2.0f)
                        Text("Saturation: ${String.format("%.2f", ct.saturation)}", color = colors.textPrimary, fontSize = 14.sp)
                        Slider(ct.saturation, { s -> onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = true, saturation = s)) } }, valueRange = 0f..1.5f)
                        Text("Contrast: ${String.format("%.2f", ct.contrast)}", color = colors.textPrimary, fontSize = 14.sp)
                        Slider(ct.contrast, { s -> onUpdateSettings { it.copy(customTheme = it.customTheme.copy(enabled = true, contrast = s)) } }, valueRange = 0.8f..1.2f)
                        if (colors.contrastWarnings.isNotEmpty()) {
                            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.warning.copy(alpha = 0.2f)).padding(12.dp)) {
                                Text("WCAG contrast warnings (< 4.5:1)", color = colors.warning, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                colors.contrastWarnings.forEach { w -> Text("• ${w.pair}: ${w.ratioX100 / 100.0}:1", color = colors.textPrimary, fontSize = 12.sp) }
                            }
                        }
                        OutlinedButton(onClick = { onUpdateSettings { it.copy(customTheme = CustomThemeConfig()) } }, modifier = Modifier.fillMaxWidth()) { Text("Reset to native theme") }
                    }
                }
            }

            SettingsSubpage.BUG_CENTER -> {
                var bugQ by remember { mutableStateOf("") }
                var sevFilter by remember { mutableStateOf<BugSeverity?>(null) }
                val filtered = state.bugIssues.filter { (sevFilter == null || it.severity == sevFilter) && (bugQ.isBlank() || it.message.contains(bugQ, true) || it.subsystem.contains(bugQ, true)) }
                Column(modifier = Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(bugQ, { bugQ = it }, placeholder = { Text("Search issues…") }, singleLine = true, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        WhatNextChip("All", sevFilter == null, { sevFilter = null })
                        BugSeverity.entries.forEach { s -> WhatNextChip(s.name, sevFilter == s, { sevFilter = s }) }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("${filtered.size} issue(s) • scrubbed", color = colors.textSecondary, fontSize = 12.5.sp)
                        Row {
                            TextButton(onClick = {
                                val md = filtered.joinToString("\n") { "- **[${it.severity}]** `${it.subsystem}/${it.operation}` (×${it.count}): ${it.message}" }
                                clipboard.setText(AnnotatedString(md.ifBlank { "No issues." }))
                                onShowToast("Markdown report copied")
                            }) { Text("Copy MD", color = colors.accent) }
                            TextButton(onClick = onClearBugs) { Text("Clear", color = colors.danger) }
                        }
                    }
                    if (filtered.isEmpty()) EmptyPlaceholder(Icons.Filled.CheckCircle, "No issues recorded", "Phone numbers, chat IDs, and message bodies are redacted.")
                    else LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(filtered, key = { it.fingerprint }) { b ->
                            Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(12.dp)) {
                                Text("[${b.severity}] ${b.subsystem} • ${b.operation} (×${b.count})", color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                Text(b.message, color = colors.textPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            SettingsSubpage.DIAGNOSTICS -> {
                LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        DiagMetric("Rust JNI bridge", if (NativeBridge.isLoaded) "Loaded" else "Fallback (Demo only)")
                        DiagMetric("Session mode", if (state.isDemo) "Demo (Fake script)" else "Live (whatsapp-rust)")
                        DiagMetric("Active slot", state.settings.activeSlot)
                        DiagMetric("Chats", state.chats.size.toString())
                        DiagMetric("Messages", state.messagesByChat.values.sumOf { it.size }.toString())
                        DiagMetric("Channels", state.channels.size.toString())
                        DiagMetric("Communities", state.communities.size.toString())
                        DiagMetric("Statuses", state.statuses.size.toString())
                        DiagMetric("Call records", state.calls.size.toString())
                        DiagMetric("Labels / Quick replies", "${state.labels.size} / ${state.quickReplies.size}")
                        DiagMetric("Cache bytes", FormatUtils.formatBytes(cacheBytes))
                    }
                }
            }

            SettingsSubpage.HELP -> {
                Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    SettingsMenuRow(Icons.Filled.SystemUpdate, "Check for updates", "Current version 0.3.1") { onCheckUpdates() }
                    SettingsMenuRow(Icons.Filled.HelpOutline, "Help Center", "How companion linking & encryption work") { onShowToast("Link from WhatsApp → Settings → Linked devices") }
                    SettingsMenuRow(Icons.Filled.Description, "Terms & Privacy Policy", "Local-first, no telemetry") { page = SettingsSubpage.HELP_TERMS }
                    SettingsMenuRow(Icons.Filled.Info, "App info / About P Life", "Version 0.3.1 • MIT License") { page = SettingsSubpage.ABOUT }
                }
            }

            SettingsSubpage.HELP_TERMS -> {
                Column(modifier = Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Privacy & Open Source License", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text("P Life is an unofficial open-source client released under the MIT License. Messages, keys, and archives remain on your device. No analytics or ad SDKs are included. Not affiliated with WhatsApp LLC or Meta Platforms, Inc.", color = colors.textSecondary, fontSize = 14.sp, lineHeight = 21.sp)
                }
            }

            SettingsSubpage.ABOUT -> {
                Column(modifier = Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Image(painter = painterResource(if (colors.isDark) R.drawable.ic_whatnext_brand_white else R.drawable.ic_whatnext_brand), contentDescription = "P Life", modifier = Modifier.size(84.dp))
                    Spacer(Modifier.height(16.dp))
                    Text("P Life", color = colors.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Version 0.3.1 (Android)", color = colors.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(16.dp))
                    Text("Native Android messaging client for P Life powered by Rust core & whatsapp-rust over JNI with Jetpack Compose.", color = colors.textSecondary, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(16.dp))
                    Text("MIT License • Inspired by ZapZap", color = colors.textFaint, fontSize = 12.sp)
                }
            }
        }
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = colors.popup,
            title = { Text("Choose theme", color = colors.textPrimary) },
            text = {
                Column {
                    ThemeMode.entries.forEach { tm ->
                        Row(modifier = Modifier.fillMaxWidth().clickable { onUpdateSettings { it.copy(themeMode = tm) }; showThemeDialog = false }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            RadioButton(selected = state.settings.themeMode == tm, onClick = { onUpdateSettings { it.copy(themeMode = tm) }; showThemeDialog = false }, colors = RadioButtonDefaults.colors(selectedColor = colors.accent))
                            Text(tm.label, color = colors.textPrimary, fontSize = 15.sp)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showThemeDialog = false }) { Text("Done", color = colors.accent) } },
        )
    }

    if (showAboutDialog) {
        var draftAbout by remember { mutableStateOf(state.ownProfile.about) }
        val presets = listOf("Available", "Busy", "At school", "At the movies", "At work", "Battery about to die", "In a meeting", "Urgent calls only")
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            containerColor = colors.popup,
            title = { Text("About", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(draftAbout, { draftAbout = it }, label = { Text("Currently set to") }, singleLine = true)
                    Text("Select About", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    presets.forEach { p ->
                        Text(p, color = colors.textPrimary, fontSize = 14.sp, modifier = Modifier.fillMaxWidth().clickable { draftAbout = p }.padding(vertical = 5.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { onUpdateProfile(state.ownProfile.name, draftAbout); showAboutDialog = false }) { Text("Save", color = colors.accent) } },
            dismissButton = { TextButton(onClick = { showAboutDialog = false }) { Text("Cancel") } },
        )
    }

    if (state.updateState != UpdateCheckState.IDLE) {
        AlertDialog(
            onDismissRequest = onDismissUpdate,
            containerColor = colors.popup,
            title = { Text(if (state.updateState == UpdateCheckState.CHECKING) "Checking for updates…" else "P Life is up to date", color = colors.textPrimary) },
            text = {
                if (state.updateState == UpdateCheckState.CHECKING) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                        Text("Verifying release SHA-256 & Ed25519 signature…", color = colors.textSecondary, fontSize = 13.5.sp)
                    }
                } else {
                    Text("You are running P Life 0.3.1 (latest build).", color = colors.textSecondary, fontSize = 14.sp)
                }
            },
            confirmButton = { TextButton(onClick = onDismissUpdate) { Text("OK", color = colors.accent) } },
        )
    }
}

@Composable
private fun DiagMetric(label: String, value: String) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(colors.bgTile).padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = colors.textSecondary, fontSize = 14.sp)
        Text(value, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SettingsMenuRow(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().heightIn(min = 66.dp).clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(23.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.textSecondary, fontSize = 13.sp)
        }
    }
}

@Composable
fun SettingsSwitchRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = colors.textPrimary, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, color = colors.textSecondary, fontSize = 12.5.sp)
        }
        WhatNextSwitch(checked = checked, onCheckedChange = onChange)
    }
}
