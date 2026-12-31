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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.contacts.ContactsDirectoryScreen
import com.whatnext.android.data.WhatNextRepository
import com.whatnext.android.i18n.WhatNextStrings
import com.whatnext.android.model.*
import com.whatnext.android.privacy.PrivacyDashboardScreen
import com.whatnext.android.studio.engine.StudioProjectDb
import com.whatnext.android.studio.model.*
import com.whatnext.android.studio.ui.PhotoEditorScreen
import com.whatnext.android.studio.ui.StudioHomeScreen
import com.whatnext.android.studio.ui.VideoEditorScreen
import com.whatnext.android.tools.SmartMediaToolsEngine
import com.whatnext.android.tools.SmartToolsScreen
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.WhatNextAvatar
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.ui.theme.ThemeMode
import androidx.compose.ui.platform.LocalContext
import android.net.Uri
import kotlinx.coroutines.delay
import java.io.File

private sealed interface OverlayRoute {
    data object None : OverlayRoute
    data class Conversation(val chatJid: String) : OverlayRoute
    data class ChatInfo(val chatJid: String) : OverlayRoute
    data object Settings : OverlayRoute
    data class Business(val initial: BusinessPage, val businessJid: String? = null) : OverlayRoute
    data object Archived : OverlayRoute
    data object Locked : OverlayRoute
    data class NewChat(val initial: NewChatSubpage = NewChatSubpage.PICKER) : OverlayRoute
    data object GlobalSearch : OverlayRoute
    data object Contacts : OverlayRoute
    data object PrivacyDashboard : OverlayRoute
    data object Communities : OverlayRoute
    data class VideoEditor(val project: StudioProject) : OverlayRoute
    data class PhotoEditor(val project: StudioProject) : OverlayRoute
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShell(repo: WhatNextRepository, state: AppState) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    var route by remember { mutableStateOf<OverlayRoute>(OverlayRoute.None) }
    var showAccountSheet by remember { mutableStateOf(false) }

    val studioDb = remember(context) { StudioProjectDb(context) }
    var studioProjects by remember { mutableStateOf(runCatching { studioDb.loadAllProjects() }.getOrDefault(emptyList())) }
    var studioExports by remember { mutableStateOf(runCatching { studioDb.loadExports() }.getOrDefault(emptyList())) }
    var recoveryProject by remember { mutableStateOf(runCatching { studioDb.findCrashRecoveryProject() }.getOrNull()) }

    fun refreshStudio() {
        studioProjects = runCatching { studioDb.loadAllProjects() }.getOrDefault(emptyList())
        studioExports = runCatching { studioDb.loadExports() }.getOrDefault(emptyList())
    }

    fun openFileInStudio(file: File, isVideo: Boolean) {
        val uri = Uri.fromFile(file).toString()
        val info = SmartMediaToolsEngine.inspectMedia(context, file.absolutePath, file.name)
        val project = if (isVideo) {
            val dur = info.durationMs.takeIf { it > 0L } ?: 5000L
            val proj = StudioProject(
                name = file.nameWithoutExtension.take(24),
                type = StudioProjectType.WHATSAPP_STATUS,
                aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
            )
            val mainTrk = proj.tracks.first().id
            proj.copy(
                clips = listOf(
                    TimelineClip(
                        trackId = mainTrk,
                        mediaUri = uri,
                        label = file.name.take(18),
                        isVideo = true,
                        sourceOutMs = dur,
                        sourceDurationMs = dur,
                        mediaWidth = info.width,
                        mediaHeight = info.height,
                        fileSizeBytes = file.length(),
                        mimeType = "video/mp4",
                    ),
                ),
            )
        } else {
            val proj = StudioProject(
                name = file.nameWithoutExtension.take(24),
                type = StudioProjectType.PHOTO,
                aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
            )
            val imgTrk = proj.tracks.first().id
            proj.copy(clips = listOf(TimelineClip(trackId = imgTrk, mediaUri = uri, label = file.name.take(18), isImage = true)))
        }
        studioDb.saveProject(project)
        refreshStudio()
        route = if (isVideo) OverlayRoute.VideoEditor(project) else OverlayRoute.PhotoEditor(project)
    }

    LaunchedEffect(state.toastMessage) {
        if (state.toastMessage != null) {
            delay(2600L)
            repo.clearToast()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(colors.bgPanel).systemBarsPadding()) {
        when (val r = route) {
            is OverlayRoute.Conversation -> {
                val chat = state.chats.firstOrNull { it.jid == r.chatJid }
                    ?: state.channels.firstOrNull { it.jid == r.chatJid }?.let {
                        Chat(it.jid, it.name, ChatKind.CHANNEL, "${it.followers} followers", it.lastPost, verified = it.verified)
                    }
                    ?: Chat(r.chatJid, r.chatJid.substringBefore('@'), ChatKind.DM)
                LaunchedEffect(r.chatJid) {
                    repo.onOpenConversation(chat.jid, chat.kind)
                }
                DisposableEffect(r.chatJid) {
                    repo.setActiveOpenChat(r.chatJid)
                    onDispose { repo.setActiveOpenChat(null) }
                }
                ConversationScreen(
                    chat = chat,
                    state = state,
                    onBack = { route = OverlayRoute.None },
                    onOpenInfo = { route = OverlayRoute.ChatInfo(chat.jid) },
                    onStartCall = { video -> repo.startCall(chat.jid, chat.title, video) },
                    onSendText = { text, q -> repo.sendText(chat.jid, text, q) },
                    onSendMedia = { kind, bytes, mime, cap, fn, sec, vo -> repo.sendMedia(chat.jid, kind, bytes, mime, cap, fn, null, sec, vo) },
                    onSendLocation = { name, lat, lng -> repo.sendLocation(chat.jid, name, lat, lng) },
                    onSendContact = { n, p -> repo.sendContact(chat.jid, n, p) },
                    onCreatePoll = { q, opts, mult -> repo.createPoll(chat.jid, q, opts, mult) },
                    onVotePoll = { mid, idx -> repo.votePoll(chat.jid, mid, idx) },
                    onCreateEvent = { n, d, st, loc, vc -> repo.createEvent(chat.jid, n, d, st, loc, vc) },
                    onRsvpEvent = { mid, rsvp -> repo.respondEvent(chat.jid, mid, rsvp) },
                    onInteractiveAnswer = { msg, btn -> repo.sendInteractiveAnswer(chat.jid, msg, btn.id, btn.text, btn.index, false) },
                    onReact = { msg, e -> repo.toggleReaction(chat.jid, msg, e) },
                    onEditMessage = { mid, body -> repo.editMessage(chat.jid, mid, body) },
                    onRevokeMessage = { msg -> repo.revokeMessage(chat.jid, msg) },
                    onDeleteForMe = { msg -> repo.deleteMessageForMe(chat.jid, msg) },
                    onToggleStar = { msg -> repo.toggleStar(chat.jid, msg) },
                    onTogglePinMessage = { msg, dur -> repo.togglePinMessage(chat.jid, msg, dur) },
                    onForward = { msg, to -> repo.forwardMessage(chat.jid, msg, to) },
                    onSaveDraft = { d -> repo.saveDraft(chat.jid, d) },
                    onClearChat = { repo.clearChat(chat.jid) },
                    onFollowChannel = { ch -> repo.followChannel(ch) },
                    onShowToast = { repo.showToast(it) },
                    onRequestMediaDownload = { msg -> repo.requestMediaDownload(chat.jid, msg) },
                    onLoadOlderMessages = { repo.loadOlderMessages(chat.jid) },
                )
            }

            is OverlayRoute.ChatInfo -> {
                val chat = state.chats.firstOrNull { it.jid == r.chatJid }
                    ?: Chat(r.chatJid, r.chatJid.substringBefore('@'), ChatKind.DM)
                LaunchedEffect(chat.jid) {
                    if (chat.kind == ChatKind.GROUP) repo.loadGroupDetails(chat.jid)
                    else if (chat.kind == ChatKind.DM) repo.loadContactOrBusinessInfo(chat.jid)
                }
                ChatInfoScreen(
                    chat = chat,
                    state = state,
                    onBack = { route = OverlayRoute.Conversation(r.chatJid) },
                    onStartCall = { video -> repo.startCall(chat.jid, chat.title, video) },
                    onToggleMute = { repo.toggleChatMute(chat.jid) },
                    onToggleBlock = { repo.toggleChatBlock(chat.jid) },
                    onToggleLock = { repo.toggleChatLock(chat.jid) },
                    onToggleFavorite = { repo.toggleChatFavorite(chat.jid) },
                    onSetDisappearing = { secs -> repo.setDisappearingTimer(chat.jid, secs) },
                    onUpdateGroupPermissions = { p -> repo.updateGroupPermissions(chat.jid, p) },
                    onAddParticipants = { jids -> repo.addGroupParticipants(chat.jid, jids) },
                    onReviewJoinRequest = { jid, ok -> repo.reviewJoinRequest(chat.jid, jid, ok) },
                    onResetInviteLink = { repo.resetGroupInviteLink(chat.jid) },
                    onUpdateChannelInfo = { n, d -> repo.updateChannelInfo(chat.jid, n, d) },
                    onOpenBusinessCatalog = { bizJid -> route = OverlayRoute.Business(BusinessPage.CATALOG, bizJid) },
                    onDeleteOrLeave = { repo.deleteChat(chat.jid); route = OverlayRoute.None },
                    onUnfollowChannel = { jid -> repo.unfollowChannel(jid); route = OverlayRoute.None },
                    onShowToast = { repo.showToast(it) },
                )
            }

            is OverlayRoute.Business -> {
                BusinessScreens(
                    state = state,
                    initialPage = r.initial,
                    businessJid = r.businessJid ?: state.businessCatalogs.keys.firstOrNull() ?: "6289876543210@s.whatsapp.net",
                    onBack = { route = OverlayRoute.None },
                    onOpenChat = { jid -> route = OverlayRoute.Conversation(jid) },
                    onUpdateSettings = repo::updateSettings,
                    onUpdateOwnBusinessProfile = repo::updateOwnBusinessProfile,
                    onAddToCart = repo::addToCart,
                    onSetCartQuantity = repo::setCartQuantity,
                    onSubmitCartOrder = repo::submitCartOrder,
                    onSaveLabel = repo::saveLabel,
                    onDeleteLabel = repo::deleteLabel,
                    onCreateCustomList = repo::createCustomList,
                    onSaveQuickReply = repo::saveQuickReply,
                    onDeleteQuickReply = repo::deleteQuickReply,
                    onFilterChatsByLabel = { lblId ->
                        repo.setSelectedLabel(lblId)
                        repo.setTab(MainTab.CHATS)
                        route = OverlayRoute.None
                    },
                    onShowToast = repo::showToast,
                )
            }

            is OverlayRoute.Settings -> {
                SettingsScreen(
                    state = state,
                    storageBreakdown = repo.computeStorageBreakdown(),
                    cacheBytes = repo.calculateCacheBytes(),
                    onBack = { route = OverlayRoute.None },
                    onOpenBusinessTools = { route = OverlayRoute.Business(BusinessPage.TOOLS) },
                    onUpdateSettings = repo::updateSettings,
                    onUpdateProfile = repo::updateOwnProfile,
                    onToggleBlock = repo::toggleChatBlock,
                    onSwitchSlot = { slot -> repo.switchAccountSlot(slot); route = OverlayRoute.None },
                    onLogoutOrExitDemo = { repo.exitDemoOrLogout(); route = OverlayRoute.None },
                    onSetAppLockPin = repo::setAppLockPin,
                    onSetChatLockPin = repo::setChatLockPin,
                    onClearCache = repo::clearCache,
                    onCheckUpdates = repo::checkForUpdates,
                    onDismissUpdate = repo::dismissUpdateState,
                    onClearBugs = repo::clearBugIssues,
                    onShowToast = repo::showToast,
                )
            }

            is OverlayRoute.Archived -> {
                val archived = state.chats.filter { it.archived && !it.locked && it.kind != ChatKind.CHANNEL }
                SimpleChatListPage(WhatNextStrings.t("nav.archived", state.settings.locale), archived, { route = OverlayRoute.None }) { jid ->
                    repo.markChatRead(jid)
                    route = OverlayRoute.Conversation(jid)
                }
            }

            is OverlayRoute.Locked -> {
                val locked = state.chats.filter { it.locked }
                SimpleChatListPage(WhatNextStrings.t("nav.locked", state.settings.locale), locked, { route = OverlayRoute.None }) { jid ->
                    repo.markChatRead(jid)
                    route = OverlayRoute.Conversation(jid)
                }
            }

            is OverlayRoute.NewChat -> {
                NewChatFlowScreen(
                    state = state,
                    initialPage = r.initial,
                    onBack = { route = OverlayRoute.None },
                    onOpenDirect = { name, phone ->
                        val jid = repo.openOrCreateDirectChat(name, phone)
                        route = OverlayRoute.Conversation(jid)
                    },
                    onCreateGroup = { name, members ->
                        repo.createGroup(name, members)
                        route = OverlayRoute.None
                    },
                    onCreateBroadcast = repo::createBroadcastList,
                    onDeleteBroadcast = repo::deleteBroadcastList,
                    onOpenChat = { jid -> route = OverlayRoute.Conversation(jid) },
                    onOpenCommunities = { repo.setTab(MainTab.COMMUNITIES); route = OverlayRoute.None },
                )
            }

            is OverlayRoute.GlobalSearch -> {
                GlobalSearchScreen(
                    state = state,
                    onBack = { route = OverlayRoute.None },
                    onOpenChat = { jid ->
                        repo.markChatRead(jid)
                        route = OverlayRoute.Conversation(jid)
                    },
                    onAddRecent = repo::addRecentSearch,
                    onRemoveRecent = repo::removeRecentSearch,
                    onClearRecent = repo::clearRecentSearches,
                )
            }

            is OverlayRoute.Contacts -> {
                ContactsDirectoryScreen(
                    state = state,
                    onBack = { route = OverlayRoute.None },
                    onOpenChat = { jid -> repo.markChatRead(jid); route = OverlayRoute.Conversation(jid) },
                    onStartCall = repo::startCall,
                    onChangeNameFormat = { fmt -> repo.updateSettings { it.copy(contactNameFormat = fmt) } },
                    onSetCustomName = repo::setCustomContactName,
                )
            }

            is OverlayRoute.PrivacyDashboard -> {
                PrivacyDashboardScreen(
                    state = state,
                    onBack = { route = OverlayRoute.None },
                    onOpenChat = { jid -> repo.markChatRead(jid); route = OverlayRoute.Conversation(jid) },
                    onSetWhatsAppPrivacy = repo::setWhatsAppPrivacy,
                    onSetBroadcastOwnPresence = repo::setBroadcastOwnPresence,
                    onUpdateSettings = repo::updateSettings,
                    onRequestSetPin = { route = OverlayRoute.Settings },
                    onLockNow = { repo.lockAppNow(); route = OverlayRoute.None },
                    onShowToast = repo::showToast,
                )
            }

            is OverlayRoute.Communities -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(modifier = Modifier.fillMaxWidth().height(50.dp).background(colors.bgPanel).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = { route = OverlayRoute.None }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.textPrimary) }
                        Text("Communities", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    CommunitiesTab(
                        state = state,
                        onOpenGroup = { jid -> route = OverlayRoute.Conversation(jid) },
                        onCreateCommunity = repo::createCommunity,
                        onAddSubgroup = repo::addCommunitySubgroup,
                        onLeaveCommunity = repo::leaveCommunity,
                        onJoinViaLink = repo::joinCommunityByLink,
                        onShowToast = repo::showToast,
                    )
                }
            }

            is OverlayRoute.VideoEditor -> {
                VideoEditorScreen(
                    initialProject = r.project,
                    onBack = { refreshStudio(); route = OverlayRoute.None },
                    onSaveProject = { p -> studioDb.saveProject(p); refreshStudio() },
                    onExportRecorded = { rec -> studioDb.recordExport(rec); refreshStudio() },
                    onShowToast = repo::showToast,
                )
            }

            is OverlayRoute.PhotoEditor -> {
                PhotoEditorScreen(
                    initialProject = r.project,
                    onBack = { refreshStudio(); route = OverlayRoute.None },
                    onSaveProject = { p -> studioDb.saveProject(p); refreshStudio() },
                    onExportRecorded = { rec -> studioDb.recordExport(rec); refreshStudio() },
                    onShowToast = repo::showToast,
                )
            }

            is OverlayRoute.None -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        when (state.currentTab) {
                            MainTab.CHATS -> ChatsTab(
                                state = state,
                                onOpenChat = { jid -> repo.markChatRead(jid); route = OverlayRoute.Conversation(jid) },
                                onOpenArchived = { route = OverlayRoute.Archived },
                                onOpenLocked = { route = OverlayRoute.Locked },
                                onOpenNewChat = { route = OverlayRoute.NewChat(NewChatSubpage.PICKER) },
                                onOpenNewGroup = { route = OverlayRoute.NewChat(NewChatSubpage.GROUP_PARTICIPANTS) },
                                onOpenBroadcasts = { route = OverlayRoute.NewChat(NewChatSubpage.BROADCAST_LISTS) },
                                onOpenStarred = { route = OverlayRoute.NewChat(NewChatSubpage.STARRED_ALL) },
                                onOpenBusinessTools = { route = OverlayRoute.Business(BusinessPage.TOOLS) },
                                onOpenPayments = { route = OverlayRoute.Business(BusinessPage.PAYMENTS) },
                                onOpenSettings = { route = OverlayRoute.Settings },
                                onOpenAccountMenu = { showAccountSheet = true },
                                onOpenGlobalSearch = { route = OverlayRoute.GlobalSearch },
                                onOpenContacts = { route = OverlayRoute.Contacts },
                                onOpenCommunities = { route = OverlayRoute.Communities },
                                onOpenPrivacyDashboard = { route = OverlayRoute.PrivacyDashboard },
                                onConnectLiveWhatsapp = { repo.switchToLiveWhatsappConnect() },
                                onRefreshSync = repo::refreshSync,
                                onFilterChange = repo::setChatFilter,
                                onLabelSelect = repo::setSelectedLabel,
                                onSearchChange = repo::setSearchQuery,
                                onTogglePin = repo::toggleChatPin,
                                onToggleArchive = repo::toggleChatArchive,
                                onToggleMute = repo::toggleChatMute,
                                onToggleFavorite = repo::toggleChatFavorite,
                                onToggleLock = repo::toggleChatLock,
                                onToggleRead = { c -> if (c.unreadCount > 0) repo.markChatRead(c.jid) },
                                onToggleLabelOnChat = repo::toggleChatLabel,
                                onClearChat = { jid -> repo.clearChat(jid) },
                                onDeleteChat = { jid -> repo.deleteChat(jid) },
                            )
                            MainTab.UPDATES -> UpdatesTab(
                                state = state,
                                onOpenChannel = { jid -> route = OverlayRoute.Conversation(jid) },
                                onFollowChannel = repo::followChannel,
                                onCreateChannel = repo::createChannel,
                                onPostTextStatus = repo::postTextStatus,
                                onPostMediaStatus = repo::postMediaStatus,
                                onMarkStatusSeen = repo::markStatusSeen,
                                onRequestStatusMedia = repo::requestStatusMedia,
                                onToggleStatusHeart = repo::toggleStatusHeart,
                                onReplyStatus = { jid, text -> repo.sendText(jid, text); route = OverlayRoute.Conversation(jid) },
                                onToggleStatusMute = repo::toggleStatusMute,
                                onUpdateStatusPrivacy = { mode -> repo.updateSettings { it.copy(statusAudienceMode = mode) } },
                                onCreateStatusInStudio = {
                                    val proj = StudioProject(
                                        name = "Status ${System.currentTimeMillis() % 10000}",
                                        type = StudioProjectType.WHATSAPP_STATUS,
                                        aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
                                    )
                                    studioDb.saveProject(proj)
                                    refreshStudio()
                                    route = OverlayRoute.VideoEditor(proj)
                                },
                                onOpenMediaInStudio = ::openFileInStudio,
                                onShowToast = repo::showToast,
                            )
                            MainTab.STUDIO -> StudioHomeScreen(
                                projects = studioProjects,
                                crashRecoveryProject = recoveryProject,
                                onCreateStatus = {
                                    val proj = StudioProject(
                                        name = "WhatsApp Status",
                                        type = StudioProjectType.WHATSAPP_STATUS,
                                        aspectRatio = AspectRatioPreset.PORTRAIT_9_16,
                                    )
                                    studioDb.saveProject(proj)
                                    refreshStudio()
                                    route = OverlayRoute.VideoEditor(proj)
                                },
                                onNewVideoProject = {
                                    val proj = StudioProject(name = "Video Project", type = StudioProjectType.VIDEO)
                                    studioDb.saveProject(proj)
                                    refreshStudio()
                                    route = OverlayRoute.VideoEditor(proj)
                                },
                                onNewPhotoProject = {
                                    val proj = StudioProject(name = "Photo Edit", type = StudioProjectType.PHOTO)
                                    studioDb.saveProject(proj)
                                    refreshStudio()
                                    route = OverlayRoute.PhotoEditor(proj)
                                },
                                onNewBlankCanvas = {
                                    val proj = StudioProject(name = "Blank Canvas", type = StudioProjectType.BLANK_CANVAS, aspectRatio = AspectRatioPreset.SQUARE_1_1)
                                    studioDb.saveProject(proj)
                                    refreshStudio()
                                    route = OverlayRoute.VideoEditor(proj)
                                },
                                onOpenProject = { proj ->
                                    route = if (proj.type == StudioProjectType.PHOTO) OverlayRoute.PhotoEditor(proj)
                                    else OverlayRoute.VideoEditor(proj)
                                },
                                onDuplicateProject = { proj -> studioDb.duplicateProject(proj.id); refreshStudio() },
                                onRenameProject = { proj, name -> studioDb.renameProject(proj.id, name); refreshStudio() },
                                onDeleteProject = { proj -> studioDb.deleteProject(proj.id); refreshStudio() },
                                onOpenTools = { repo.setTab(MainTab.TOOLS) },
                                onDismissRecovery = {
                                    recoveryProject?.let { studioDb.saveProject(it.copy(crashDirty = false)) }
                                    recoveryProject = null
                                    refreshStudio()
                                },
                            )
                            MainTab.TOOLS -> SmartToolsScreen(
                                exports = studioExports,
                                onToggleExportFavorite = { rec -> studioDb.toggleExportFavorite(rec.id, !rec.isFavorite); refreshStudio() },
                                onDeleteExport = { rec -> studioDb.deleteExport(rec.id); refreshStudio() },
                                onOpenContacts = { route = OverlayRoute.Contacts },
                                onOpenPrivacyDashboard = { route = OverlayRoute.PrivacyDashboard },
                                onOpenMediaInStudio = ::openFileInStudio,
                                onShowToast = repo::showToast,
                            )
                            MainTab.COMMUNITIES -> CommunitiesTab(
                                state = state,
                                onOpenGroup = { jid -> route = OverlayRoute.Conversation(jid) },
                                onCreateCommunity = repo::createCommunity,
                                onAddSubgroup = repo::addCommunitySubgroup,
                                onLeaveCommunity = repo::leaveCommunity,
                                onJoinViaLink = repo::joinCommunityByLink,
                                onShowToast = repo::showToast,
                            )
                            MainTab.CALLS -> CallsTab(
                                state = state,
                                onStartCall = repo::startCall,
                                onShowToast = repo::showToast,
                            )
                        }
                    }

                    // 5-tab Bottom Navigation Bar: Chats | Updates | Studio | Tools | Calls
                    HorizontalDivider(color = colors.navDivider, thickness = 1.dp)
                    val locale = state.settings.locale
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(68.dp)
                            .background(colors.bgNavBar)
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceAround,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BottomNavItem(Icons.Filled.Chat, WhatNextStrings.t("nav.chats", locale), state.currentTab == MainTab.CHATS, state.totalUnreadChats) { repo.setTab(MainTab.CHATS) }
                        BottomNavItem(Icons.Filled.TrackChanges, WhatNextStrings.t("nav.updates", locale), state.currentTab == MainTab.UPDATES, state.unseenStatusCount) { repo.setTab(MainTab.UPDATES) }
                        BottomNavItem(Icons.Filled.MovieCreation, "Studio", state.currentTab == MainTab.STUDIO, 0) { repo.setTab(MainTab.STUDIO) }
                        BottomNavItem(Icons.Filled.Build, "Tools", state.currentTab == MainTab.TOOLS, 0) { repo.setTab(MainTab.TOOLS) }
                        BottomNavItem(Icons.Filled.Call, WhatNextStrings.t("nav.calls", locale), state.currentTab == MainTab.CALLS, state.missedCallsCount) { repo.setTab(MainTab.CALLS) }
                    }
                }
            }
        }

        state.activeCall?.let { call ->
            ActiveCallOverlay(
                call = call,
                onToggleMute = repo::toggleCallMute,
                onToggleSpeaker = repo::toggleCallSpeaker,
                onToggleCamera = repo::toggleCallCamera,
                onEnd = repo::endCall,
            )
        }

        state.toastMessage?.let { msg ->
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 84.dp, start = 24.dp, end = 24.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(colors.contextMenu)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) {
                Text(msg, color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (showAccountSheet) {
        ModalBottomSheet(onDismissRequest = { showAccountSheet = false }, containerColor = colors.popup) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    WhatNextAvatar(state.ownProfile.name, 0, size = 44.dp, photoB64 = state.ownProfile.photoB64, isOwn = true)
                    Column {
                        Text(state.ownProfile.name, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text("Slot: ${state.settings.activeSlot}" + if (state.isDemo) " • Demo" else "", color = colors.textSecondary, fontSize = 12.5.sp)
                    }
                }
                HorizontalDivider(color = colors.border)
                SheetActionRow(Icons.Filled.Groups, "Communities") { showAccountSheet = false; route = OverlayRoute.Communities }
                SheetActionRow(Icons.Filled.Contacts, "Contacts & Profiles") { showAccountSheet = false; route = OverlayRoute.Contacts }
                SheetActionRow(Icons.Filled.Shield, "Presence & Privacy Dashboard") { showAccountSheet = false; route = OverlayRoute.PrivacyDashboard }
                SheetActionRow(Icons.Filled.Storefront, "Business tools") { showAccountSheet = false; route = OverlayRoute.Business(BusinessPage.TOOLS) }
                SheetActionRow(Icons.Filled.Settings, "Settings") { showAccountSheet = false; route = OverlayRoute.Settings }
                SheetActionRow(if (colors.isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode, if (colors.isDark) "Switch to Light theme" else "Switch to Dark theme") {
                    repo.updateSettings { it.copy(themeMode = if (colors.isDark) ThemeMode.LIGHT else ThemeMode.DARK) }
                    showAccountSheet = false
                }
                if (state.hasAppLockPin) {
                    SheetActionRow(Icons.Filled.Lock, "Lock P Life now") { showAccountSheet = false; repo.lockAppNow() }
                }
                SheetActionRow(Icons.Filled.Logout, if (state.isDemo) "Exit demo session" else "Log out", danger = true) {
                    showAccountSheet = false
                    repo.exitDemoOrLogout()
                }
            }
        }
    }
}

@Composable
private fun BottomNavItem(icon: ImageVector, label: String, selected: Boolean, badge: Int, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = Modifier.width(78.dp).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(30.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(if (selected) colors.chipActive else colors.bgNavBar),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = label, tint = if (selected) colors.navSelectedGlyph else colors.navInactiveInk, modifier = Modifier.size(22.dp))
            }
            if (badge > 0) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .offset(x = (-6).dp, y = (-2).dp)
                        .defaultMinSize(minWidth = 17.dp)
                        .height(17.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.navBadgeBg)
                        .padding(horizontal = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(badge.toString(), color = colors.onAccent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            label,
            color = if (selected) (if (colors.isDark) colors.navSelectedGlyph else colors.textPrimary) else colors.navInactiveInk,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun SimpleChatListPage(title: String, chats: List<Chat>, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(modifier = Modifier.fillMaxSize().background(colors.bgPanel)) {
        Row(modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = colors.textPrimary) }
            Text(title, color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        }
        if (chats.isEmpty()) EmptyPlaceholder(Icons.Filled.Inbox, "No $title")
        else LazyColumn { items(chats, key = { it.jid }) { c -> ChatRowItem(c, onClick = { onOpen(c.jid) }) } }
    }
}
