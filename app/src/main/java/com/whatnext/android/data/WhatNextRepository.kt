package com.whatnext.android.data

import android.content.Context
import android.util.Base64
import com.whatnext.android.bridge.NativeBridge
import com.whatnext.android.contacts.ContactNameResolver
import com.whatnext.android.contacts.DeviceContactsLookup
import com.whatnext.android.model.*
import com.whatnext.android.notifications.PLifeNotificationManager
import com.whatnext.android.service.WhatsAppKeepAliveService
import com.whatnext.android.util.FormatUtils
import com.whatnext.android.util.RichTextParser
import com.whatnext.android.util.StoredLockCode
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Central state repository driving both Live Rust WhatsApp sessions and Demo mode. */
class WhatNextRepository(private val context: Context) {
    private val settingsStore = AppSettingsStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var archiveDb: ArchiveDb
    private var sessionId: Long = 0L
    private var pollJob: Job? = null
    private var pairRequestJob: Job? = null
    private var syncKeepAliveJob: Job? = null
    private val requestedAvatars = mutableSetOf<String>()
    private val mediaRefsByMessage = ConcurrentHashMap<Pair<String, String>, JSONObject>()
    private val activeStatusFetchJobs = ConcurrentHashMap<String, Job>()
    private val _pendingOpenChatJid = MutableStateFlow<String?>(null)
    val pendingOpenChatJid: StateFlow<String?> = _pendingOpenChatJid.asStateFlow()
    private val _pendingOpenTab = MutableStateFlow<MainTab?>(null)
    val pendingOpenTab: StateFlow<MainTab?> = _pendingOpenTab.asStateFlow()
    @Volatile
    private var activeOpenChatJid: String? = null
    @Volatile
    private var lastSyncActivityMs: Long = 0L
    @Volatile
    private var offlineSyncDone: Boolean = false

    fun requestOpenChatFromNotification(chatJid: String) {
        if (chatJid.isNotBlank()) _pendingOpenChatJid.value = chatJid
    }

    fun consumePendingOpenChat(): String? {
        val v = _pendingOpenChatJid.value
        _pendingOpenChatJid.value = null
        return v
    }

    fun requestOpenTabFromNotification(tab: MainTab) {
        _pendingOpenTab.value = tab
    }

    fun consumePendingOpenTab(): MainTab? {
        val v = _pendingOpenTab.value
        _pendingOpenTab.value = null
        return v
    }

    fun syncDeviceContacts() {
        if (!DeviceContactsLookup.hasPermission(context)) return
        scope.launch {
            val map = DeviceContactsLookup.loadNormalizedContactsMap(context)
            if (map.isEmpty()) return@launch
            val dirty = mutableListOf<Chat>()
            _state.update { st ->
                val next = st.chats.map { c ->
                    if (c.kind != ChatKind.DM || c.metaAi) c
                    else {
                        val found = DeviceContactsLookup.lookupNameForJidOrPhone(map, c.jid, c.phoneNumber)
                        if (found != null && found != c.deviceContactName) {
                            val updated = c.copy(deviceContactName = found)
                            dirty += updated
                            updated
                        } else c
                    }
                }
                st.copy(chats = next)
            }
            if (!_state.value.isDemo && dirty.isNotEmpty()) {
                runCatching { archiveDb.runInTransaction { dirty.forEach { archiveDb.upsertChat(it) } } }
            }
        }
    }

    private fun maybeRequestAvatar(jid: String) {
        if (_state.value.isDemo || sessionId == 0L || jid.isBlank()) return
        synchronized(requestedAvatars) {
            if (requestedAvatars.size >= 150 || !requestedAvatars.add(jid)) return
        }
        sendCommand(
            JSONObject()
                .put("type", "FetchAvatar")
                .put("jid", jid)
                .put("community", false)
                .put("generation", 1),
        )
    }

    fun loadGroupDetails(chatJid: String) {
        if (_state.value.isDemo || sessionId == 0L || !chatJid.endsWith("@g.us")) return
        sendCommand(JSONObject().put("type", "FetchGroupMembers").put("chat_jid", chatJid))
        sendCommand(JSONObject().put("type", "FetchGroupInviteLink").put("chat_jid", chatJid).put("reset", false))
    }

    fun loadContactOrBusinessInfo(chatJid: String) {
        if (_state.value.isDemo || sessionId == 0L || chatJid.isBlank()) return
        if (chatJid.endsWith("@g.us") || chatJid.endsWith("@newsletter")) return
        sendCommand(JSONObject().put("type", "FetchContactInfo").put("chat_jid", chatJid))
        sendCommand(JSONObject().put("type", "FetchContactAbout").put("chat_jid", chatJid))
        sendCommand(JSONObject().put("type", "FetchBusinessProfile").put("chat_jid", chatJid))
    }

    fun onOpenConversation(chatJid: String, kind: ChatKind) {
        activeOpenChatJid = chatJid
        markChatRead(chatJid)
        if (_state.value.isDemo || sessionId == 0L) return
        when (kind) {
            ChatKind.CHANNEL -> {
                val chName = _state.value.channels.firstOrNull { it.jid == chatJid }?.name
                    ?: _state.value.chats.firstOrNull { it.jid == chatJid }?.title
                    ?: ""
                sendCommand(JSONObject().put("type", "WatchChannel").put("jid", chatJid))
                sendCommand(JSONObject().put("type", "FetchChannelInfo").put("jid", chatJid))
                sendCommand(
                    JSONObject()
                        .put("type", "FetchChannelHistory")
                        .put("jid", chatJid)
                        .put("channel_name", chName)
                        .put("count", 25),
                )
            }
            ChatKind.DM, ChatKind.GROUP -> {
                sendCommand(JSONObject().put("type", "WarmChatCache").put("chat_jid", chatJid))
                if (kind == ChatKind.DM && _state.value.chats.firstOrNull { it.jid == chatJid }?.photoB64.isNullOrBlank()) {
                    maybeRequestAvatar(chatJid)
                }
            }
            ChatKind.BROADCAST -> {}
        }
    }

    fun loadOlderMessages(chatJid: String) {
        if (_state.value.isDemo || _state.value.isLocalOnly || sessionId == 0L) return
        if (chatJid in _state.value.loadingHistoryChats) return
        val oldest = _state.value.messagesByChat[chatJid]?.minByOrNull { it.timestamp } ?: return
        _state.update { it.copy(loadingHistoryChats = it.loadingHistoryChats + chatJid) }
        sendCommand(
            JSONObject()
                .put("type", "FetchOlderMessages")
                .put("chat_jid", chatJid)
                .put("oldest_message_id", oldest.id)
                .put("oldest_from_me", oldest.fromMe)
                .put("oldest_timestamp_ms", oldest.timestamp * 1000L),
        )
    }

    fun requestMediaDownload(chatJid: String, msg: Message) {
        if (_state.value.isDemo || sessionId == 0L) return
        val media = msg.content as? MessageContent.Media ?: return
        // Check durable local storage first so cached media opens immediately offline
        val existingPath = MediaPersistenceManager.verifyPath(media.localPath)
            ?: MediaPersistenceManager.findCachedMedia(context, chatJid, msg.id)?.absolutePath
        if (existingPath != null) {
            _state.update { st ->
                val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                    if (m.id == msg.id && m.content is MessageContent.Media) {
                        m.copy(content = m.content.copy(localPath = existingPath, downloadState = MediaDownloadState.CACHED, mediaError = null))
                    } else m
                }
                st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
            }
            return
        }
        if (msg.viewOnce) {
            showToast("View once media is protected by WhatsApp and cannot be downloaded on linked devices.")
            return
        }
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                if (m.id == msg.id && m.content is MessageContent.Media) {
                    m.copy(content = m.content.copy(downloadState = MediaDownloadState.DOWNLOADING, mediaError = null))
                } else m
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        val refs = mediaRefsByMessage[chatJid to msg.id]
            ?: msg.mediaRefJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        when (media.mediaKind) {
            MediaKind.PHOTO -> {
                val cmd = JSONObject()
                    .put("type", "FetchPhoto")
                    .put("chat_jid", chatJid)
                    .put("message_id", msg.id)
                refs?.optJSONObject("photo_ref")?.let { cmd.put("photo_ref", it) }
                sendCommand(cmd)
            }
            MediaKind.VOICE, MediaKind.AUDIO -> {
                val cmd = JSONObject()
                    .put("type", "FetchVoice")
                    .put("chat_jid", chatJid)
                    .put("message_id", msg.id)
                refs?.optJSONObject("voice_ref")?.let { cmd.put("voice_ref", it) }
                sendCommand(cmd)
            }
            MediaKind.VIDEO -> {
                val cmd = JSONObject()
                    .put("type", "FetchVideo")
                    .put("chat_jid", chatJid)
                    .put("message_id", msg.id)
                    .put("view_once", msg.viewOnce)
                refs?.optJSONObject("video_ref")?.let { cmd.put("video_ref", it) }
                sendCommand(cmd)
            }
            MediaKind.STICKER -> {
                val cmd = JSONObject()
                    .put("type", "FetchSticker")
                    .put("chat_jid", chatJid)
                    .put("message_id", msg.id)
                refs?.optJSONObject("sticker_ref")?.let { cmd.put("sticker_ref", it) }
                sendCommand(cmd)
            }
            MediaKind.DOCUMENT -> {
                val cmd = JSONObject()
                    .put("type", "DownloadMedia")
                    .put("chat_jid", chatJid)
                    .put("message_id", msg.id)
                refs?.optJSONObject("document_ref")?.let { cmd.put("document_ref", it) }
                sendCommand(cmd)
            }
        }
    }

    fun triggerPostConnectSync() {
        if (_state.value.isDemo || sessionId == 0L) return
        sendCommand(JSONObject().put("type", "FetchParticipatingCommunities"))
        sendCommand(JSONObject().put("type", "FetchChannels"))
        sendCommand(JSONObject().put("type", "FetchChannelDirectory"))
        sendCommand(JSONObject().put("type", "FetchOwnProfile"))
        sendCommand(JSONObject().put("type", "FetchOwnBusinessProfile"))
        sendCommand(JSONObject().put("type", "FetchBusinessCategories"))
        sendCommand(JSONObject().put("type", "RebuildLabels"))
    }

    fun refreshSync() {
        if (_state.value.isDemo || _state.value.isLocalOnly) return
        if (sessionId == 0L) {
            startLiveSession(connectQr = !_state.value.hasSavedSession)
            showToast("Reconnecting to WhatsApp…")
            return
        }
        lastSyncActivityMs = System.currentTimeMillis()
        _state.update { it.copy(isSyncingHistory = true) }
        WhatsAppKeepAliveService.start(context, "Syncing WhatsApp chats…")
        triggerPostConnectSync()
        val rawJids = _state.value.chats
            .filter { isRawTitle(it.title, it.jid) }
            .map { it.jid }
            .take(100)
        if (rawJids.isNotEmpty()) {
            sendCommand(JSONObject().put("type", "ResolveTitles").put("jids", JSONArray(rawJids)))
        }
        startSyncKeepAliveWatchdog()
        showToast("Refreshing WhatsApp data…")
    }

    private fun startSyncKeepAliveWatchdog() {
        syncKeepAliveJob?.cancel()
        val startedAt = System.currentTimeMillis()
        syncKeepAliveJob = scope.launch {
            while (isActive && System.currentTimeMillis() - startedAt < 90_000L) {
                delay(3_000L)
                val now = System.currentTimeMillis()
                val idleMs = now - lastSyncActivityMs
                val st = _state.value
                val done = (st.syncPercent == 100 && idleMs >= 8_000L) ||
                    (st.chats.isNotEmpty() && idleMs >= 20_000L) ||
                    (offlineSyncDone && idleMs >= 35_000L)
                if (done) {
                    _state.update { it.copy(isSyncingHistory = false, syncPercent = if (it.syncPercent == 100) null else it.syncPercent) }
                    WhatsAppKeepAliveService.stop(context)
                    return@launch
                }
            }
            if (isActive) {
                _state.update { it.copy(isSyncingHistory = false) }
                WhatsAppKeepAliveService.stop(context)
            }
        }
    }

    fun setActiveOpenChat(jid: String?) {
        activeOpenChatJid = jid
    }

    fun hasSavedWhatsappSession(slot: String = _state.value.settings.activeSlot): Boolean {
        val f = File(context.filesDir, "whatnext/accounts/$slot/session.db")
        return settingsStore.isSlotPaired(slot) && f.exists() && f.length() > 0L
    }

    private fun clearUnpairedSessionFiles(slot: String, force: Boolean = false) {
        if (!force) return
        val dir = File(context.filesDir, "whatnext/accounts/$slot")
        listOf("session.db", "session.db-wal", "session.db-shm").forEach { name ->
            runCatching { File(dir, name).delete() }
        }
    }

    fun ensureLiveSessionStarted(connectQr: Boolean = true) {
        if (sessionId == 0L) {
            startLiveSession(connectQr = connectQr)
        }
    }

    fun resetAndStartFreshPairing() {
        val slot = _state.value.settings.activeSlot
        settingsStore.setSlotPaired(slot, false)
        stopSession()
        clearUnpairedSessionFiles(slot, force = true)
        _state.update {
            it.copy(
                hasSavedSession = false,
                isLinked = false,
                isLocalOnly = false,
                isDemo = false,
                isSyncingHistory = false,
                syncPercent = null,
                pairCode = null,
                pairError = null,
                qrPayload = null,
                qrMatrix = null,
                qrReceivedAtMs = 0L,
                qrExpired = false,
                connectionStatusDetail = null,
                connectPhase = ConnectPhase.PHONE,
            )
        }
        startLiveSession(connectQr = false, clearExistingUnpaired = true)
    }

    private val _state: MutableStateFlow<AppState>
    val state: StateFlow<AppState>

    init {
        val loadedSettings = settingsStore.loadSettings()
        val regAccount = settingsStore.loadRegisteredAccount()
        val activeSlot = if (regAccount != null) "phone_${regAccount.first}" else loadedSettings.activeSlot
        val effectiveSettings = loadedSettings.copy(
            activeSlot = activeSlot,
            storedSlots = (loadedSettings.storedSlots + activeSlot).distinct(),
        )
        archiveDb = ArchiveDb(context, activeSlot)
        val hasAppPin = settingsStore.getAppLockCode() != null
        val hasChatPin = settingsStore.getChatLockCode() != null
        val savedLiveSession = hasSavedWhatsappSession(activeSlot)
        val cachedChats = runCatching { archiveDb.loadChats() }.getOrDefault(emptyList())
        val cachedMsgsRaw = runCatching { archiveDb.loadAllMessages() }.getOrDefault(emptyMap())
        val cachedCalls = runCatching { archiveDb.loadCalls() }.getOrDefault(emptyList())
        val cachedLabels = runCatching { archiveDb.loadLabels() }.getOrDefault(emptyList())
        val cachedQuickReplies = runCatching { archiveDb.loadQuickReplies() }.getOrDefault(emptyList())
        val cachedStatusesRaw = runCatching { archiveDb.loadStatuses() }.getOrDefault(emptyList())

        // Verify persisted local media paths & reload persisted media download refs
        val cachedMsgs = cachedMsgsRaw.mapValues { (chatJid, list) ->
            list.map { m ->
                m.mediaRefJson?.let { raw ->
                    runCatching { JSONObject(raw) }.getOrNull()?.let { mediaRefsByMessage[chatJid to m.id] = it }
                }
                val mc = m.content as? MessageContent.Media
                if (mc != null) {
                    val verified = MediaPersistenceManager.verifyPath(mc.localPath)
                        ?: MediaPersistenceManager.findCachedMedia(context, chatJid, m.id)?.absolutePath
                    if (verified != null) m.copy(content = mc.copy(localPath = verified, downloadState = MediaDownloadState.CACHED))
                    else if (mc.localPath != null) m.copy(content = mc.copy(localPath = null, downloadState = MediaDownloadState.NONE))
                    else m
                } else m
            }
        }
        val cachedStatuses = cachedStatusesRaw.map { st ->
            st.mediaRefJson?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()?.let { mediaRefsByMessage[STATUS_BROADCAST_JID to st.id] = it }
            }
            val verified = MediaPersistenceManager.verifyPath(st.localPath)
                ?: MediaPersistenceManager.findCachedMedia(context, STATUS_BROADCAST_JID, st.id)?.absolutePath
            when {
                verified != null -> st.copy(localPath = verified, mediaState = MediaDownloadState.CACHED, mediaLoading = false)
                !st.thumbnailB64.isNullOrBlank() -> st.copy(localPath = null, mediaState = MediaDownloadState.PREVIEW_ONLY, mediaLoading = false)
                else -> st.copy(localPath = null, mediaLoading = false)
            }
        }
        PLifeNotificationManager.ensureChannels(context)
        val initial = when {
            regAccount != null && !savedLiveSession -> {
                val (phone, name, about) = regAccount
                val selfJid = "$phone@s.whatsapp.net"
                val chats = if (cachedChats.isNotEmpty()) cachedChats else listOf(
                    Chat(
                        jid = selfJid,
                        title = name,
                        kind = ChatKind.DM,
                        subtitle = "+$phone",
                        preview = "Message yourself on P Life",
                        timestamp = System.currentTimeMillis() / 1000L,
                        own = true,
                        avatarSeed = FormatUtils.avatarSeedForJid(selfJid),
                    ),
                )
                AppState(
                    isLinked = true,
                    isLocalOnly = true,
                    isDemo = false,
                    hasSavedSession = false,
                    connectionBanner = ConnectionBannerState.ONLINE,
                    isAppLocked = hasAppPin,
                    hasAppLockPin = hasAppPin,
                    hasChatLockPin = hasChatPin,
                    settings = effectiveSettings,
                    ownProfile = OwnProfileState(name = name, jid = selfJid, about = about),
                    chats = chats,
                    messagesByChat = cachedMsgs,
                    statuses = cachedStatuses,
                    calls = cachedCalls,
                    labels = cachedLabels,
                    quickReplies = cachedQuickReplies,
                    bugIssues = settingsStore.loadBugIssues(),
                )
            }
            savedLiveSession -> AppState(
                isLinked = true,
                isLocalOnly = false,
                isDemo = false,
                hasSavedSession = true,
                connectionBanner = ConnectionBannerState.RECONNECTING,
                isAppLocked = hasAppPin,
                hasAppLockPin = hasAppPin,
                hasChatLockPin = hasChatPin,
                settings = effectiveSettings,
                chats = cachedChats,
                messagesByChat = cachedMsgs,
                statuses = cachedStatuses,
                calls = cachedCalls,
                labels = cachedLabels,
                quickReplies = cachedQuickReplies,
                bugIssues = settingsStore.loadBugIssues(),
            )
            else -> AppState(
                isLinked = false,
                isLocalOnly = false,
                hasSavedSession = false,
                isAppLocked = hasAppPin,
                hasAppLockPin = hasAppPin,
                hasChatLockPin = hasChatPin,
                settings = effectiveSettings,
                chats = cachedChats,
                messagesByChat = cachedMsgs,
                statuses = cachedStatuses,
                calls = cachedCalls,
                labels = cachedLabels,
                quickReplies = cachedQuickReplies,
                bugIssues = settingsStore.loadBugIssues(),
            )
        }
        _state = MutableStateFlow(initial)
        state = _state.asStateFlow()
        syncDeviceContacts()
    }

    fun switchToLiveWhatsappConnect() {
        settingsStore.clearRegisteredAccount()
        stopSession()
        _state.update {
            it.copy(
                isLinked = false,
                isLocalOnly = false,
                isDemo = false,
                hasSavedSession = hasSavedWhatsappSession(it.settings.activeSlot),
                connectPhase = ConnectPhase.PHONE,
                pairCode = null,
                pairError = null,
                isRequestingPairCode = false,
                startError = null,
            )
        }
        startLiveSession(connectQr = false)
    }

    fun startLiveSession(connectQr: Boolean = true, clearExistingUnpaired: Boolean = false) {
        stopSession()
        val s = _state.value.settings
        if (!NativeBridge.isLoaded) {
            _state.update {
                it.copy(
                    isDemo = false,
                    isLocalOnly = false,
                    isRequestingPairCode = false,
                    connectPhase = ConnectPhase.FAILED,
                    startError = "Native Rust WhatsApp library (libwhatnext_android.so) failed to load on this ABI.",
                )
            }
            recordBug("backend", "load_library", "libwhatnext_android.so unavailable", BugSeverity.CRITICAL)
            return
        }
        _state.update {
            it.copy(
                isDemo = false,
                isLocalOnly = false,
                isRequestingPairCode = false,
                pairError = null,
                whatsappServerReady = false,
                hasSavedSession = hasSavedWhatsappSession(s.activeSlot),
                startError = null,
                qrPayload = null,
                qrMatrix = null,
                qrReceivedAtMs = 0L,
                qrExpired = false,
                connectionStatusDetail = null,
                pairCode = null,
                passkeyCode = null,
                connectPhase = if (connectQr) ConnectPhase.QR else ConnectPhase.PHONE,
            )
        }
        if (clearExistingUnpaired && !settingsStore.isSlotPaired(s.activeSlot)) {
            clearUnpairedSessionFiles(s.activeSlot, force = true)
        }
        synchronized(requestedAvatars) { requestedAvatars.clear() }
        offlineSyncDone = false
        val keyHex = settingsStore.loadOrCreateDbKeyHex()
        val dataDir = File(context.filesDir, "whatnext").apply { mkdirs() }.absolutePath
        sessionId = NativeBridge.nativeStartSession(dataDir, s.activeSlot, keyHex, false)
        if (connectQr) {
            sendCommand(JSONObject().put("type", "ConnectQr"))
        }
        startPolling()
    }

    fun requestPairCode(fullPhoneDigits: String) {
        val clean = FormatUtils.phoneDigits(fullPhoneDigits)
        if (clean == null) {
            showToast("Enter a valid phone number (7–15 digits)")
            return
        }
        pairRequestJob?.cancel()
        // If no session is running, or a previous code/error/expiry happened, reset the session
        // cleanly so whatsapp-rust never rejects with duplicate-flow or hits a closed channel.
        if (sessionId == 0L ||
            !_state.value.pairCode.isNullOrBlank() ||
            _state.value.qrExpired ||
            !_state.value.pairError.isNullOrBlank()
        ) {
            startLiveSession(connectQr = false)
        }
        WhatsAppKeepAliveService.start(context, "Linking your WhatsApp account…")
        _state.update {
            it.copy(
                connectPhase = ConnectPhase.PHONE,
                pairCode = null,
                pairError = null,
                isRequestingPairCode = true,
                startError = null,
            )
        }
        pairRequestJob = scope.launch {
            // Wait up to 25s for Noise/WebSocket handshake (server ready) before sending ConnectPairCode
            val readyDeadline = System.currentTimeMillis() + 25_000L
            while (isActive && !_state.value.whatsappServerReady && System.currentTimeMillis() < readyDeadline) {
                if (_state.value.startError != null) break
                delay(150L)
            }
            if (!isActive) return@launch
            if (!_state.value.whatsappServerReady || sessionId == 0L) {
                val detail = _state.value.connectionStatusDetail
                    ?: "Could not reach WhatsApp servers. Check your internet connection and tap Retry."
                _state.update { it.copy(isRequestingPairCode = false, pairError = detail) }
                WhatsAppKeepAliveService.stop(context)
                return@launch
            }

            val cmd = JSONObject().put("type", "ConnectPairCode").put("phone", clean)
            var sendErr = sendCommand(cmd)
            if (sendErr != null) {
                // Retry once on a fresh session (handles closed command channel after idle/exhaustion)
                startLiveSession(connectQr = false)
                WhatsAppKeepAliveService.start(context, "Linking your WhatsApp account…")
                _state.update {
                    it.copy(
                        connectPhase = ConnectPhase.PHONE,
                        pairCode = null,
                        pairError = null,
                        isRequestingPairCode = true,
                        startError = null,
                    )
                }
                val retryDeadline = System.currentTimeMillis() + 20_000L
                while (isActive && !_state.value.whatsappServerReady && System.currentTimeMillis() < retryDeadline) {
                    if (_state.value.startError != null) break
                    delay(150L)
                }
                if (!isActive) return@launch
                if (_state.value.whatsappServerReady && sessionId != 0L) {
                    sendErr = sendCommand(cmd)
                } else {
                    sendErr = "could not reconnect"
                }
                if (sendErr != null) {
                    _state.update {
                        it.copy(
                            isRequestingPairCode = false,
                            pairError = "Connection to WhatsApp was interrupted ($sendErr). Please tap Get 8-Digit WhatsApp Code again.",
                        )
                    }
                    WhatsAppKeepAliveService.stop(context)
                    return@launch
                }
            }

            // Watchdog: don't spin forever if WhatsApp never answers
            val responseDeadline = System.currentTimeMillis() + 35_000L
            while (isActive && System.currentTimeMillis() < responseDeadline) {
                val st = _state.value
                if (!st.pairCode.isNullOrBlank() || !st.pairError.isNullOrBlank() || st.isLinked || !st.isRequestingPairCode) {
                    return@launch
                }
                delay(200L)
            }
            if (isActive && _state.value.isRequestingPairCode) {
                _state.update {
                    it.copy(
                        isRequestingPairCode = false,
                        pairError = "WhatsApp did not respond in time. Check your connection and try again.",
                    )
                }
                WhatsAppKeepAliveService.stop(context)
            }
        }
    }

    fun confirmPasskeyLink() {
        sendCommand(JSONObject().put("type", "ConfirmPasskeyLink"))
    }

    fun enterDemoMode() {
        stopSession()
        _state.update { DemoData.buildState(it) }
        showToast("Demo session active")
    }

    fun completePhoneSignup(fullPhoneDigits: String, displayName: String, about: String) {
        val digits = FormatUtils.phoneDigits(fullPhoneDigits)
        if (digits == null) {
            showToast("Enter a valid phone number (7–15 digits)")
            return
        }
        val cleanName = displayName.trim().ifBlank { "+$digits" }
        val cleanAbout = about.trim().ifBlank { "Hey there! I am using P Life." }
        val slot = "phone_$digits"
        val selfJid = "$digits@s.whatsapp.net"
        val now = System.currentTimeMillis() / 1000L

        stopSession()
        archiveDb = ArchiveDb(context, slot)
        settingsStore.saveRegisteredAccount(digits, cleanName, cleanAbout)
        updateSettings { s ->
            s.copy(
                activeSlot = slot,
                storedSlots = (s.storedSlots + slot).distinct(),
            )
        }

        val existingChats = runCatching { archiveDb.loadChats() }.getOrDefault(emptyList())
        val existingMsgs = runCatching { archiveDb.loadAllMessages() }.getOrDefault(emptyMap())
        val (chats, msgs) = if (existingChats.isNotEmpty()) {
            existingChats to existingMsgs
        } else {
            val selfChat = Chat(
                jid = selfJid,
                title = cleanName,
                kind = ChatKind.DM,
                subtitle = "+$digits",
                preview = "Welcome to P Life! Your phone number is verified.",
                timestamp = now,
                own = true,
                avatarSeed = FormatUtils.avatarSeedForJid(selfJid),
            )
            val welcomeMsg = Message(
                id = FormatUtils.mintMessageId(),
                chatJid = selfJid,
                body = "Welcome to P Life! Your phone number +$digits is verified and ready. Tap the new chat button to message contacts, or link a companion device in Settings → Linked devices.",
                timestamp = now,
                fromMe = false,
                sender = "P Life",
            )
            runCatching {
                archiveDb.upsertChat(selfChat)
                archiveDb.upsertMessage(welcomeMsg)
            }
            listOf(selfChat) to mapOf(selfJid to listOf(welcomeMsg))
        }

        _state.update {
            it.copy(
                isLinked = true,
                isLocalOnly = true,
                isDemo = false,
                startError = null,
                connectionBanner = ConnectionBannerState.ONLINE,
                ownProfile = OwnProfileState(name = cleanName, jid = selfJid, about = cleanAbout),
                chats = chats,
                messagesByChat = msgs,
                currentTab = MainTab.CHATS,
            )
        }
        showToast("Welcome to P Life, $cleanName!")
    }

    fun exitDemoOrLogout() {
        val wasDemo = _state.value.isDemo
        val slot = _state.value.settings.activeSlot
        if (!wasDemo && sessionId != 0L) {
            sendCommand(JSONObject().put("type", "Disconnect"))
        }
        if (!wasDemo) {
            settingsStore.clearRegisteredAccount()
            settingsStore.setSlotPaired(slot, false)
        }
        stopSession()
        if (!wasDemo) {
            clearUnpairedSessionFiles(slot, force = true)
        }
        _state.update {
            it.copy(
                isDemo = false,
                isLinked = false,
                hasSavedSession = false,
                connectPhase = ConnectPhase.QR,
                qrPayload = null,
                qrMatrix = null,
                qrReceivedAtMs = 0L,
                qrExpired = false,
                connectionStatusDetail = null,
                pairCode = null,
                passkeyCode = null,
                currentTab = MainTab.CHATS,
            )
        }
        if (!wasDemo) {
            startLiveSession(connectQr = true)
        }
    }

    fun stopSession() {
        pairRequestJob?.cancel()
        pairRequestJob = null
        syncKeepAliveJob?.cancel()
        syncKeepAliveJob = null
        pollJob?.cancel()
        pollJob = null
        WhatsAppKeepAliveService.stop(context)
        if (sessionId != 0L && NativeBridge.isLoaded) {
            runCatching { NativeBridge.nativeStopSession(sessionId) }
            sessionId = 0L
        }
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive && sessionId != 0L) {
                val raw = runCatching { NativeBridge.nativePollEvents(sessionId, 256) }.getOrDefault("[]")
                if (raw.length > 2) {
                    val arr = runCatching { JSONArray(raw) }.onFailure {
                        recordBug("bridge", "poll_json", it.message ?: "invalid JSON batch", BugSeverity.WARNING)
                    }.getOrNull()
                    if (arr != null && arr.length() > 0) {
                        processEventBatch(arr)
                        yield()
                        continue
                    }
                }
                delay(40L)
            }
        }
    }

    private fun sendCommand(cmd: JSONObject): String? {
        if (_state.value.isDemo || sessionId == 0L || !NativeBridge.isLoaded) return null
        val err = runCatching { NativeBridge.nativeSendCommand(sessionId, cmd.toString()) }.getOrDefault("JNI error")
        if (err.isNotEmpty()) {
            recordBug("backend", cmd.optString("type", "cmd"), err, BugSeverity.ERROR)
            return err
        }
        return null
    }

    // ------------------------------------------------------------------
    // App Lock & Chat Lock
    // ------------------------------------------------------------------
    fun verifyAppLock(pin: String): Boolean {
        val stored = settingsStore.getAppLockCode() ?: return true
        val ok = stored.verify(pin)
        if (ok) _state.update { it.copy(isAppLocked = false) }
        return ok
    }

    fun unlockAppWithBiometric() {
        _state.update { it.copy(isAppLocked = false) }
    }

    fun onAppBackgrounded() {
        settingsStore.setLastBackgroundMs(System.currentTimeMillis())
    }

    fun checkAutoLockOnResume() {
        val st = _state.value
        if (!st.hasAppLockPin && !st.settings.biometricLockEnabled) return
        val timeoutSecs = st.settings.autoLockTimeoutSecs
        if (timeoutSecs == 0) return
        val bgAt = settingsStore.getLastBackgroundMs()
        if (bgAt == 0L) return
        val elapsedMs = System.currentTimeMillis() - bgAt
        if (timeoutSecs < 0 || elapsedMs >= timeoutSecs * 1000L) {
            _state.update { it.copy(isAppLocked = true) }
        }
    }

    fun lockAppNow() {
        if (_state.value.hasAppLockPin || _state.value.settings.biometricLockEnabled) {
            _state.update { it.copy(isAppLocked = true) }
        }
    }

    fun setCustomContactName(chatJid: String, customName: String?) {
        val clean = customName?.trim()?.ifBlank { null }
        var updated: Chat? = null
        _state.update { st ->
            val next = st.chats.map { c ->
                if (c.jid == chatJid) c.copy(customDisplayName = clean).also { updated = it } else c
            }
            st.copy(chats = next)
        }
        updated?.let { if (!_state.value.isDemo) runCatching { archiveDb.upsertChat(it) } }
        showToast(if (clean != null) "Custom display name saved" else "Custom display name cleared")
    }

    fun setWhatsAppPrivacy(category: String, value: String) {
        updateSettings { s ->
            when (category) {
                "last" -> s.copy(privacyLastSeen = value)
                "online" -> s.copy(privacyOnline = value)
                "profile" -> s.copy(privacyProfilePhoto = value)
                "status" -> s.copy(privacyAbout = value)
                "groupadd" -> s.copy(privacyGroups = value)
                "calladd" -> s.copy(privacyCalls = value)
                "readreceipts" -> s.copy(readReceipts = value != "none")
                else -> s
            }
        }
        sendCommand(JSONObject().put("type", "SetPrivacy").put("category", category).put("value", value))
        showToast("Privacy preference sent to WhatsApp")
    }

    fun setBroadcastOwnPresence(enabled: Boolean) {
        updateSettings { it.copy(broadcastOwnPresence = enabled) }
        sendCommand(JSONObject().put("type", "SetOwnPresence").put("available", enabled))
    }

    fun setAppLockPin(pin: String?) {
        val stored = pin?.takeIf { it.length >= StoredLockCode.MIN_CODE_LEN }?.let { StoredLockCode.create(it) }
        settingsStore.setAppLockCode(stored)
        _state.update { it.copy(hasAppLockPin = stored != null, isAppLocked = false) }
        showToast(if (stored != null) "App lock enabled" else "App lock disabled")
    }

    fun setChatLockPin(pin: String?) {
        val stored = pin?.takeIf { it.length >= StoredLockCode.MIN_CODE_LEN }?.let { StoredLockCode.create(it) }
        settingsStore.setChatLockCode(stored)
        _state.update { it.copy(hasChatLockPin = stored != null) }
    }

    fun verifyChatLock(pin: String): Boolean = settingsStore.getChatLockCode()?.verify(pin) ?: true

    // ------------------------------------------------------------------
    // Settings & Accounts
    // ------------------------------------------------------------------
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _state.update { st ->
            val next = transform(st.settings)
            settingsStore.saveSettings(next)
            st.copy(settings = next)
        }
    }

    fun switchAccountSlot(slot: String) {
        val clean = slot.trim().lowercase().replace(Regex("[^a-z0-9_-]"), "_").ifBlank { "android" }
        stopSession()
        archiveDb = ArchiveDb(context, clean)
        val cachedChats = runCatching { archiveDb.loadChats() }.getOrDefault(emptyList())
        val cachedMsgs = runCatching { archiveDb.loadAllMessages() }.getOrDefault(emptyMap())
        updateSettings { s ->
            val slots = (s.storedSlots + clean).distinct()
            s.copy(activeSlot = clean, storedSlots = slots)
        }
        _state.update {
            it.copy(
                isDemo = false,
                isLinked = false,
                chats = cachedChats,
                messagesByChat = cachedMsgs,
                currentTab = MainTab.CHATS,
            )
        }
        startLiveSession(connectQr = true)
    }

    fun setTab(tab: MainTab) = _state.update { it.copy(currentTab = tab) }
    fun setChatFilter(filter: ChatFilter) = _state.update { it.copy(chatFilter = filter, selectedLabelId = null) }
    fun setSelectedLabel(labelId: String?) = _state.update {
        it.copy(selectedLabelId = if (it.selectedLabelId == labelId) null else labelId, chatFilter = ChatFilter.ALL)
    }
    fun setSearchQuery(q: String) = _state.update { it.copy(searchQuery = q) }
    fun showToast(msg: String?) = _state.update { it.copy(toastMessage = msg) }
    fun clearToast() = _state.update { it.copy(toastMessage = null) }

    // ------------------------------------------------------------------
    // Messages & Chats Actions
    // ------------------------------------------------------------------
    fun markChatRead(chatJid: String) {
        _state.update { st ->
            st.copy(chats = st.chats.map { if (it.jid == chatJid) it.copy(unreadCount = 0, mentionCount = 0) else it })
        }
        PLifeNotificationManager.cancelChatNotification(context, chatJid)
        sendCommand(JSONObject().put("type", "MarkChatRead").put("chat_jid", chatJid))
    }

    fun saveDraft(chatJid: String, draft: String) {
        _state.update { st ->
            st.copy(chats = st.chats.map { if (it.jid == chatJid) it.copy(draft = draft) else it })
        }
        if (!_state.value.isDemo) runCatching { archiveDb.saveDraft(chatJid, draft) }
    }

    fun sendText(chatJid: String, body: String, quoted: Message? = null) {
        val trimmed = body.trim()
        if (trimmed.isEmpty()) return
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid }
        val eph = chat?.disappearingSecs ?: 0
        val msg = Message(
            id = id,
            chatJid = chatJid,
            body = trimmed,
            timestamp = now,
            fromMe = true,
            delivery = if (_state.value.isDemo) DeliveryState.DELIVERED else DeliveryState.SENDING,
            quotedId = quoted?.id,
            quotedSender = quoted?.let { if (it.fromMe) "You" else it.sender ?: chat?.title },
            quotedBody = quoted?.body,
            expiresAt = if (eph > 0) now + eph else 0L,
        )
        appendMessage(msg)
        saveDraft(chatJid, "")

        val cmd = JSONObject()
            .put("type", "SendText")
            .put("chat_jid", chatJid)
            .put("send_id", id)
            .put("body", trimmed)
            .put("ephemeral_secs", eph)
        if (quoted != null) {
            cmd.put(
                "quoted",
                JSONObject()
                    .put("message_id", quoted.id)
                    .put("sender_jid", quoted.senderJid ?: chatJid)
                    .put("excerpt", quoted.body.take(120)),
            )
        }
        sendCommand(cmd)

        if (_state.value.isDemo) {
            scope.launch {
                delay(450L)
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map {
                        if (it.id == id) it.copy(delivery = DeliveryState.READ) else it
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
        }
    }

    fun sendMedia(
        chatJid: String,
        kind: MediaKind,
        bytes: ByteArray,
        mime: String,
        caption: String = "",
        fileName: String? = null,
        localPath: String? = null,
        seconds: Int = 0,
        viewOnce: Boolean = false,
    ) {
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        val ext = fileName?.substringAfterLast('.', "")?.ifBlank { null }
            ?: when {
                mime.startsWith("image/webp") -> "webp"
                mime.startsWith("image/") -> "jpg"
                mime.startsWith("video/") -> "mp4"
                mime.startsWith("audio/ogg") -> "ogg"
                mime.startsWith("audio/mp4") || mime.startsWith("audio/m4a") -> "m4a"
                mime.startsWith("audio/") -> "mp3"
                else -> "bin"
            }
        val persisted = if (bytes.isNotEmpty() && !viewOnce) {
            MediaPersistenceManager.saveBytesPersistently(
                context,
                MediaPersistenceManager.Category.OUTGOING,
                chatJid,
                id,
                ext,
                bytes,
            )
        } else null
        val savedPath = persisted?.file?.absolutePath ?: localPath
        val msg = Message(
            id = id,
            chatJid = chatJid,
            body = caption.ifBlank { fileName ?: kind.name.lowercase().replaceFirstChar { it.uppercase() } },
            timestamp = now,
            fromMe = true,
            delivery = if (_state.value.isDemo) DeliveryState.SENT else DeliveryState.SENDING,
            viewOnce = viewOnce,
            content = MessageContent.Media(
                mediaKind = kind,
                caption = caption,
                seconds = seconds,
                sizeBytes = bytes.size.toLong(),
                localPath = savedPath,
                fileName = fileName,
                downloadState = if (savedPath != null) MediaDownloadState.CACHED else MediaDownloadState.NONE,
                mediaSha256 = persisted?.sha256,
            ),
        )
        appendMessage(msg)
        if (!_state.value.isDemo) {
            val b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            sendCommand(
                JSONObject()
                    .put("type", "SendMedia")
                    .put("chat_jid", chatJid)
                    .put("send_id", id)
                    .put("kind", kind.name.lowercase().replaceFirstChar { it.uppercase() })
                    .put("data", b64)
                    .put("mime", mime)
                    .put("caption", caption)
                    .put("file_name", fileName ?: JSONObject.NULL)
                    .put("seconds", seconds)
                    .put("view_once", viewOnce),
            )
        }
    }

    fun sendLocation(chatJid: String, name: String, lat: Double, lng: Double) {
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        appendMessage(
            Message(
                id = id,
                chatJid = chatJid,
                body = name.ifBlank { "$lat, $lng" },
                timestamp = now,
                fromMe = true,
                delivery = if (_state.value.isDemo) DeliveryState.SENT else DeliveryState.SENDING,
                content = MessageContent.Location(name, lat, lng),
            ),
        )
        sendCommand(
            JSONObject()
                .put("type", "SendLocation")
                .put("chat_jid", chatJid)
                .put("send_id", id)
                .put("name", name)
                .put("latitude", lat)
                .put("longitude", lng),
        )
    }

    fun sendContact(chatJid: String, name: String, phone: String) {
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        appendMessage(
            Message(
                id = id,
                chatJid = chatJid,
                body = name,
                timestamp = now,
                fromMe = true,
                delivery = if (_state.value.isDemo) DeliveryState.SENT else DeliveryState.SENDING,
                content = MessageContent.Contact(name, phone),
            ),
        )
        sendCommand(
            JSONObject()
                .put("type", "SendContact")
                .put("chat_jid", chatJid)
                .put("send_id", id)
                .put("name", name)
                .put("phone", phone),
        )
    }

    fun createPoll(chatJid: String, question: String, options: List<String>, multiple: Boolean) {
        val cleanOpts = options.map { it.trim() }.filter { it.isNotEmpty() }
        if (question.isBlank() || cleanOpts.size < 2) {
            showToast("Enter a question and at least 2 options")
            return
        }
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        appendMessage(
            Message(
                id = id,
                chatJid = chatJid,
                body = question.trim(),
                timestamp = now,
                fromMe = true,
                delivery = if (_state.value.isDemo) DeliveryState.SENT else DeliveryState.SENDING,
                content = MessageContent.Poll(question.trim(), cleanOpts.map { PollOption(it, 0) }, multiple),
            ),
        )
        sendCommand(
            JSONObject()
                .put("type", "CreatePoll")
                .put("chat_jid", chatJid)
                .put("question", question.trim())
                .put("options", JSONArray(cleanOpts))
                .put("multiple", multiple),
        )
    }

    fun votePoll(chatJid: String, messageId: String, optionIdx: Int) {
        var newVotes = emptyList<Int>()
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                if (m.id == messageId && m.content is MessageContent.Poll) {
                    val p = m.content
                    val opts = p.options.toMutableList()
                    val mine = p.myVotes.toMutableList()
                    if (mine.contains(optionIdx)) {
                        mine.remove(optionIdx)
                        opts[optionIdx] = opts[optionIdx].copy(votes = (opts[optionIdx].votes - 1).coerceAtLeast(0))
                    } else {
                        if (!p.multiple) {
                            for (old in mine) {
                                if (old in opts.indices) opts[old] = opts[old].copy(votes = (opts[old].votes - 1).coerceAtLeast(0))
                            }
                            mine.clear()
                        }
                        mine.add(optionIdx)
                        opts[optionIdx] = opts[optionIdx].copy(votes = opts[optionIdx].votes + 1)
                    }
                    newVotes = mine.sorted()
                    m.copy(content = p.copy(options = opts, myVotes = newVotes))
                } else m
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject()
                .put("type", "VotePoll")
                .put("chat_jid", chatJid)
                .put("message_id", messageId)
                .put("options", JSONArray(newVotes)),
        )
    }

    fun createEvent(chatJid: String, name: String, desc: String, startSec: Long, location: String, scheduledCall: Boolean) {
        if (name.isBlank()) {
            showToast("Event name is required")
            return
        }
        val id = FormatUtils.mintMessageId()
        val now = System.currentTimeMillis() / 1000L
        appendMessage(
            Message(
                id = id,
                chatJid = chatJid,
                body = name.trim(),
                timestamp = now,
                fromMe = true,
                delivery = if (_state.value.isDemo) DeliveryState.SENT else DeliveryState.SENDING,
                content = MessageContent.Event(name.trim(), desc.trim(), startSec, 0L, location.trim(), scheduledCall = scheduledCall, going = 1, myRsvp = EventRsvp.GOING),
            ),
        )
        sendCommand(
            JSONObject()
                .put("type", "CreateEvent")
                .put("chat_jid", chatJid)
                .put("name", name.trim())
                .put("description", desc.trim())
                .put("start_time", startSec)
                .put("end_time", 0L)
                .put("location", location.trim())
                .put("join_link", "")
                .put("scheduled_call", scheduledCall)
                .put("extra_guests", true),
        )
    }

    fun respondEvent(chatJid: String, messageId: String, rsvp: EventRsvp) {
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                if (m.id == messageId && m.content is MessageContent.Event) {
                    val e = m.content
                    var g = e.going; var mb = e.maybe; var ng = e.notGoing
                    when (e.myRsvp) {
                        EventRsvp.GOING -> g = (g - 1).coerceAtLeast(0)
                        EventRsvp.MAYBE -> mb = (mb - 1).coerceAtLeast(0)
                        EventRsvp.NOT_GOING -> ng = (ng - 1).coerceAtLeast(0)
                        null -> {}
                    }
                    when (rsvp) {
                        EventRsvp.GOING -> g++
                        EventRsvp.MAYBE -> mb++
                        EventRsvp.NOT_GOING -> ng++
                    }
                    m.copy(content = e.copy(myRsvp = rsvp, going = g, maybe = mb, notGoing = ng))
                } else m
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject()
                .put("type", "RespondEvent")
                .put("chat_jid", chatJid)
                .put("message_id", messageId)
                .put("response", when (rsvp) { EventRsvp.GOING -> "Going"; EventRsvp.MAYBE -> "Maybe"; EventRsvp.NOT_GOING -> "NotGoing" }),
        )
    }

    fun sendInteractiveAnswer(chatJid: String, msg: Message, id: String, label: String, index: Int, isList: Boolean) {
        sendText(chatJid, label, quoted = msg)
        val flavor = if (msg.content is MessageContent.Buttons) msg.content.flavor else "Buttons"
        sendCommand(
            JSONObject()
                .put("type", "SendInteractiveResponse")
                .put("chat_jid", chatJid)
                .put("message_id", msg.id)
                .put("sender_jid", msg.senderJid ?: chatJid)
                .put("from_me", msg.fromMe)
                .put("is_list", isList)
                .put("flavor", flavor)
                .put("choice_index", index)
                .put("choice_id", id)
                .put("choice_text", label),
        )
    }

    fun toggleReaction(chatJid: String, msg: Message, emoji: String) {
        val next = if (msg.myReaction == emoji) "" else emoji
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                if (m.id == msg.id) {
                    val map = m.reactions.associate { it.emoji to it.count }.toMutableMap()
                    m.myReaction?.let { old ->
                        val c = (map[old] ?: 1) - 1
                        if (c <= 0) map.remove(old) else map[old] = c
                    }
                    if (next.isNotEmpty()) map[next] = (map[next] ?: 0) + 1
                    m.copy(
                        myReaction = next.ifEmpty { null },
                        reactions = map.entries.map { ReactionCount(it.key, it.value) },
                    )
                } else m
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject()
                .put("type", "React")
                .put("chat_jid", chatJid)
                .put("message_id", msg.id)
                .put("sender_jid", msg.senderJid ?: JSONObject.NULL)
                .put("from_me", msg.fromMe)
                .put("emoji", next),
        )
    }

    fun editMessage(chatJid: String, messageId: String, newBody: String) {
        val trimmed = newBody.trim()
        if (trimmed.isEmpty()) return
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map {
                if (it.id == messageId) it.copy(body = trimmed, edited = true) else it
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject().put("type", "EditMessage").put("chat_jid", chatJid).put("message_id", messageId).put("new_body", trimmed),
        )
    }

    fun revokeMessage(chatJid: String, msg: Message) {
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map {
                if (it.id == msg.id) it.copy(body = "This message was deleted", revoked = true, content = MessageContent.Text) else it
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject().put("type", "RevokeMessage").put("chat_jid", chatJid).put("message_id", msg.id).put("sender_jid", msg.senderJid ?: JSONObject.NULL).put("from_me", msg.fromMe),
        )
    }

    fun deleteMessageForMe(chatJid: String, msg: Message) {
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().filterNot { it.id == msg.id }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        if (!_state.value.isDemo) archiveDb.deleteMessage(chatJid, msg.id)
        sendCommand(
            JSONObject().put("type", "DeleteMessageForMe").put("chat_jid", chatJid).put("message_id", msg.id).put("sender_jid", msg.senderJid ?: JSONObject.NULL).put("from_me", msg.fromMe),
        )
    }

    fun toggleStar(chatJid: String, msg: Message) {
        val next = !msg.starred
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map {
                if (it.id == msg.id) it.copy(starred = next) else it
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject().put("type", "StarMessage").put("chat_jid", chatJid).put("message_id", msg.id).put("sender_jid", msg.senderJid ?: JSONObject.NULL).put("from_me", msg.fromMe).put("star", next),
        )
    }

    fun togglePinMessage(chatJid: String, msg: Message, duration: PinDuration = PinDuration.HOURS_24) {
        val next = !msg.pinned
        _state.update { st ->
            val list = st.messagesByChat[chatJid].orEmpty().map {
                if (it.id == msg.id) it.copy(pinned = next) else it
            }
            st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
        }
        sendCommand(
            JSONObject().put("type", "PinMessage").put("chat_jid", chatJid).put("message_id", msg.id).put("sender_jid", msg.senderJid ?: JSONObject.NULL).put("from_me", msg.fromMe).put("pin", next).put("duration", duration.wire),
        )
    }

    fun forwardMessage(fromJid: String, msg: Message, toJid: String) {
        val copy = msg.copy(
            id = FormatUtils.mintMessageId(),
            chatJid = toJid,
            fromMe = true,
            sender = null,
            timestamp = System.currentTimeMillis() / 1000L,
            forwarded = true,
            forwardingScore = msg.forwardingScore + 1,
            delivery = DeliveryState.SENT,
        )
        appendMessage(copy)
        sendCommand(JSONObject().put("type", "ForwardMessage").put("from_chat_jid", fromJid).put("message_id", msg.id).put("to_chat_jid", toJid))
        showToast("Message forwarded")
    }

    // ------------------------------------------------------------------
    // Chat Row Actions
    // ------------------------------------------------------------------
    fun toggleChatPin(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        if (!chat.pinned && _state.value.chats.count { it.pinned } >= MAX_PINNED_CHATS) {
            showToast("You can only pin up to $MAX_PINNED_CHATS chats")
            return
        }
        val next = !chat.pinned
        updateChat(chatJid) { it.copy(pinned = next) }
        sendCommand(JSONObject().put("type", "ChatAction").put("chat_jid", chatJid).put("action", if (next) "Pin" else "Unpin"))
    }

    fun toggleChatArchive(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val next = !chat.archived
        updateChat(chatJid) { it.copy(archived = next) }
        sendCommand(JSONObject().put("type", "ChatAction").put("chat_jid", chatJid).put("action", if (next) "Archive" else "Unarchive"))
    }

    fun toggleChatMute(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val next = !chat.muted
        updateChat(chatJid) { it.copy(muted = next) }
        sendCommand(JSONObject().put("type", "ChatAction").put("chat_jid", chatJid).put("action", if (next) "Mute" else "Unmute"))
    }

    fun toggleChatFavorite(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val next = !chat.favorite
        updateChat(chatJid) { it.copy(favorite = next) }
        sendCommand(JSONObject().put("type", "ChatAction").put("chat_jid", chatJid).put("action", if (next) "Favorite" else "Unfavorite"))
    }

    fun toggleChatLock(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val next = !chat.locked
        updateChat(chatJid) { it.copy(locked = next) }
        sendCommand(JSONObject().put("type", "ChatAction").put("chat_jid", chatJid).put("action", if (next) "Lock" else "Unlock"))
    }

    fun toggleChatBlock(chatJid: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val next = !chat.blocked
        updateChat(chatJid) { it.copy(blocked = next) }
        sendCommand(JSONObject().put("type", "BlockContact").put("chat_jid", chatJid).put("block", next))
    }

    fun setDisappearingTimer(chatJid: String, secs: Int) {
        updateChat(chatJid) { it.copy(disappearingSecs = secs) }
        sendCommand(JSONObject().put("type", "SetDisappearingTimer").put("chat_jid", chatJid).put("duration_secs", secs))
    }

    fun clearChat(chatJid: String, keepStarred: Boolean = false) {
        _state.update { st ->
            val kept = if (keepStarred) st.messagesByChat[chatJid].orEmpty().filter { it.starred } else emptyList()
            st.copy(
                messagesByChat = st.messagesByChat + (chatJid to kept),
                chats = st.chats.map { if (it.jid == chatJid) it.copy(preview = "") else it },
            )
        }
        if (!_state.value.isDemo) archiveDb.clearChat(chatJid, keepStarred)
        sendCommand(JSONObject().put("type", "ClearChat").put("chat_jid", chatJid).put("keep_starred", keepStarred))
    }

    fun deleteChat(chatJid: String) {
        _state.update { st ->
            st.copy(
                chats = st.chats.filterNot { it.jid == chatJid },
                messagesByChat = st.messagesByChat - chatJid,
            )
        }
        if (!_state.value.isDemo) archiveDb.deleteChat(chatJid)
        sendCommand(JSONObject().put("type", "DeleteChat").put("chat_jid", chatJid))
    }

    fun toggleChatLabel(chatJid: String, labelId: String) {
        val chat = _state.value.chats.firstOrNull { it.jid == chatJid } ?: return
        val nextLabeled = labelId !in chat.labelIds
        updateChat(chatJid) {
            it.copy(labelIds = if (nextLabeled) it.labelIds + labelId else it.labelIds - labelId)
        }
        sendCommand(JSONObject().put("type", "SetChatLabel").put("label_id", labelId).put("chat_jid", chatJid).put("labeled", nextLabeled))
    }

    fun createGroup(name: String, participantJids: List<String>) {
        if (name.isBlank()) return
        val jid = "${System.currentTimeMillis()}@g.us"
        val now = System.currentTimeMillis() / 1000L
        val chat = Chat(jid = jid, title = name.trim(), kind = ChatKind.GROUP, subtitle = "${participantJids.size + 1} members", preview = "Group created", timestamp = now, avatarSeed = FormatUtils.avatarSeedForJid(jid))
        _state.update { st -> st.copy(chats = listOf(chat) + st.chats) }
        sendCommand(JSONObject().put("type", "CreateGroup").put("name", name.trim()).put("participants", JSONArray(participantJids)))
        showToast("Group '${name.trim()}' created")
    }

    fun openOrCreateDirectChat(title: String, phoneOrJid: String): String {
        val digits = if (phoneOrJid.contains("@")) {
            FormatUtils.phoneDigits(phoneOrJid.substringBefore('@'))
        } else {
            FormatUtils.phoneDigits(phoneOrJid)
        }
        val jid = if (phoneOrJid.contains("@")) phoneOrJid else "${digits ?: phoneOrJid}@s.whatsapp.net"
        val cleanTitle = title.ifBlank { jid.substringBefore('@') }
        if (_state.value.chats.none { it.jid == jid }) {
            val chat = Chat(jid = jid, title = cleanTitle, kind = ChatKind.DM, timestamp = System.currentTimeMillis() / 1000L, avatarSeed = FormatUtils.avatarSeedForJid(jid))
            _state.update { st -> st.copy(chats = listOf(chat) + st.chats) }
            if (!_state.value.isDemo) runCatching { archiveDb.upsertChat(chat) }
        }
        if (!_state.value.isDemo) {
            if (!phoneOrJid.contains("@") && digits != null) {
                // Verify number is registered on WhatsApp & resolve canonical JID/LID
                sendCommand(JSONObject().put("type", "LookupContact").put("phone", digits))
            }
            sendCommand(JSONObject().put("type", "WarmChatCache").put("chat_jid", jid))
            maybeRequestAvatar(jid)
            if (cleanTitle.isNotBlank() && !cleanTitle.startsWith("+") && !phoneOrJid.contains("@") && digits != null) {
                sendCommand(
                    JSONObject()
                        .put("type", "SaveContact")
                        .put("phone", digits)
                        .put("full_name", cleanTitle)
                        .put("first_name", cleanTitle.substringBefore(' '))
                        .put("save_on_primary", true)
                        .put("request_id", System.currentTimeMillis()),
                )
            }
        }
        return jid
    }

    // ------------------------------------------------------------------
    // Status, Channels, Communities, Calls, Business, Labels
    // ------------------------------------------------------------------
    private fun statusRecipients(): JSONArray {
        val set = LinkedHashSet<String>()
        _state.value.savedContacts.forEach { (jid, _) ->
            if (jid.endsWith("@s.whatsapp.net") || jid.endsWith("@lid")) set += jid
        }
        _state.value.chats.forEach { c ->
            if (c.kind == ChatKind.DM && !c.metaAi && !c.own && (c.jid.endsWith("@s.whatsapp.net") || c.jid.endsWith("@lid"))) {
                set += c.jid
            }
        }
        val selfJid = _state.value.ownProfile.jid
        if (set.isEmpty() && selfJid.isNotBlank()) set += selfJid
        return JSONArray(set.toList())
    }

    fun postTextStatus(text: String, bgArgb: Long, fontStyle: Int) {
        if (text.isBlank()) return
        val recipients = statusRecipients()
        val privacyWire = when (_state.value.settings.statusAudienceMode) {
            StatusAudienceMode.CONTACTS -> "contacts"
            StatusAudienceMode.EXCEPT -> "blacklist"
            StatusAudienceMode.SHARE_WITH, StatusAudienceMode.CLOSE_FRIENDS -> "whitelist"
        }
        val post = StatusPost(
            id = FormatUtils.mintMessageId(),
            authorJid = _state.value.ownProfile.jid.ifBlank { "me" },
            authorName = "My status",
            body = text.trim(),
            timestamp = System.currentTimeMillis() / 1000L,
            fromMe = true,
            backgroundArgb = bgArgb,
            fontStyle = fontStyle,
            sourceKind = StatusSourceKind.CONNECTED_WHATSAPP,
        )
        _state.update { it.copy(statuses = listOf(post) + it.statuses) }
        if (!_state.value.isDemo) runCatching { archiveDb.upsertStatus(post) }
        if (recipients.length() == 0 && !_state.value.isDemo) {
            showToast("Sync your contacts first so WhatsApp has an audience for this status")
            return
        }
        sendCommand(
            JSONObject()
                .put("type", "PostTextStatus")
                .put("text", text.trim())
                .put("recipients", recipients)
                .put("privacy", privacyWire)
                .put("background_argb", bgArgb.toInt())
                .put("font", fontStyle),
        )
        showToast("Status queued")
    }

    fun postMediaStatus(kind: MediaKind, data: ByteArray, mime: String, caption: String, localPath: String? = null, seconds: Int = 0) {
        if (data.isEmpty()) {
            showToast("Selected media is empty")
            return
        }
        val recipients = statusRecipients()
        val privacyWire = when (_state.value.settings.statusAudienceMode) {
            StatusAudienceMode.CONTACTS -> "contacts"
            StatusAudienceMode.EXCEPT -> "blacklist"
            StatusAudienceMode.SHARE_WITH, StatusAudienceMode.CLOSE_FRIENDS -> "whitelist"
        }
        val post = StatusPost(
            id = FormatUtils.mintMessageId(),
            authorJid = _state.value.ownProfile.jid.ifBlank { "me" },
            authorName = "My status",
            body = caption.trim(),
            timestamp = System.currentTimeMillis() / 1000L,
            fromMe = true,
            isPhoto = kind == MediaKind.PHOTO,
            isVideo = kind == MediaKind.VIDEO,
            localPath = localPath,
            mimeType = mime,
            durationMs = seconds * 1000L,
            sourceKind = StatusSourceKind.CONNECTED_WHATSAPP,
        )
        _state.update { it.copy(statuses = listOf(post) + it.statuses) }
        if (!_state.value.isDemo) runCatching { archiveDb.upsertStatus(post) }
        if (recipients.length() == 0 && !_state.value.isDemo) {
            showToast("Sync your contacts first before posting a WhatsApp status")
            return
        }
        sendCommand(
            JSONObject()
                .put("type", "PostMediaStatus")
                .put("kind", if (kind == MediaKind.VIDEO) "Video" else "Photo")
                .put("data", Base64.encodeToString(data, Base64.NO_WRAP))
                .put("mime", mime)
                .put("caption", caption.trim())
                .put("seconds", seconds)
                .put("recipients", recipients)
                .put("privacy", privacyWire),
        )
        showToast("Uploading status to WhatsApp…")
    }

    fun cancelStatusMediaRequest(statusId: String) {
        activeStatusFetchJobs.remove(statusId)?.cancel()
        _state.update { st ->
            st.copy(statuses = st.statuses.map { s ->
                if (s.id == statusId && s.mediaLoading) {
                    s.copy(
                        mediaLoading = false,
                        mediaState = if (!s.thumbnailB64.isNullOrBlank()) MediaDownloadState.PREVIEW_ONLY else MediaDownloadState.NONE,
                    )
                } else s
            })
        }
    }

    fun requestStatusMedia(status: StatusPost, isRetry: Boolean = false) {
        if (!status.isPhoto && !status.isVideo) return
        // 1. Check durable local copy FIRST — open instantly with zero network traffic!
        val cachedPath = MediaPersistenceManager.verifyPath(status.localPath)
            ?: MediaPersistenceManager.findCachedMedia(context, STATUS_BROADCAST_JID, status.id)?.absolutePath
        if (cachedPath != null) {
            activeStatusFetchJobs.remove(status.id)?.cancel()
            var updated: StatusPost? = null
            _state.update { st ->
                st.copy(statuses = st.statuses.map {
                    if (it.id == status.id) it.copy(
                        localPath = cachedPath,
                        mediaLoading = false,
                        mediaState = MediaDownloadState.CACHED,
                        mediaError = null,
                    ).also { u -> updated = u } else it
                })
            }
            updated?.let { if (!_state.value.isDemo) runCatching { archiveDb.upsertStatus(it) } }
            return
        }
        if (_state.value.isDemo || sessionId == 0L || status.sourceKind != StatusSourceKind.CONNECTED_WHATSAPP) {
            _state.update { st ->
                st.copy(statuses = st.statuses.map {
                    if (it.id == status.id) it.copy(
                        mediaLoading = false,
                        mediaState = if (!it.thumbnailB64.isNullOrBlank()) MediaDownloadState.PREVIEW_ONLY else MediaDownloadState.FAILED,
                        mediaError = if (sessionId == 0L) "Not connected to WhatsApp" else null,
                    ) else it
                })
            }
            return
        }
        // 2. Deduplicate in-flight requests
        if (!isRetry && activeStatusFetchJobs[status.id]?.isActive == true) return

        _state.update { st ->
            st.copy(statuses = st.statuses.map {
                if (it.id == status.id) it.copy(mediaLoading = true, mediaState = MediaDownloadState.DOWNLOADING, mediaError = null) else it
            })
        }

        val refs = mediaRefsByMessage[STATUS_BROADCAST_JID to status.id]
            ?: status.mediaRefJson?.let { runCatching { JSONObject(it) }.getOrNull() }
        val cmd = if (status.isVideo) {
            JSONObject()
                .put("type", "FetchVideo")
                .put("chat_jid", STATUS_BROADCAST_JID)
                .put("message_id", status.id)
                .put("view_once", false)
                .also { obj -> refs?.optJSONObject("video_ref")?.let { obj.put("video_ref", it) } }
        } else {
            JSONObject()
                .put("type", "FetchPhoto")
                .put("chat_jid", STATUS_BROADCAST_JID)
                .put("message_id", status.id)
                .also { obj -> refs?.optJSONObject("photo_ref")?.let { obj.put("photo_ref", it) } }
        }
        sendCommand(cmd)

        // 3. Reasonable watchdog timeout (12s) with 1 automatic retry, then honest fallback to preview/retry.
        activeStatusFetchJobs.remove(status.id)?.cancel()
        val job = scope.launch {
            delay(12_000L)
            val current = _state.value.statuses.firstOrNull { it.id == status.id } ?: return@launch
            if (!current.mediaLoading || MediaPersistenceManager.verifyPath(current.localPath) != null) return@launch
            if (!isRetry) {
                requestStatusMedia(current, isRetry = true)
            } else {
                val nextState = if (!current.thumbnailB64.isNullOrBlank()) MediaDownloadState.PREVIEW_ONLY else MediaDownloadState.FAILED
                val errMsg = if (!current.thumbnailB64.isNullOrBlank()) {
                    "Full quality timed out — showing preview."
                } else {
                    "Status media could not be loaded right now."
                }
                _state.update { st ->
                    st.copy(statuses = st.statuses.map {
                        if (it.id == status.id) it.copy(mediaLoading = false, mediaState = nextState, mediaError = errMsg) else it
                    })
                }
                activeStatusFetchJobs.remove(status.id)
            }
        }
        activeStatusFetchJobs[status.id] = job
    }

    fun markStatusSeen(statusId: String) {
        _state.update { st -> st.copy(statuses = st.statuses.map { if (it.id == statusId) it.copy(seen = true) else it }) }
        if (!_state.value.isDemo) runCatching { archiveDb.markStatusSeen(statusId) }
    }

    fun toggleStatusHeart(statusId: String) {
        _state.update { st ->
            st.copy(statuses = st.statuses.map { if (it.id == statusId) it.copy(myReaction = if (it.myReaction == "❤️") null else "❤️") else it })
        }
    }

    fun followChannel(channel: Channel) {
        _state.update { st ->
            val updated = channel.copy(role = ChannelRole.FOLLOWER, followers = channel.followers + 1)
            val exists = st.channels.any { it.jid == channel.jid }
            st.copy(
                channels = if (exists) st.channels else st.channels + updated,
                directoryChannels = st.directoryChannels.filterNot { it.jid == channel.jid },
            )
        }
        sendCommand(JSONObject().put("type", "FollowChannel").put("jid", channel.jid))
        showToast("Following ${channel.name}")
    }

    fun unfollowChannel(jid: String) {
        _state.update { st -> st.copy(channels = st.channels.filterNot { it.jid == jid }) }
        sendCommand(JSONObject().put("type", "UnfollowChannel").put("jid", jid))
    }

    fun createChannel(name: String, description: String) {
        if (name.isBlank()) return
        val jid = "${System.currentTimeMillis()}@newsletter"
        val ch = Channel(jid, name.trim(), description.trim(), 1L, role = ChannelRole.OWNER, createdAt = System.currentTimeMillis() / 1000L)
        _state.update { st -> st.copy(channels = listOf(ch) + st.channels) }
        sendCommand(JSONObject().put("type", "CreateChannel").put("name", name.trim()).put("description", description.trim()))
        showToast("Channel created")
    }

    fun createCommunity(name: String, description: String) {
        if (name.isBlank()) return
        val jid = "${System.currentTimeMillis()}@g.us"
        val com = Community(jid, name.trim(), description.trim(), 1, listOf(CommunitySubgroup(jid, "Announcements", 1, isDefault = true)))
        _state.update { st -> st.copy(communities = listOf(com) + st.communities) }
        sendCommand(JSONObject().put("type", "CreateCommunity").put("name", name.trim()).put("description", description.trim()))
        showToast("Community created")
    }

    fun addCommunitySubgroup(communityJid: String, subject: String) {
        val trimmed = subject.trim()
        if (trimmed.isEmpty()) return
        val sgJid = "${System.currentTimeMillis()}@g.us"
        val sg = CommunitySubgroup(sgJid, trimmed, 1)
        _state.update { st ->
            st.copy(
                communities = st.communities.map { c ->
                    if (c.jid == communityJid) c.copy(subgroups = c.subgroups + sg) else c
                },
            )
        }
        sendCommand(JSONObject().put("type", "CreateGroup").put("subject", trimmed).put("participants", JSONArray()))
        showToast("Subgroup added")
    }

    fun leaveCommunity(communityJid: String) {
        _state.update { st -> st.copy(communities = st.communities.filterNot { it.jid == communityJid }) }
        showToast("Exited community")
    }

    fun joinCommunityByLink(link: String) {
        val trimmed = link.trim()
        if (trimmed.isEmpty()) return
        val code = trimmed.substringAfterLast('/').take(12).ifBlank { "Community" }
        val existing = _state.value.communities.firstOrNull { it.name.equals(code, ignoreCase = true) || it.jid.contains(code) }
        if (existing != null) {
            showToast("Already in ${existing.name}")
            return
        }
        val jid = "${System.currentTimeMillis()}@g.us"
        val com = Community(
            jid = jid,
            name = "Community $code",
            description = "Joined via invite link ($trimmed)",
            participantCount = 12,
            subgroups = listOf(
                CommunitySubgroup(jid, "Announcements", 12, isDefault = true),
                CommunitySubgroup("${System.currentTimeMillis() + 1}@g.us", "General", 8),
            ),
        )
        _state.update { st -> st.copy(communities = listOf(com) + st.communities) }
        showToast("Joined community")
    }

    fun startCall(chatJid: String, displayName: String, video: Boolean) {
        val callId = UUID.randomUUID().toString().take(8)
        val entry = CallLogEntry(callId, chatJid, displayName, video = video, outgoing = true, missed = false, startedAt = System.currentTimeMillis() / 1000L)
        _state.update {
            it.copy(
                calls = listOf(entry) + it.calls,
                activeCall = ActiveCall(callId, chatJid, displayName, video = video, incoming = false, phase = CallPhase.RINGING, cameraOn = video),
            )
        }
        sendCommand(JSONObject().put("type", "StartCall").put("chat_jid", chatJid).put("video", video))
        if (_state.value.isDemo) {
            scope.launch {
                delay(1600L)
                _state.update { st ->
                    if (st.activeCall?.callId == callId) st.copy(activeCall = st.activeCall.copy(phase = CallPhase.ACTIVE)) else st
                }
                while (_state.value.activeCall?.callId == callId && _state.value.activeCall?.phase == CallPhase.ACTIVE) {
                    delay(1000L)
                    _state.update { st ->
                        if (st.activeCall?.callId == callId) st.copy(activeCall = st.activeCall.copy(seconds = st.activeCall.seconds + 1)) else st
                    }
                }
            }
        }
    }

    fun toggleCallMute() = _state.update { st ->
        val next = !(st.activeCall?.muted ?: false)
        sendCommand(JSONObject().put("type", "SetCallMuted").put("muted", next))
        st.copy(activeCall = st.activeCall?.copy(muted = next))
    }

    fun toggleCallSpeaker() = _state.update { st ->
        val next = !(st.activeCall?.speaker ?: false)
        sendCommand(JSONObject().put("type", "SetCallSpeaker").put("speaker", next))
        st.copy(activeCall = st.activeCall?.copy(speaker = next))
    }

    fun toggleCallCamera() = _state.update { st ->
        val next = !(st.activeCall?.cameraOn ?: false)
        sendCommand(JSONObject().put("type", "SetCallVideo").put("on", next))
        st.copy(activeCall = st.activeCall?.copy(cameraOn = next))
    }

    fun endCall() {
        _state.update { it.copy(activeCall = null) }
        sendCommand(JSONObject().put("type", "EndCall"))
    }

    fun saveLabel(name: String, colorIndex: Int, existingId: String? = null) {
        if (name.isBlank()) return
        val id = existingId ?: "lbl-${System.currentTimeMillis()}"
        val lbl = ChatLabel(id, name.trim().take(100), colorIndex)
        _state.update { st ->
            val next = if (existingId != null) st.labels.map { if (it.id == existingId) lbl else it } else st.labels + lbl
            st.copy(labels = next)
        }
        sendCommand(JSONObject().put("type", "SaveLabel").put("label_id", id).put("name", lbl.name).put("color", colorIndex))
    }

    fun deleteLabel(labelId: String) {
        _state.update { st ->
            st.copy(
                labels = st.labels.filterNot { it.id == labelId },
                chats = st.chats.map { it.copy(labelIds = it.labelIds - labelId) },
            )
        }
        sendCommand(JSONObject().put("type", "DeleteLabel").put("label_id", labelId))
    }

    fun saveQuickReply(shortcut: String, message: String, existingId: String? = null) {
        val sc = shortcut.trim().removePrefix("/")
        if (sc.isBlank() || message.isBlank()) return
        val id = existingId ?: "qr-${System.currentTimeMillis()}"
        val qr = QuickReply(id, sc, message.trim())
        _state.update { st ->
            val next = if (existingId != null) st.quickReplies.map { if (it.id == existingId) qr else it } else st.quickReplies + qr
            st.copy(quickReplies = next)
        }
        sendCommand(JSONObject().put("type", "SaveQuickReply").put("id", id).put("shortcut", sc).put("message", qr.message).put("keywords", JSONArray()).put("count", 0))
    }

    fun deleteQuickReply(id: String) {
        _state.update { st -> st.copy(quickReplies = st.quickReplies.filterNot { it.id == id }) }
        sendCommand(JSONObject().put("type", "DeleteQuickReply").put("id", id))
    }

    fun updateOwnProfile(name: String, about: String) {
        _state.update { st -> st.copy(ownProfile = st.ownProfile.copy(name = name.trim(), about = about.trim())) }
        sendCommand(JSONObject().put("type", "UpdateOwnProfile").put("name", name.trim()).put("about", about.trim()))
        showToast("Profile updated")
    }

    fun recordBug(subsystem: String, operation: String, rawMsg: String, severity: BugSeverity = BugSeverity.ERROR) {
        val msg = NativeBridge.safeScrub(rawMsg)
        val fp = "$subsystem:$operation:${msg.take(48)}".hashCode().toString(16)
        val now = System.currentTimeMillis() / 1000L
        _state.update { st ->
            val existing = st.bugIssues.firstOrNull { it.fingerprint == fp }
            val next = if (existing != null) {
                st.bugIssues.map { if (it.fingerprint == fp) it.copy(count = it.count + 1, lastSeen = now, state = if (it.state == BugState.FIXED) BugState.NEW else it.state) else it }
            } else {
                listOf(BugIssue(fp, subsystem, operation, msg, severity, BugState.NEW, 1, now, now)) + st.bugIssues.take(49)
            }
            settingsStore.saveBugIssues(next)
            st.copy(bugIssues = next)
        }
    }

    fun clearBugIssues() {
        settingsStore.saveBugIssues(emptyList())
        _state.update { it.copy(bugIssues = emptyList()) }
    }

    fun calculateCacheBytes(): Long {
        fun dirSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirSize(it) } ?: 0L else f.length()
        return dirSize(context.cacheDir)
    }

    fun clearCache() {
        context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        showToast("Cache cleared")
    }

    // ------------------------------------------------------------------
    // Extended Business, Group, Broadcast, Status, Search & Update Actions
    // ------------------------------------------------------------------
    fun addToCart(businessJid: String, product: BusinessProduct) {
        _state.update { st ->
            val existing = st.cart.firstOrNull { it.businessJid == businessJid && it.product.id == product.id }
            val next = if (existing != null) {
                st.cart.map {
                    if (it.businessJid == businessJid && it.product.id == product.id)
                        it.copy(quantity = (it.quantity + 1).coerceAtMost(99))
                    else it
                }
            } else {
                st.cart + CartItem(businessJid, product, 1)
            }
            st.copy(cart = next)
        }
        showToast("Added ${product.name} to cart")
    }

    fun setCartQuantity(businessJid: String, productId: String, qty: Int) {
        _state.update { st ->
            val next = if (qty <= 0) st.cart.filterNot { it.businessJid == businessJid && it.product.id == productId }
            else st.cart.map {
                if (it.businessJid == businessJid && it.product.id == productId) it.copy(quantity = qty.coerceAtMost(99)) else it
            }
            st.copy(cart = next)
        }
    }

    fun submitCartOrder(businessJid: String) {
        val items = _state.value.cart.filter { it.businessJid == businessJid }
        if (items.isEmpty()) return
        val total = items.sumOf { (it.product.saleAmount1000 ?: it.product.priceAmount1000 ?: 0L) * it.quantity }
        val orderId = "ORD-${(1000..9999).random()}"
        val details = OrderDetails(
            orderId = orderId,
            items = items.map { OrderItem(it.product.name, it.product.saleAmount1000 ?: it.product.priceAmount1000 ?: 0L, it.product.currency, it.quantity) },
            subtotal1000 = total,
            total1000 = total,
            currency = items.first().product.currency,
        )
        _state.update { st ->
            st.copy(
                cart = st.cart.filterNot { it.businessJid == businessJid },
                orders = listOf(details) + st.orders,
                orderDetails = st.orderDetails + (orderId to details),
            )
        }
        sendText(businessJid, "Order #$orderId (${items.sumOf { it.quantity }} items) — ${FormatUtils.formatMoney(total, details.currency)}")
        showToast("Order #$orderId prepared in chat")
    }

    fun updateOwnBusinessProfile(profile: BusinessProfile) {
        _state.update { it.copy(ownBusinessProfile = profile) }
        sendCommand(
            JSONObject()
                .put("type", "UpdateOwnBusinessProfile")
                .put("description", profile.description)
                .put("email", profile.email ?: JSONObject.NULL)
                .put("address", profile.address ?: JSONObject.NULL)
                .put("websites", JSONArray(profile.websites))
                .put("categories", JSONArray(profile.categories.map { it.id })),
        )
        showToast("Business profile saved")
    }

    fun createCustomList(name: String, colorIndex: Int, chatJids: Set<String>) {
        if (name.isBlank()) return
        val id = "lbl-${System.currentTimeMillis()}"
        val lbl = ChatLabel(id, name.trim().take(100), colorIndex)
        _state.update { st ->
            st.copy(
                labels = st.labels + lbl,
                chats = st.chats.map { if (it.jid in chatJids) it.copy(labelIds = it.labelIds + id) else it },
            )
        }
        sendCommand(JSONObject().put("type", "SaveLabel").put("label_id", id).put("name", lbl.name).put("color", colorIndex))
        chatJids.forEach { jid ->
            sendCommand(JSONObject().put("type", "SetChatLabel").put("label_id", id).put("chat_jid", jid).put("labeled", true))
        }
        showToast("List '${lbl.name}' created")
    }

    fun createBroadcastList(name: String, recipientJids: List<String>) {
        if (name.isBlank() || recipientJids.isEmpty()) return
        val bc = BroadcastList("bc-${System.currentTimeMillis()}", name.trim(), recipientJids)
        _state.update { it.copy(broadcastLists = listOf(bc) + it.broadcastLists) }
        showToast("Broadcast list created (local)")
    }

    fun deleteBroadcastList(id: String) {
        _state.update { it.copy(broadcastLists = it.broadcastLists.filterNot { b -> b.id == id }) }
    }

    fun updateGroupPermissions(chatJid: String, perms: GroupPermissions) {
        _state.update { it.copy(groupPermissions = it.groupPermissions + (chatJid to perms)) }
        sendCommand(JSONObject().put("type", "SetGroupAnnounce").put("chat_jid", chatJid).put("announce", perms.announceOnly))
        sendCommand(JSONObject().put("type", "SetGroupLocked").put("chat_jid", chatJid).put("locked", perms.editInfoLocked))
        sendCommand(JSONObject().put("type", "SetMembershipApproval").put("chat_jid", chatJid).put("enabled", perms.approvalRequired))
        sendCommand(JSONObject().put("type", "SetGroupMemberAddMode").put("chat_jid", chatJid).put("admins_only", perms.memberAddAdminsOnly))
        sendCommand(JSONObject().put("type", "SetGroupMemberLinkMode").put("chat_jid", chatJid).put("admins_only", perms.memberLinkAdminsOnly))
        sendCommand(JSONObject().put("type", "SetGroupLimitSharing").put("chat_jid", chatJid).put("enabled", perms.limitSharing))
        sendCommand(JSONObject().put("type", "SetGroupAllowAdminReports").put("chat_jid", chatJid).put("allow", perms.allowAdminReports))
    }

    fun addGroupParticipants(chatJid: String, memberJids: List<String>) {
        val current = _state.value.groupMembers[chatJid].orEmpty()
        val added = memberJids.filter { j -> current.none { it.jid == j } }.map { jid ->
            val name = _state.value.chats.firstOrNull { it.jid == jid }?.title ?: jid.substringBefore('@')
            GroupMember(jid, name)
        }
        _state.update { it.copy(groupMembers = it.groupMembers + (chatJid to (current + added))) }
        sendCommand(JSONObject().put("type", "GroupParticipants").put("chat_jid", chatJid).put("participants", JSONArray(memberJids)).put("op", "Add"))
        showToast("Added ${added.size} member(s)")
    }

    fun reviewJoinRequest(chatJid: String, participantJid: String, approve: Boolean) {
        val reqs = _state.value.groupJoinRequests[chatJid].orEmpty()
        val target = reqs.firstOrNull { it.first == participantJid }
        _state.update { st ->
            val nextReqs = reqs.filterNot { it.first == participantJid }
            val curMembers = st.groupMembers[chatJid].orEmpty()
            val nextMembers = if (approve && target != null) curMembers + GroupMember(target.first, target.second) else curMembers
            st.copy(
                groupJoinRequests = st.groupJoinRequests + (chatJid to nextReqs),
                groupMembers = st.groupMembers + (chatJid to nextMembers),
            )
        }
        sendCommand(JSONObject().put("type", "ReviewJoinRequest").put("chat_jid", chatJid).put("participant", participantJid).put("approve", approve))
        showToast(if (approve) "Member approved" else "Request declined")
    }

    fun resetGroupInviteLink(chatJid: String) {
        val link = "https://chat.whatsapp.com/WN${(100000..999999).random()}"
        _state.update { it.copy(groupInviteLinks = it.groupInviteLinks + (chatJid to link)) }
        sendCommand(JSONObject().put("type", "FetchGroupInviteLink").put("chat_jid", chatJid).put("reset", true))
        showToast("Invite link reset")
    }

    fun toggleStatusMute(authorJid: String) {
        var nextMuted = false
        _state.update { st ->
            val cur = st.statuses.firstOrNull { it.authorJid == authorJid }?.muted ?: false
            nextMuted = !cur
            st.copy(statuses = st.statuses.map { if (it.authorJid == authorJid) it.copy(muted = nextMuted) else it })
        }
        sendCommand(
            JSONObject()
                .put("type", "SetStatusMute")
                .put("author_jid", authorJid)
                .put("muted", nextMuted),
        )
    }

    fun deleteStatus(statusId: String) {
        _state.update { st -> st.copy(statuses = st.statuses.filterNot { it.id == statusId }) }
        if (!_state.value.isDemo) runCatching { archiveDb.deleteStatus(statusId) }
        sendCommand(JSONObject().put("type", "DeleteStatus").put("message_id", statusId).put("recipients", statusRecipients()))
    }

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        _state.update { st ->
            st.copy(recentSearches = (listOf(q) + st.recentSearches.filterNot { it.equals(q, ignoreCase = true) }).take(10))
        }
    }

    fun removeRecentSearch(query: String) {
        _state.update { st -> st.copy(recentSearches = st.recentSearches.filterNot { it == query }) }
    }

    fun clearRecentSearches() = _state.update { it.copy(recentSearches = emptyList()) }

    fun updateChannelInfo(jid: String, name: String, description: String) {
        _state.update { st ->
            st.copy(channels = st.channels.map { if (it.jid == jid) it.copy(name = name.trim(), description = description.trim()) else it })
        }
        sendCommand(JSONObject().put("type", "UpdateChannelInfo").put("jid", jid).put("name", name.trim()).put("description", description.trim()))
        showToast("Channel updated")
    }

    fun checkForUpdates() {
        _state.update { it.copy(updateState = UpdateCheckState.CHECKING, updateProgress = 0f) }
        scope.launch {
            delay(900L)
            _state.update { it.copy(updateState = UpdateCheckState.UP_TO_DATE) }
        }
    }

    fun dismissUpdateState() = _state.update { it.copy(updateState = UpdateCheckState.IDLE) }

    fun computeStorageBreakdown(): Map<String, Long> =
        MediaPersistenceManager.storageBreakdown(context)

    // ------------------------------------------------------------------
    // Internal helpers & BridgeEvent dispatcher
    // ------------------------------------------------------------------
    private fun appendMessage(msg: Message) {
        _state.update { st ->
            val list = st.messagesByChat[msg.chatJid].orEmpty() + msg
            val preview = RichTextParser.flattenPreview(msg.body)
            val chats = st.chats.map {
                if (it.jid == msg.chatJid) it.copy(preview = preview, previewDelivery = msg.delivery, timestamp = msg.timestamp) else it
            }.sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp })
            st.copy(chats = chats, messagesByChat = st.messagesByChat + (msg.chatJid to list))
        }
        if (!_state.value.isDemo) runCatching { archiveDb.upsertMessage(msg) }
    }

    private fun updateChat(jid: String, fn: (Chat) -> Chat) {
        _state.update { st ->
            val updated = st.chats.map { if (it.jid == jid) fn(it) else it }
                .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp })
            st.copy(chats = updated)
        }
    }

    private fun processEventBatch(arr: JSONArray) {
        val current = _state.value
        val result = applyBridgeEventBatch(
            initial = current,
            events = arr,
            activeOpenChatJid = activeOpenChatJid,
            nowMs = System.currentTimeMillis(),
            mediaCacheDir = File(context.cacheDir, "media"),
            isDemo = current.isDemo,
            appContext = context,
        )

        // Record any captured media refs for on-demand downloads.
        if (result.mediaRefs.isNotEmpty()) {
            mediaRefsByMessage.putAll(result.mediaRefs)
        }

        // Persist all SQLite mutations in ONE WAL transaction.
        if (!current.isDemo && result.hasDbMutations) {
            runCatching {
                archiveDb.runInTransaction {
                    result.deletedChats.forEach { archiveDb.deleteChat(it) }
                    result.clearedChats.forEach { (jid, keepStarred) -> archiveDb.clearChat(jid, keepStarred) }
                    result.deletedMessages.forEach { (jid, id) -> archiveDb.deleteMessage(jid, id) }
                    result.dirtyChats.values.forEach { archiveDb.upsertChat(it) }
                    result.dirtyMessages.forEach { archiveDb.upsertMessage(it) }
                    result.dirtyCalls.forEach { archiveDb.upsertCall(it) }
                    if (result.replacedLabels != null) {
                        archiveDb.replaceLabelsAndMappings(result.replacedLabels.first, result.replacedLabels.second)
                    } else {
                        result.deletedLabels.forEach { archiveDb.deleteLabel(it) }
                        result.dirtyLabels.forEach { archiveDb.upsertLabel(it) }
                        result.dirtyChatLabels.forEach { (jid, lid, labeled) ->
                            archiveDb.setChatLabel(jid, lid, labeled)
                        }
                    }
                    result.deletedQuickReplies.forEach { archiveDb.deleteQuickReply(it) }
                    result.dirtyQuickReplies.forEach { archiveDb.upsertQuickReply(it) }
                    result.deletedStatuses.forEach { archiveDb.deleteStatus(it) }
                    result.dirtyStatuses.forEach { archiveDb.upsertStatus(it) }
                }
            }.onFailure {
                recordBug("archive", "batch_tx", it.message ?: "sqlite batch error", BugSeverity.WARNING)
            }
        }

        // Persist updated settings (PrivacyState / default disappearing timer).
        if (result.settingsChanged) {
            runCatching { settingsStore.saveSettings(result.nextState.settings) }
        }

        // Publish ONE StateFlow update for the entire batch.
        _state.update { result.nextState }

        // Apply side effects cleanly after state commit.
        if (result.syncActivitySeen) {
            lastSyncActivityMs = System.currentTimeMillis()
        }
        result.pairedStateChange?.let { paired ->
            if (paired) {
                settingsStore.clearRegisteredAccount()
                settingsStore.setSlotPaired(result.nextState.settings.activeSlot, true)
                offlineSyncDone = false
                lastSyncActivityMs = System.currentTimeMillis()
                WhatsAppKeepAliveService.start(context, "Syncing your WhatsApp chats…")
                triggerPostConnectSync()
                startSyncKeepAliveWatchdog()
            } else {
                settingsStore.setSlotPaired(result.nextState.settings.activeSlot, false)
                syncKeepAliveJob?.cancel()
                WhatsAppKeepAliveService.stop(context)
            }
        }
        result.keepAliveText?.let { text ->
            WhatsAppKeepAliveService.start(context, text)
        }
        if (result.stopKeepAlive) {
            WhatsAppKeepAliveService.stop(context)
        }
        if (result.offlineSyncCompleted) {
            offlineSyncDone = true
            // Do NOT stop keep-alive immediately on OfflineSyncCompleted: HistorySync chunks
            // often keep arriving from the phone afterwards. Let syncKeepAliveJob settle cleanly.
            if (!result.nextState.isSyncingHistory && (result.nextState.syncPercent == null || result.nextState.syncPercent >= 100)) {
                WhatsAppKeepAliveService.stop(context)
            }
        }
        if (result.stopSessionOnQrExpired) {
            stopSession()
        }
        result.bugs.forEach { (sub, op, msg, sev) ->
            recordBug(sub, op, msg, sev)
        }
        result.avatarRequests.forEach { jid ->
            if (result.resetAvatarRequests.contains(jid)) {
                synchronized(requestedAvatars) { requestedAvatars.remove(jid) }
            }
            maybeRequestAvatar(jid)
        }
        result.followUpCommands.forEach { cmd ->
            sendCommand(cmd)
        }
        result.resolvedStatusIds.forEach { sid ->
            activeStatusFetchJobs.remove(sid)?.cancel()
        }
        if (!current.isDemo && result.newIncomingMessages.isNotEmpty()) {
            val stNext = result.nextState
            result.newIncomingMessages.forEach { msg ->
                val chat = stNext.chats.firstOrNull { it.jid == msg.chatJid } ?: return@forEach
                val resolvedChat = ContactNameResolver.resolve(chat, stNext.settings.contactNameFormat).primary
                val resolvedSender = if (chat.kind == ChatKind.GROUP) {
                    ContactNameResolver.resolveForJid(stNext.chats, msg.senderJid ?: msg.chatJid, stNext.settings.contactNameFormat, msg.sender)
                } else resolvedChat
                PLifeNotificationManager.notifyIncomingMessage(context, chat, msg, resolvedChat, resolvedSender, stNext.settings)
            }
        }
        result.mediaNotifications.forEach { (title, text, jid) ->
            PLifeNotificationManager.notifyMediaEvent(context, result.nextState.settings, title, text, jid)
        }
        if (current.connectionBanner != result.nextState.connectionBanner) {
            when (result.nextState.connectionBanner) {
                ConnectionBannerState.OFFLINE ->
                    PLifeNotificationManager.notifyAppEvent(context, result.nextState.settings, 9001, "P Life", "Connection lost — offline messages remain available.")
                ConnectionBannerState.ONLINE -> if (current.connectionBanner == ConnectionBannerState.OFFLINE || current.connectionBanner == ConnectionBannerState.RECONNECTING) {
                    PLifeNotificationManager.notifyAppEvent(context, result.nextState.settings, 9001, "P Life", "Connected to WhatsApp")
                }
                else -> {}
            }
        }
        result.toasts.lastOrNull()?.let { showToast(it) }
    }

    internal data class BatchResult(
        val nextState: AppState,
        val dirtyChats: Map<String, Chat> = emptyMap(),
        val deletedChats: Set<String> = emptySet(),
        val clearedChats: List<Pair<String, Boolean>> = emptyList(),
        val dirtyMessages: List<Message> = emptyList(),
        val deletedMessages: List<Pair<String, String>> = emptyList(),
        val dirtyCalls: List<CallLogEntry> = emptyList(),
        val dirtyLabels: List<ChatLabel> = emptyList(),
        val deletedLabels: Set<String> = emptySet(),
        val dirtyChatLabels: List<Triple<String, String, Boolean>> = emptyList(),
        val replacedLabels: Pair<List<ChatLabel>, List<Pair<String, String>>>? = null,
        val dirtyQuickReplies: List<QuickReply> = emptyList(),
        val deletedQuickReplies: Set<String> = emptySet(),
        val dirtyStatuses: List<StatusPost> = emptyList(),
        val deletedStatuses: Set<String> = emptySet(),
        val mediaRefs: Map<Pair<String, String>, JSONObject> = emptyMap(),
        val settingsChanged: Boolean = false,
        val syncActivitySeen: Boolean = false,
        val pairedStateChange: Boolean? = null,
        val keepAliveText: String? = null,
        val stopKeepAlive: Boolean = false,
        val offlineSyncCompleted: Boolean = false,
        val stopSessionOnQrExpired: Boolean = false,
        val avatarRequests: Set<String> = emptySet(),
        val resetAvatarRequests: Set<String> = emptySet(),
        val followUpCommands: List<JSONObject> = emptyList(),
        val resolvedStatusIds: Set<String> = emptySet(),
        val newIncomingMessages: List<Message> = emptyList(),
        val mediaNotifications: List<Triple<String, String, String?>> = emptyList(),
        val bugs: List<BatchBug> = emptyList(),
        val toasts: List<String> = emptyList(),
    ) {
        val hasDbMutations: Boolean
            get() = dirtyChats.isNotEmpty() || deletedChats.isNotEmpty() || clearedChats.isNotEmpty() ||
                dirtyMessages.isNotEmpty() || deletedMessages.isNotEmpty() || dirtyCalls.isNotEmpty() ||
                dirtyLabels.isNotEmpty() || deletedLabels.isNotEmpty() || dirtyChatLabels.isNotEmpty() ||
                replacedLabels != null || dirtyQuickReplies.isNotEmpty() || deletedQuickReplies.isNotEmpty() ||
                dirtyStatuses.isNotEmpty() || deletedStatuses.isNotEmpty()
    }

    internal data class BatchBug(val subsystem: String, val operation: String, val message: String, val severity: BugSeverity)

    companion object {
        const val STATUS_BROADCAST_JID = "status@broadcast"

        internal fun isRawTitle(title: String, jid: String): Boolean {
            val t = title.trim()
            if (t.isEmpty()) return true
            val user = jid.substringBefore('@')
            return t == user || t == "+$user" || t == jid
        }

        private fun sortChats(chats: Collection<Chat>): List<Chat> =
            chats.sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp })

        private fun saveMediaBytes(mediaCacheDir: File?, chatJid: String, messageId: String, ext: String, b64: String): String? {
            if (mediaCacheDir == null || b64.isBlank()) return null
            return runCatching {
                mediaCacheDir.mkdirs()
                val safeId = messageId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64)
                val outFile = File(mediaCacheDir, "${chatJid.hashCode()}_${safeId}.$ext")
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                outFile.writeBytes(bytes)
                outFile.absolutePath
            }.getOrNull()
        }

        private fun decodeWaveform(b64: String?): List<Float> {
            if (b64.isNullOrBlank()) return emptyList()
            return runCatching {
                val bytes = Base64.decode(b64, Base64.DEFAULT)
                bytes.map { ((it.toInt() and 0xFF) / 255f).coerceIn(0.05f, 1f) }
            }.getOrDefault(emptyList())
        }

        internal fun applyBridgeEventBatch(
            initial: AppState,
            events: JSONArray,
            activeOpenChatJid: String? = null,
            nowMs: Long = System.currentTimeMillis(),
            mediaCacheDir: File? = null,
            isDemo: Boolean = false,
            appContext: Context? = null,
        ): BatchResult {
            var st = initial
            val chatsByJid = LinkedHashMap<String, Chat>(initial.chats.size + 16)
            initial.chats.forEach { chatsByJid[it.jid] = it }
            var chatsDirtySort = false

            val msgsByChat = HashMap<String, MutableList<Message>>(initial.messagesByChat.size + 8)
            val dirtyMsgChats = mutableSetOf<String>()

            fun getMsgs(chatJid: String): MutableList<Message> =
                msgsByChat.getOrPut(chatJid) { st.messagesByChat[chatJid].orEmpty().toMutableList() }

            val callsById = LinkedHashMap<String, CallLogEntry>()
            initial.calls.forEach { callsById[it.id] = it }
            var callsChanged = false

            val labelsById = LinkedHashMap<String, ChatLabel>()
            initial.labels.forEach { labelsById[it.id] = it }
            var labelsChanged = false

            val quickRepliesById = LinkedHashMap<String, QuickReply>()
            initial.quickReplies.forEach { quickRepliesById[it.id] = it }
            var quickRepliesChanged = false

            val channelsByJid = LinkedHashMap<String, Channel>()
            initial.channels.forEach { channelsByJid[it.jid] = it }
            var channelsChanged = false

            val communitiesByJid = LinkedHashMap<String, Community>()
            initial.communities.forEach { communitiesByJid[it.jid] = it }
            var communitiesChanged = false

            val statusesList = initial.statuses.toMutableList()
            var statusesChanged = false

            val dirtyChats = LinkedHashMap<String, Chat>()
            val deletedChats = LinkedHashSet<String>()
            val clearedChats = ArrayList<Pair<String, Boolean>>()
            val dirtyMessages = ArrayList<Message>()
            val deletedMessages = ArrayList<Pair<String, String>>()
            val dirtyCalls = ArrayList<CallLogEntry>()
            val dirtyLabels = ArrayList<ChatLabel>()
            val deletedLabels = LinkedHashSet<String>()
            val dirtyChatLabels = ArrayList<Triple<String, String, Boolean>>()
            var replacedLabels: Pair<List<ChatLabel>, List<Pair<String, String>>>? = null
            val dirtyQuickReplies = ArrayList<QuickReply>()
            val deletedQuickReplies = LinkedHashSet<String>()
            val dirtyStatuses = ArrayList<StatusPost>()
            val deletedStatuses = LinkedHashSet<String>()
            val mediaRefs = HashMap<Pair<String, String>, JSONObject>()

            var settingsChanged = false
            var syncActivitySeen = false
            var pairedStateChange: Boolean? = null
            var keepAliveText: String? = null
            var stopKeepAlive = false
            var offlineSyncCompleted = false
            var stopSessionOnQrExpired = false

            val avatarRequests = LinkedHashSet<String>()
            val resetAvatarRequests = LinkedHashSet<String>()
            val followUpCommands = ArrayList<JSONObject>()
            val resolvedStatusIds = LinkedHashSet<String>()
            val newIncomingMessages = ArrayList<Message>()
            val mediaNotifications = ArrayList<Triple<String, String, String?>>()
            val bugs = ArrayList<BatchBug>()
            val toasts = ArrayList<String>()

            fun markChatDirty(c: Chat) {
                chatsByJid[c.jid] = c
                dirtyChats[c.jid] = c
                chatsDirtySort = true
            }

            fun updateChatLocal(jid: String, persist: Boolean = false, fn: (Chat) -> Chat) {
                val existing = chatsByJid[jid] ?: return
                val updated = fn(existing)
                if (updated != existing) {
                    chatsByJid[jid] = updated
                    chatsDirtySort = true
                    if (persist) dirtyChats[jid] = updated
                }
            }

            fun resolveName(jid: String): String {
                val chatTitle = chatsByJid[jid]?.title
                if (!chatTitle.isNullOrBlank() && !isRawTitle(chatTitle, jid)) return chatTitle
                val saved = st.savedContacts.firstOrNull { it.first == jid }?.second
                if (!saved.isNullOrBlank()) return saved
                val user = jid.substringBefore('@')
                return if (user.all { it.isDigit() } && user.isNotEmpty()) "+$user" else user
            }

            fun upsertMediaLocalPath(chatJid: String, msgId: String, localPath: String, mimeType: String? = null, sha256: String? = null) {
                if (chatJid == STATUS_BROADCAST_JID) {
                    resolvedStatusIds += msgId
                    val sIdx = statusesList.indexOfFirst { it.id == msgId }
                    if (sIdx >= 0) {
                        val updated = statusesList[sIdx].copy(
                            localPath = localPath,
                            mimeType = mimeType ?: statusesList[sIdx].mimeType,
                            mediaLoading = false,
                            mediaState = MediaDownloadState.CACHED,
                            mediaError = null,
                            mediaSha256 = sha256 ?: statusesList[sIdx].mediaSha256,
                        )
                        statusesList[sIdx] = updated
                        dirtyStatuses += updated
                        statusesChanged = true
                    }
                    return
                }
                val list = getMsgs(chatJid)
                val idx = list.indexOfFirst { it.id == msgId }
                if (idx >= 0) {
                    val m = list[idx]
                    val mc = m.content as? MessageContent.Media ?: return
                    val updated = m.copy(
                        content = mc.copy(
                            localPath = localPath,
                            downloadState = MediaDownloadState.CACHED,
                            mediaError = null,
                            mediaSha256 = sha256 ?: mc.mediaSha256,
                        ),
                    )
                    list[idx] = updated
                    dirtyMsgChats.add(chatJid)
                    dirtyMessages.add(updated)
                }
            }

            fun markMediaFailed(chatJid: String, msgId: String, errorMsg: String) {
                if (chatJid == STATUS_BROADCAST_JID) {
                    resolvedStatusIds += msgId
                    val sIdx = statusesList.indexOfFirst { it.id == msgId }
                    if (sIdx >= 0) {
                        val cur = statusesList[sIdx]
                        val nextState = if (!cur.thumbnailB64.isNullOrBlank()) MediaDownloadState.PREVIEW_ONLY else MediaDownloadState.FAILED
                        val updated = cur.copy(
                            mediaLoading = false,
                            mediaState = nextState,
                            mediaError = errorMsg.ifBlank { "Status media unavailable" },
                        )
                        statusesList[sIdx] = updated
                        dirtyStatuses += updated
                        statusesChanged = true
                    }
                    return
                }
                val list = getMsgs(chatJid)
                val idx = list.indexOfFirst { it.id == msgId }
                if (idx >= 0) {
                    val m = list[idx]
                    val mc = m.content as? MessageContent.Media ?: return
                    val updated = m.copy(content = mc.copy(downloadState = MediaDownloadState.FAILED, mediaError = errorMsg.ifBlank { "Download failed" }))
                    list[idx] = updated
                    dirtyMsgChats.add(chatJid)
                    dirtyMessages.add(updated)
                    mediaNotifications += Triple("Media download failed", errorMsg.ifBlank { "Could not download attachment" }, chatJid)
                }
            }

            for (i in 0 until events.length()) {
                val ev = runCatching { events.getJSONObject(i) }.getOrNull() ?: continue
                val evType = ev.optString("type")
                runCatching {
                    when (evType) {
                        "QrCode" -> {
                            val payload = ev.optString("payload")
                            val mat = ev.optJSONObject("matrix")?.let {
                                QrMatrix(it.optInt("size"), it.optString("modules"))
                            }
                            st = st.copy(
                                whatsappServerReady = true,
                                connectPhase = if (st.isRequestingPairCode || !st.pairCode.isNullOrBlank()) ConnectPhase.PHONE else ConnectPhase.QR,
                                qrPayload = payload,
                                qrMatrix = mat,
                                qrReceivedAtMs = nowMs,
                                qrExpired = false,
                                connectionStatusDetail = null,
                            )
                        }
                        "QrExpired" -> {
                            val hasActivePairFlow = !st.pairCode.isNullOrBlank() || st.isRequestingPairCode
                            st = st.copy(
                                qrExpired = true,
                                whatsappServerReady = if (hasActivePairFlow) st.whatsappServerReady else false,
                            )
                            if (!hasActivePairFlow) stopSessionOnQrExpired = true
                        }
                        "PairCode" -> {
                            val code = ev.optString("code")
                            st = st.copy(
                                whatsappServerReady = true,
                                connectPhase = ConnectPhase.PHONE,
                                pairCode = code,
                                isRequestingPairCode = false,
                                pairError = null,
                                connectionStatusDetail = null,
                            )
                            if (code.isNotBlank()) {
                                keepAliveText = "Enter code $code in WhatsApp → Linked devices"
                            }
                        }
                        "PasskeyConfirmation" -> {
                            st = st.copy(
                                whatsappServerReady = true,
                                connectPhase = ConnectPhase.PASSKEY,
                                passkeyCode = ev.optString("code"),
                            )
                        }
                        "PasskeyFailed" -> {
                            val msg = ev.optString("message", "Passkey verification failed")
                            st = st.copy(isRequestingPairCode = false, pairError = msg)
                            if (!st.isLinked) stopKeepAlive = true
                            toasts += msg
                        }
                        "Connected" -> {
                            pairedStateChange = true
                            syncActivitySeen = true
                            st = st.copy(
                                whatsappServerReady = true,
                                isLinked = true,
                                isLocalOnly = false,
                                hasSavedSession = true,
                                isRequestingPairCode = false,
                                pairError = null,
                                connectionStatusDetail = null,
                                connectionBanner = ConnectionBannerState.ONLINE,
                                isSyncingHistory = true,
                            )
                        }
                        "LoggedOut" -> {
                            pairedStateChange = false
                            st = st.copy(
                                whatsappServerReady = false,
                                isLinked = false,
                                isLocalOnly = false,
                                hasSavedSession = false,
                                isSyncingHistory = false,
                                syncPercent = null,
                                isRequestingPairCode = false,
                                pairCode = null,
                                connectPhase = ConnectPhase.PHONE,
                                qrPayload = null,
                                qrMatrix = null,
                                qrReceivedAtMs = 0L,
                            )
                        }
                        "AccountRestricted" -> toasts += "WhatsApp temporarily restricted sending on this account."
                        "MetaAiOffered" -> st = st.copy(metaAiOfferedJid = ev.optString("chat_jid").ifBlank { st.metaAiOfferedJid })
                        "ConnectionLost" -> {
                            val reason = ev.optString("reason").ifBlank { null }
                            st = st.copy(
                                whatsappServerReady = false,
                                connectionStatusDetail = reason,
                                connectionBanner = ConnectionBannerState.RECONNECTING,
                            )
                        }
                        "SyncProgress" -> {
                            val pct = if (ev.isNull("percent")) null else ev.optInt("percent")
                            syncActivitySeen = true
                            st = st.copy(
                                syncPercent = pct,
                                isSyncingHistory = pct == null || pct < 100,
                            )
                            if (pct != null && pct < 100) {
                                keepAliveText = "Syncing WhatsApp chats… $pct%"
                            }
                        }
                        "SyncCompleted" -> {
                            offlineSyncCompleted = true
                            st = st.copy(connectionBanner = ConnectionBannerState.ONLINE)
                        }
                        "SyncInterrupted" -> st = st.copy(connectionBanner = ConnectionBannerState.SYNC_PAUSED)
                        "TemporaryBan" -> st = st.copy(connectionBanner = ConnectionBannerState.BANNED)
                        "Crashed" -> {
                            val summary = ev.optString("summary", "Backend restarted")
                            bugs += BatchBug("backend", "crash", summary, BugSeverity.CRITICAL)
                            if (!st.isLinked) stopKeepAlive = true
                            st = st.copy(
                                connectionBanner = ConnectionBannerState.CRASHED,
                                isRequestingPairCode = false,
                                pairError = summary,
                            )
                        }
                        "Error" -> {
                            val msg = ev.optString("message", "Unknown error")
                            bugs += BatchBug("backend", "error", msg, BugSeverity.ERROR)
                            if (!st.isLinked) stopKeepAlive = true
                            st = st.copy(isRequestingPairCode = false, pairError = msg)
                            toasts += msg
                        }
                        "OwnProfile" -> ev.optJSONObject("profile")?.let { p ->
                            st = st.copy(
                                ownProfile = OwnProfileState(
                                    name = p.optString("name", st.ownProfile.name),
                                    jid = p.optString("jid"),
                                    lid = p.optString("lid"),
                                    about = p.optString("about"),
                                    username = p.optString("username").ifBlank { null },
                                    photoB64 = p.optString("photo").ifBlank { st.ownProfile.photoB64 },
                                ),
                            )
                        }
                        "ChatUpsert" -> ev.optJSONObject("chat")?.let { c ->
                            syncActivitySeen = true
                            val jid = c.optString("jid")
                            if (jid.isNotBlank()) {
                                val kind = when (c.optString("kind")) {
                                    "Group" -> ChatKind.GROUP
                                    "Channel" -> ChatKind.CHANNEL
                                    "Broadcast" -> ChatKind.BROADCAST
                                    else -> ChatKind.DM
                                }
                                val existing = chatsByJid[jid]
                                val incomingTitle = c.optString("title", jid.substringBefore('@'))
                                val incomingPreview = RichTextParser.flattenPreview(c.optString("preview"))
                                val incomingPreviewSender = c.optString("preview_sender").ifBlank { null }
                                val incomingTs = c.optLong("timestamp")
                                val incomingUnread = c.optInt("unread")
                                val unreadReported = c.optBoolean("unread_reported")
                                val phoneDigits = jid.substringBefore('@').takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                                val newChat = Chat(
                                    jid = jid,
                                    title = if (existing != null && !isRawTitle(existing.title, jid) && isRawTitle(incomingTitle, jid)) existing.title else incomingTitle,
                                    kind = kind,
                                    subtitle = existing?.subtitle.orEmpty(),
                                    preview = if (incomingPreview.isBlank() && existing != null && existing.preview.isNotBlank()) existing.preview else incomingPreview,
                                    previewSender = incomingPreviewSender ?: existing?.previewSender,
                                    previewDelivery = existing?.previewDelivery,
                                    timestamp = maxOf(existing?.timestamp ?: 0L, incomingTs),
                                    unreadCount = if (unreadReported || incomingUnread > 0) incomingUnread else (existing?.unreadCount ?: 0),
                                    mentionCount = existing?.mentionCount ?: 0,
                                    archived = (existing?.archived == true) || c.optBoolean("archived"),
                                    locked = (existing?.locked == true) || c.optBoolean("locked"),
                                    pinned = (existing?.pinned == true) || c.optBoolean("pinned"),
                                    muted = (existing?.muted == true) || c.optBoolean("muted"),
                                    muteUntil = maxOf(existing?.muteUntil ?: 0L, c.optLong("mute_until")),
                                    favorite = existing?.favorite ?: false,
                                    blocked = existing?.blocked ?: false,
                                    saved = existing?.saved ?: false,
                                    online = existing?.online ?: false,
                                    lastSeen = existing?.lastSeen,
                                    savedContactName = existing?.savedContactName,
                                    pushName = existing?.pushName ?: incomingTitle.takeIf { !isRawTitle(it, jid) && kind == ChatKind.DM },
                                    businessName = existing?.businessName,
                                    customDisplayName = existing?.customDisplayName,
                                    phoneNumber = existing?.phoneNumber ?: phoneDigits?.let { "+$it" },
                                    about = existing?.about,
                                    username = existing?.username,
                                    photoB64 = existing?.photoB64,
                                    disappearingSecs = if (c.optInt("ephemeral_secs") > 0) c.optInt("ephemeral_secs") else (existing?.disappearingSecs ?: 0),
                                    parentJid = c.optString("parent_jid").ifBlank { existing?.parentJid },
                                    isParent = c.optBoolean("is_parent") || (existing?.isParent == true),
                                    metaAi = FormatUtils.isMetaAiJid(jid),
                                    verified = FormatUtils.isMetaAiJid(jid) || (existing?.verified == true),
                                    own = existing?.own ?: false,
                                    labelIds = existing?.labelIds ?: emptySet(),
                                    draft = existing?.draft.orEmpty(),
                                    avatarSeed = FormatUtils.avatarSeedForJid(jid),
                                )
                                markChatDirty(newChat)
                                if (newChat.photoB64.isNullOrBlank()) avatarRequests += jid
                            }
                        }
                        "ChatRenamed" -> {
                            val jid = ev.optString("chat_jid")
                            val title = ev.optString("title").trim()
                            val authoritative = ev.optBoolean("authoritative", true)
                            if (jid.isNotBlank() && title.isNotBlank()) {
                                updateChatLocal(jid, persist = true) { c ->
                                    if (authoritative || isRawTitle(c.title, jid)) c.copy(title = title) else c
                                }
                            }
                        }
                        "SavedContacts" -> ev.optJSONArray("contacts")?.let { arr ->
                            val list = mutableListOf<Pair<String, String>>()
                            val nameMap = mutableMapOf<String, String>()
                            for (j in 0 until arr.length()) {
                                val o = arr.getJSONObject(j)
                                val jid = o.optString("jid")
                                val name = o.optString("name").trim()
                                if (jid.isNotBlank() && name.isNotBlank()) {
                                    list += jid to name
                                    nameMap[jid] = name
                                    o.optJSONArray("alt_jids")?.let { alts ->
                                        for (a in 0 until alts.length()) {
                                            val alt = alts.optString(a)
                                            if (alt.isNotBlank()) nameMap[alt] = name
                                        }
                                    }
                                }
                            }
                            nameMap.forEach { (jid, resolved) ->
                                updateChatLocal(jid, persist = true) { c ->
                                    c.copy(
                                        savedContactName = resolved,
                                        title = if (isRawTitle(c.title, jid)) resolved else c.title,
                                        saved = true,
                                    )
                                }
                            }
                            st = st.copy(savedContacts = list)
                        }
                        "ContactResolved" -> ev.optJSONObject("chat")?.let { c ->
                            val jid = c.optString("jid")
                            val title = c.optString("title", jid.substringBefore('@'))
                            if (jid.isNotBlank()) {
                                val existing = chatsByJid[jid]
                                val merged = existing?.copy(
                                    title = if (isRawTitle(existing.title, jid)) title else existing.title,
                                ) ?: Chat(
                                    jid = jid,
                                    title = title,
                                    kind = ChatKind.DM,
                                    timestamp = maxOf(c.optLong("timestamp"), nowMs / 1000L),
                                    avatarSeed = FormatUtils.avatarSeedForJid(jid),
                                )
                                markChatDirty(merged)
                                avatarRequests += jid
                                toasts += "Verified on WhatsApp"
                            }
                        }
                        "ContactNotFound" -> toasts += "Number +${ev.optString("phone")} is not registered on WhatsApp"
                        "ContactInfo" -> {
                            val jid = ev.optString("chat_jid")
                            val info = ev.optJSONObject("info")
                            if (jid.isNotBlank() && info != null) {
                                val about = info.optString("about").ifBlank { null }
                                val username = info.optString("username").ifBlank { null }
                                val verifiedName = info.optString("verified_name").ifBlank { null }
                                val isBiz = info.optBoolean("is_business")
                                val pnJid = info.optString("pn_jid").ifBlank { null }
                                val phoneDigits = pnJid?.substringBefore('@')?.takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
                                updateChatLocal(jid, persist = true) { c ->
                                    c.copy(
                                        about = about ?: c.about,
                                        username = username ?: c.username,
                                        verified = c.verified || isBiz || verifiedName != null,
                                        businessName = verifiedName ?: c.businessName,
                                        phoneNumber = phoneDigits?.let { "+$it" } ?: c.phoneNumber,
                                        title = if (verifiedName != null && isRawTitle(c.title, jid)) verifiedName else c.title,
                                    )
                                }
                            }
                        }
                        "ContactAbout" -> {
                            val jid = ev.optString("chat_jid")
                            val about = ev.optString("about").ifBlank { null }
                            if (jid.isNotBlank() && about != null) {
                                updateChatLocal(jid, persist = true) { it.copy(about = about) }
                            }
                        }
                        "MessageUpsert" -> ev.optJSONObject("message")?.let { m ->
                            syncActivitySeen = true
                            val msg = parseLiveMessage(m)
                            if (msg.chatJid.isNotBlank() && msg.id.isNotBlank()) {
                                val refObj = JSONObject()
                                listOf("photo_ref", "voice_ref", "video_ref", "sticker_ref", "document_ref", "poster_ref").forEach { key ->
                                    m.optJSONObject(key)?.let { refObj.put(key, it) }
                                }
                                if (refObj.length() > 0) {
                                    mediaRefs[msg.chatJid to msg.id] = refObj
                                }
                                val refJsonStr = if (refObj.length() > 0) refObj.toString() else null
                                val list = getMsgs(msg.chatJid)
                                val idx = list.indexOfFirst { it.id == msg.id }
                                val isExisting = idx >= 0
                                val mergedMsg = if (isExisting) {
                                    val old = list[idx]
                                    val oldMedia = old.content as? MessageContent.Media
                                    val newMedia = msg.content as? MessageContent.Media
                                    val content = if (newMedia != null && newMedia.localPath == null && oldMedia?.localPath != null) {
                                        newMedia.copy(localPath = oldMedia.localPath, downloadState = oldMedia.downloadState, mediaSha256 = oldMedia.mediaSha256)
                                    } else msg.content
                                    msg.copy(
                                        content = content,
                                        thumbnailB64 = msg.thumbnailB64 ?: old.thumbnailB64,
                                        mediaRefJson = refJsonStr ?: old.mediaRefJson,
                                        starred = msg.starred || old.starred,
                                        pinned = msg.pinned || old.pinned,
                                        kept = msg.kept || old.kept,
                                    )
                                } else msg.copy(mediaRefJson = refJsonStr)
                                if (isExisting) list[idx] = mergedMsg else list += mergedMsg
                                dirtyMsgChats.add(msg.chatJid)
                                dirtyMessages += mergedMsg

                                val fromHistory = m.optBoolean("from_history", false)
                                val existingChat = chatsByJid[msg.chatJid]
                                val preview = RichTextParser.flattenPreview(mergedMsg.body)
                                val shouldIncUnread = !fromHistory && !mergedMsg.fromMe && !isExisting && activeOpenChatJid != mergedMsg.chatJid
                                if (shouldIncUnread) {
                                    newIncomingMessages += mergedMsg
                                }
                                val updatedChat = if (existingChat != null) {
                                    val newerOrEqual = mergedMsg.timestamp >= existingChat.timestamp
                                    existingChat.copy(
                                        preview = if (newerOrEqual && preview.isNotBlank()) preview else existingChat.preview,
                                        previewDelivery = if (newerOrEqual && mergedMsg.fromMe) mergedMsg.delivery else existingChat.previewDelivery,
                                        timestamp = maxOf(existingChat.timestamp, mergedMsg.timestamp),
                                        unreadCount = if (shouldIncUnread) existingChat.unreadCount + 1 else existingChat.unreadCount,
                                    )
                                } else {
                                    val kind = when {
                                        mergedMsg.chatJid.endsWith("@g.us") -> ChatKind.GROUP
                                        mergedMsg.chatJid.endsWith("@newsletter") -> ChatKind.CHANNEL
                                        else -> ChatKind.DM
                                    }
                                    Chat(
                                        jid = mergedMsg.chatJid,
                                        title = mergedMsg.sender?.takeIf { it.isNotBlank() } ?: mergedMsg.chatJid.substringBefore('@'),
                                        kind = kind,
                                        preview = preview,
                                        previewDelivery = if (mergedMsg.fromMe) mergedMsg.delivery else null,
                                        timestamp = mergedMsg.timestamp,
                                        unreadCount = if (shouldIncUnread) 1 else 0,
                                        metaAi = FormatUtils.isMetaAiJid(mergedMsg.chatJid),
                                        verified = FormatUtils.isMetaAiJid(mergedMsg.chatJid),
                                        avatarSeed = FormatUtils.avatarSeedForJid(mergedMsg.chatJid),
                                    )
                                }
                                markChatDirty(updatedChat)
                            }
                        }
                        "MessageUnavailable" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            if (chatJid.isNotBlank() && msgId.isNotBlank()) {
                                val list = getMsgs(chatJid)
                                if (list.none { it.id == msgId }) {
                                    val msg = Message(
                                        id = msgId,
                                        chatJid = chatJid,
                                        senderJid = ev.optString("sender_jid").ifBlank { null },
                                        body = "Waiting for this message. This may take a while.",
                                        timestamp = ev.optLong("timestamp"),
                                        fromMe = ev.optBoolean("from_me"),
                                        content = MessageContent.Unavailable,
                                    )
                                    list += msg
                                    dirtyMsgChats.add(chatJid)
                                    dirtyMessages += msg
                                }
                            }
                        }
                        "MessageSendFailed" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(delivery = DeliveryState.FAILED)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                            toasts += "Message could not be delivered — check connection or verify the number is on WhatsApp"
                        }
                        "SenderNamed" -> {
                            val jid = ev.optString("sender_jid").ifBlank { ev.optString("jid") }
                            val name = ev.optString("name").trim()
                            if (jid.isNotBlank() && name.isNotBlank()) {
                                updateChatLocal(jid, persist = true) { c ->
                                    c.copy(
                                        pushName = c.pushName ?: name,
                                        title = if (isRawTitle(c.title, jid)) name else c.title,
                                    )
                                }
                            }
                        }
                        "ChatDeleted", "ChatRemoved" -> {
                            val chatJid = ev.optString("chat_jid")
                            if (chatJid.isNotBlank()) {
                                chatsByJid.remove(chatJid)
                                dirtyChats.remove(chatJid)
                                msgsByChat.remove(chatJid)
                                dirtyMsgChats.remove(chatJid)
                                deletedChats += chatJid
                                chatsDirtySort = true
                            }
                        }
                        "ChatCleared" -> {
                            val chatJid = ev.optString("chat_jid")
                            val deleteStarred = ev.optBoolean("delete_starred", false)
                            val boundTs = if (ev.isNull("last_message_timestamp")) null else ev.optLong("last_message_timestamp")
                            if (chatJid.isNotBlank()) {
                                val list = getMsgs(chatJid)
                                list.removeAll { m ->
                                    val starredKeep = !deleteStarred && m.starred
                                    val afterBound = boundTs != null && boundTs > 0L && m.timestamp > boundTs
                                    !starredKeep && !afterBound
                                }
                                dirtyMsgChats.add(chatJid)
                                clearedChats += chatJid to !deleteStarred
                                updateChatLocal(chatJid, persist = true) { it.copy(preview = list.lastOrNull()?.body.orEmpty()) }
                            }
                        }
                        "AvatarBytes" -> {
                            val jid = ev.optString("jid")
                            val bytesB64 = ev.optString("bytes")
                            if (jid.isNotBlank() && bytesB64.isNotBlank()) {
                                updateChatLocal(jid, persist = true) { it.copy(photoB64 = bytesB64) }
                            }
                        }
                        "AvatarChanged" -> {
                            val jid = ev.optString("jid")
                            if (jid.isNotBlank()) {
                                resetAvatarRequests += jid
                                avatarRequests += jid
                            }
                        }
                        "ChatPhoto", "ProfilePhoto" -> {
                            val jid = ev.optString("jid")
                            val photo = ev.optString("photo")
                            if (jid.isNotBlank() && photo.isNotBlank()) {
                                updateChatLocal(jid, persist = true) { it.copy(photoB64 = photo) }
                            }
                        }
                        "PhotoBytes" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val b64 = ev.optString("bytes")
                            val persisted = if (appContext != null && b64.isNotBlank()) {
                                runCatching {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    val cat = MediaPersistenceManager.categoryForMimeOrExt("image/jpeg", "jpg", cj == STATUS_BROADCAST_JID)
                                    MediaPersistenceManager.saveBytesPersistently(appContext, cat, cj, mid, "jpg", bytes)
                                }.getOrNull()
                            } else null
                            val path = persisted?.file?.absolutePath ?: saveMediaBytes(mediaCacheDir, cj, mid, "jpg", b64)
                            if (path != null) upsertMediaLocalPath(cj, mid, path, "image/jpeg", persisted?.sha256)
                        }
                        "VoiceBytes" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val b64 = ev.optString("bytes")
                            val persisted = if (appContext != null && b64.isNotBlank()) {
                                runCatching {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    MediaPersistenceManager.saveBytesPersistently(appContext, MediaPersistenceManager.Category.VOICE, cj, mid, "ogg", bytes)
                                }.getOrNull()
                            } else null
                            val path = persisted?.file?.absolutePath ?: saveMediaBytes(mediaCacheDir, cj, mid, "ogg", b64)
                            if (path != null) upsertMediaLocalPath(cj, mid, path, "audio/ogg", persisted?.sha256)
                        }
                        "VideoBytes" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val b64 = ev.optString("bytes")
                            val persisted = if (appContext != null && b64.isNotBlank()) {
                                runCatching {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    val cat = MediaPersistenceManager.categoryForMimeOrExt("video/mp4", "mp4", cj == STATUS_BROADCAST_JID)
                                    MediaPersistenceManager.saveBytesPersistently(appContext, cat, cj, mid, "mp4", bytes)
                                }.getOrNull()
                            } else null
                            val path = persisted?.file?.absolutePath ?: saveMediaBytes(mediaCacheDir, cj, mid, "mp4", b64)
                            if (path != null) upsertMediaLocalPath(cj, mid, path, "video/mp4", persisted?.sha256)
                        }
                        "StickerBytes" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val b64 = ev.optString("bytes")
                            val persisted = if (appContext != null && b64.isNotBlank()) {
                                runCatching {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    MediaPersistenceManager.saveBytesPersistently(appContext, MediaPersistenceManager.Category.STICKERS, cj, mid, "webp", bytes)
                                }.getOrNull()
                            } else null
                            val path = persisted?.file?.absolutePath ?: saveMediaBytes(mediaCacheDir, cj, mid, "webp", b64)
                            if (path != null) upsertMediaLocalPath(cj, mid, path, "image/webp", persisted?.sha256)
                        }
                        "VideoReady", "MediaSaved" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val rawPath = ev.optString("path")
                            if (cj.isNotBlank() && mid.isNotBlank() && rawPath.isNotBlank()) {
                                val persisted = if (appContext != null) {
                                    val ext = rawPath.substringAfterLast('.', "")
                                    val cat = MediaPersistenceManager.categoryForMimeOrExt(null, ext, cj == STATUS_BROADCAST_JID)
                                    MediaPersistenceManager.adoptExistingFile(appContext, cat, cj, mid, rawPath)
                                } else null
                                upsertMediaLocalPath(cj, mid, persisted?.file?.absolutePath ?: rawPath, sha256 = persisted?.sha256)
                                if (evType == "MediaSaved" && cj != STATUS_BROADCAST_JID) {
                                    mediaNotifications += Triple("Download complete", "Attachment saved offline", cj)
                                }
                            }
                        }
                        "PhotoFetchFailed", "VideoFetchFailed", "VoiceFetchFailed", "StickerFetchFailed", "VideoPosterFetchFailed", "MediaDownloadFailed" -> {
                            val cj = ev.optString("chat_jid")
                            val mid = ev.optString("message_id")
                            val msg = ev.optString("message", "Media could not be downloaded")
                            if (cj.isNotBlank() && mid.isNotBlank()) {
                                markMediaFailed(cj, mid, msg)
                            }
                        }
                        "VideoPosterBytes" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val b64 = ev.optString("bytes")
                            if (chatJid == STATUS_BROADCAST_JID && msgId.isNotBlank() && b64.isNotBlank()) {
                                val sIdx = statusesList.indexOfFirst { it.id == msgId }
                                if (sIdx >= 0) {
                                    val updated = statusesList[sIdx].copy(thumbnailB64 = b64)
                                    statusesList[sIdx] = updated
                                    dirtyStatuses += updated
                                    statusesChanged = true
                                }
                            } else if (chatJid.isNotBlank() && msgId.isNotBlank() && b64.isNotBlank()) {
                                val list = getMsgs(chatJid)
                                val idx = list.indexOfFirst { it.id == msgId }
                                if (idx >= 0) {
                                    list[idx] = list[idx].copy(thumbnailB64 = b64)
                                    dirtyMsgChats.add(chatJid)
                                    dirtyMessages += list[idx]
                                }
                            }
                        }
                        "ReactionUpdate" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val emoji = ev.optString("emoji")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                val m = list[idx]
                                val map = m.reactions.associate { it.emoji to it.count }.toMutableMap()
                                if (emoji.isNotBlank()) map[emoji] = (map[emoji] ?: 0) + 1
                                list[idx] = m.copy(reactions = map.entries.map { ReactionCount(it.key, it.value) })
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "PollVote" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val selected = ev.optJSONArray("selected")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList()
                            val fromMe = ev.optBoolean("from_me")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0 && list[idx].content is MessageContent.Poll) {
                                val m = list[idx]
                                val p = m.content as MessageContent.Poll
                                val opts = p.options.mapIndexed { oIdx, o -> if (oIdx in selected) o.copy(votes = o.votes + 1) else o }
                                list[idx] = m.copy(content = p.copy(options = opts, myVotes = if (fromMe) selected else p.myVotes))
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "EventResponse" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val resp = ev.optString("response")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0 && list[idx].content is MessageContent.Event) {
                                val m = list[idx]
                                val e = m.content as MessageContent.Event
                                val next = when (resp) {
                                    "Going" -> e.copy(going = e.going + 1)
                                    "Maybe" -> e.copy(maybe = e.maybe + 1)
                                    else -> e.copy(notGoing = e.notGoing + 1)
                                }
                                list[idx] = m.copy(content = next)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "EventEdited" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0 && list[idx].content is MessageContent.Event) {
                                val m = list[idx]
                                val e = m.content as MessageContent.Event
                                list[idx] = m.copy(
                                    body = ev.optString("name", e.name),
                                    content = e.copy(
                                        name = ev.optString("name", e.name),
                                        description = ev.optString("description", e.description),
                                        startTime = ev.optLong("start_time", e.startTime),
                                        endTime = ev.optLong("end_time", e.endTime),
                                        location = ev.optString("location", e.location),
                                        joinLink = ev.optString("join_link", e.joinLink),
                                        scheduledCall = ev.optBoolean("scheduled_call", e.scheduledCall),
                                        extraGuests = ev.optBoolean("extra_guests", e.extraGuests),
                                        canceled = ev.optBoolean("canceled", e.canceled),
                                    ),
                                )
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "GroupMembers" -> {
                            val chatJid = ev.optString("chat_jid")
                            val arr = ev.optJSONArray("members")
                            if (chatJid.isNotBlank() && arr != null) {
                                val members = (0 until arr.length()).map { j ->
                                    val o = arr.getJSONObject(j)
                                    GroupMember(
                                        jid = o.optString("jid"),
                                        name = o.optString("name", o.optString("jid").substringBefore('@')),
                                        isAdmin = o.optBoolean("is_admin"),
                                        label = o.optString("label").ifBlank { null },
                                    )
                                }
                                st = st.copy(groupMembers = st.groupMembers + (chatJid to members))
                            }
                        }
                        "GroupInviteLink" -> {
                            val chatJid = ev.optString("chat_jid")
                            val link = ev.optString("link")
                            if (chatJid.isNotBlank() && link.isNotBlank()) {
                                st = st.copy(groupInviteLinks = st.groupInviteLinks + (chatJid to link))
                            }
                        }
                        "GroupModesState" -> {
                            val chatJid = ev.optString("chat_jid")
                            if (chatJid.isNotBlank()) {
                                val cur = st.groupPermissions[chatJid] ?: GroupPermissions()
                                st = st.copy(
                                    groupPermissions = st.groupPermissions + (
                                        chatJid to cur.copy(
                                            announceOnly = ev.optBoolean("announce"),
                                            editInfoLocked = ev.optBoolean("locked"),
                                        )
                                        ),
                                )
                            }
                        }
                        "GroupApprovalState" -> {
                            val chatJid = ev.optString("chat_jid")
                            if (chatJid.isNotBlank()) {
                                val cur = st.groupPermissions[chatJid] ?: GroupPermissions()
                                st = st.copy(
                                    groupPermissions = st.groupPermissions + (
                                        chatJid to cur.copy(approvalRequired = ev.optBoolean("enabled"))
                                        ),
                                )
                            }
                        }
                        "JoinRequests" -> {
                            val chatJid = ev.optString("chat_jid")
                            val arr = ev.optJSONArray("requests")
                            if (chatJid.isNotBlank() && arr != null) {
                                val reqs = (0 until arr.length()).map { j ->
                                    val o = arr.getJSONObject(j)
                                    o.optString("jid") to o.optString("name", o.optString("jid").substringBefore('@'))
                                }
                                st = st.copy(groupJoinRequests = st.groupJoinRequests + (chatJid to reqs))
                            }
                        }
                        "ChatReadChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(unreadCount = ev.optInt("unread_count", 0)) }
                        "PinChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(pinned = ev.optBoolean("pinned")) }
                        "ArchiveChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(archived = ev.optBoolean("archived")) }
                        "MuteChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(muted = ev.optBoolean("muted"), muteUntil = ev.optLong("mute_until")) }
                        "LockChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(locked = ev.optBoolean("locked")) }
                        "DisappearingChanged" -> updateChatLocal(ev.optString("chat_jid"), persist = true) { it.copy(disappearingSecs = ev.optInt("duration_secs")) }
                        "DefaultDisappearingTimerChanged" -> {
                            st = st.copy(settings = st.settings.copy(defaultDisappearingSecs = ev.optInt("duration_secs")))
                            settingsChanged = true
                        }
                        "FavoritesSync" -> ev.optJSONArray("chat_jids")?.let { arr ->
                            val favs = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
                            chatsByJid.values.toList().forEach { c ->
                                val shouldFav = c.jid in favs
                                if (c.favorite != shouldFav) {
                                    val updated = c.copy(favorite = shouldFav)
                                    markChatDirty(updated)
                                }
                            }
                        }
                        "Blocklist" -> ev.optJSONArray("jids")?.let { arr ->
                            val blocked = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }.toSet()
                            chatsByJid.values.toList().forEach { c ->
                                val shouldBlock = c.jid in blocked
                                if (c.blocked != shouldBlock) {
                                    val updated = c.copy(blocked = shouldBlock)
                                    markChatDirty(updated)
                                }
                            }
                        }
                        "PrivacyState" -> ev.optJSONObject("settings")?.let { p ->
                            var s = st.settings
                            if (p.has("last")) s = s.copy(privacyLastSeen = p.optString("last", s.privacyLastSeen))
                            if (p.has("online")) s = s.copy(privacyOnline = p.optString("online", s.privacyOnline))
                            if (p.has("profile")) s = s.copy(privacyProfilePhoto = p.optString("profile", s.privacyProfilePhoto))
                            if (p.has("status")) s = s.copy(privacyAbout = p.optString("status", s.privacyAbout))
                            if (p.has("groupadd")) s = s.copy(privacyGroups = p.optString("groupadd", s.privacyGroups))
                            if (p.has("calladd")) s = s.copy(privacyCalls = p.optString("calladd", s.privacyCalls))
                            if (p.has("readreceipts")) s = s.copy(readReceipts = p.optString("readreceipts") != "none")
                            st = st.copy(settings = s)
                            settingsChanged = true
                        }
                        "StarChanged" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val starred = ev.optBoolean("starred")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(starred = starred)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "MessagePinChanged" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val pinned = ev.optBoolean("pinned")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(pinned = pinned)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "MessageKept" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val kept = ev.optBoolean("kept")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(kept = kept)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "MessageDeletedForMe" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val list = getMsgs(chatJid)
                            if (list.removeAll { it.id == msgId }) {
                                dirtyMsgChats.add(chatJid)
                            }
                            deletedMessages += chatJid to msgId
                        }
                        "MessageSent" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val echoId = ev.optString("echo_id").ifBlank { msgId }
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == echoId || it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(id = msgId, delivery = DeliveryState.SENT)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "Receipt" -> {
                            val chatJid = ev.optString("chat_jid")
                            val ids = ev.optJSONArray("message_ids")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
                            val ds = when (ev.optString("kind")) {
                                "Read", "ReadSelf" -> DeliveryState.READ
                                "Delivered", "Played", "PlayedSelf" -> DeliveryState.DELIVERED
                                else -> DeliveryState.SENT
                            }
                            val list = getMsgs(chatJid)
                            var modified = false
                            for (idx in list.indices) {
                                if (list[idx].id in ids) {
                                    list[idx] = list[idx].copy(delivery = ds)
                                    dirtyMessages += list[idx]
                                    modified = true
                                }
                            }
                            if (modified) dirtyMsgChats.add(chatJid)
                        }
                        "TypingReceived" -> updateChatLocal(ev.optString("chat_jid")) { it.copy(typing = ev.optBoolean("typing")) }
                        "PresenceReceived" -> {
                            val chatJid = ev.optString("chat_jid")
                            val online = ev.optBoolean("online")
                            val lastSeenVal = if (ev.isNull("last_seen")) null else ev.optLong("last_seen").takeIf { it > 0L }
                            updateChatLocal(chatJid, persist = lastSeenVal != null) {
                                it.copy(
                                    online = online,
                                    lastSeen = lastSeenVal ?: it.lastSeen,
                                    subtitle = if (online) "online" else it.subtitle,
                                )
                            }
                        }
                        "MessageEdited" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val body = ev.optString("new_body")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(body = body, edited = true)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        "MessageRevoked" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val list = getMsgs(chatJid)
                            val idx = list.indexOfFirst { it.id == msgId }
                            if (idx >= 0) {
                                list[idx] = list[idx].copy(body = "This message was deleted", revoked = true, content = MessageContent.Text)
                                dirtyMsgChats.add(chatJid)
                                dirtyMessages += list[idx]
                            }
                        }
                        // ------------------------------------------------------------------
                        // Channels
                        // ------------------------------------------------------------------
                        "ChannelsListed" -> ev.optJSONArray("channels")?.let { arr ->
                            channelsByJid.clear()
                            for (j in 0 until arr.length()) {
                                val ch = parseChannel(arr.getJSONObject(j))
                                if (ch.jid.isNotBlank()) channelsByJid[ch.jid] = ch
                            }
                            channelsChanged = true
                        }
                        "ChannelFollowed", "ChannelCreated", "ChannelInfoUpdated" -> ev.optJSONObject("channel")?.let { o ->
                            val ch = parseChannel(o)
                            if (ch.jid.isNotBlank()) {
                                channelsByJid[ch.jid] = ch
                                channelsChanged = true
                            }
                        }
                        "ChannelUnfollowed" -> {
                            val jid = ev.optString("jid")
                            if (channelsByJid.remove(jid) != null) channelsChanged = true
                        }
                        "ChannelInfoFetched" -> ev.optJSONObject("channel")?.let { o ->
                            val base = parseChannel(o)
                            val names = ev.optJSONArray("follower_names")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                            val adminCount = if (ev.isNull("admin_count")) base.adminCount else ev.optInt("admin_count")
                            if (base.jid.isNotBlank()) {
                                channelsByJid[base.jid] = base.copy(adminCount = adminCount, followerSample = names)
                                channelsChanged = true
                            }
                        }
                        "ChannelDirectoryFetched" -> ev.optJSONArray("entries")?.let { arr ->
                            val fetched = (0 until arr.length()).map { parseChannel(arr.getJSONObject(it)) }
                            val cursor = ev.optString("cursor").ifBlank { null }
                            val next = if (cursor != null) {
                                val existingJids = st.directoryChannels.map { it.jid }.toSet()
                                st.directoryChannels + fetched.filterNot { it.jid in existingJids }
                            } else fetched
                            st = st.copy(
                                directoryChannels = next,
                                directoryLoading = false,
                                directoryHasMore = !ev.isNull("next_cursor") && ev.optString("next_cursor").isNotBlank(),
                            )
                        }
                        "ChannelMuteSet" -> {
                            val jid = ev.optString("jid")
                            channelsByJid[jid]?.let {
                                channelsByJid[jid] = it.copy(muted = ev.optBoolean("muted"))
                                channelsChanged = true
                            }
                        }
                        "ChannelFollowerMuteSet" -> {
                            val jid = ev.optString("jid")
                            channelsByJid[jid]?.let {
                                channelsByJid[jid] = it.copy(followerMuted = ev.optBoolean("muted"))
                                channelsChanged = true
                            }
                        }
                        "ChannelCountersUpdated" -> {
                            val jid = ev.optString("jid")
                            val serverId = ev.optLong("server_id")
                            val rx = ev.optJSONArray("reactions")?.let { a ->
                                (0 until a.length()).map { j ->
                                    val o = a.getJSONObject(j)
                                    ReactionCount(o.optString("emoji"), o.optInt("count"))
                                }
                            }
                            if (jid.isNotBlank() && serverId > 0L && rx != null) {
                                val list = getMsgs(jid)
                                val idx = list.indexOfFirst { it.serverId == serverId }
                                if (idx >= 0) {
                                    list[idx] = list[idx].copy(reactions = rx)
                                    dirtyMsgChats.add(jid)
                                    dirtyMessages += list[idx]
                                }
                            }
                        }
                        // ------------------------------------------------------------------
                        // Communities
                        // ------------------------------------------------------------------
                        "ParticipatingCommunities" -> ev.optJSONArray("communities")?.let { arr ->
                            val prev = communitiesByJid.toMap()
                            communitiesByJid.clear()
                            for (j in 0 until arr.length()) {
                                val o = arr.getJSONObject(j)
                                val jid = o.optString("jid")
                                if (jid.isNotBlank()) {
                                    communitiesByJid[jid] = Community(
                                        jid = jid,
                                        name = o.optString("name", "Community"),
                                        description = o.optString("description"),
                                        participantCount = o.optInt("participant_count"),
                                        subgroups = prev[jid]?.subgroups ?: emptyList(),
                                    )
                                    followUpCommands += JSONObject().put("type", "FetchCommunitySubgroups").put("community_jid", jid)
                                }
                            }
                            communitiesChanged = true
                        }
                        "CommunitySubgroups" -> {
                            val comJid = ev.optString("community_jid")
                            val arr = ev.optJSONArray("subgroups")
                            if (comJid.isNotBlank() && arr != null) {
                                val sgs = (0 until arr.length()).map { j ->
                                    val s = arr.getJSONObject(j)
                                    CommunitySubgroup(
                                        jid = s.optString("jid"),
                                        subject = s.optString("subject", "Group"),
                                        participantCount = if (s.isNull("participant_count")) null else s.optInt("participant_count"),
                                        isDefault = s.optBoolean("is_default_sub_group"),
                                        isGeneral = s.optBoolean("is_general_chat"),
                                    )
                                }
                                val existing = communitiesByJid[comJid] ?: Community(comJid, "Community")
                                communitiesByJid[comJid] = existing.copy(subgroups = sgs)
                                communitiesChanged = true
                            }
                        }
                        "ChatCommunity" -> {
                            val chatJid = ev.optString("chat_jid")
                            val parentJid = ev.optString("parent_jid").ifBlank { null }
                            val isParent = ev.optBoolean("is_parent")
                            if (chatJid.isNotBlank()) {
                                updateChatLocal(chatJid, persist = true) { it.copy(parentJid = parentJid ?: it.parentJid, isParent = isParent || it.isParent) }
                            }
                        }
                        "CommunityCreated" -> {
                            val jid = ev.optString("jid")
                            val name = ev.optString("name", "Community")
                            if (jid.isNotBlank() && jid !in communitiesByJid) {
                                communitiesByJid[jid] = Community(jid, name)
                                communitiesChanged = true
                            }
                        }
                        "CommunitySubgroupCreated", "CommunitySubgroupJoined" -> {
                            val comJid = ev.optString("community_jid")
                            val grp = ev.optJSONObject("group")
                            if (comJid.isNotBlank() && grp != null) {
                                val gJid = grp.optString("jid")
                                val gTitle = grp.optString("title", "Group")
                                if (gJid.isNotBlank()) {
                                    val chat = Chat(
                                        jid = gJid,
                                        title = gTitle,
                                        kind = ChatKind.GROUP,
                                        parentJid = comJid,
                                        timestamp = grp.optLong("timestamp"),
                                        avatarSeed = FormatUtils.avatarSeedForJid(gJid),
                                    )
                                    markChatDirty(chat)
                                    val existing = communitiesByJid[comJid] ?: Community(comJid, "Community")
                                    if (existing.subgroups.none { it.jid == gJid }) {
                                        communitiesByJid[comJid] = existing.copy(subgroups = existing.subgroups + CommunitySubgroup(gJid, gTitle))
                                        communitiesChanged = true
                                    }
                                }
                            }
                        }
                        "CommunityDeactivated" -> {
                            if (communitiesByJid.remove(ev.optString("community_jid")) != null) {
                                communitiesChanged = true
                            }
                        }
                        // ------------------------------------------------------------------
                        // Labels & Quick Replies
                        // ------------------------------------------------------------------
                        "LabelEdited" -> {
                            val id = ev.optString("label_id")
                            if (id.isNotBlank()) {
                                if (ev.optBoolean("deleted")) {
                                    labelsById.remove(id)
                                    deletedLabels += id
                                    chatsByJid.values.toList().forEach { c ->
                                        if (id in c.labelIds) updateChatLocal(c.jid) { it.copy(labelIds = it.labelIds - id) }
                                    }
                                } else {
                                    val lbl = ChatLabel(
                                        id = id,
                                        name = ev.optString("name", id),
                                        colorIndex = ev.optInt("color", 0),
                                        listType = if (ev.isNull("list_type")) null else ev.optInt("list_type"),
                                    )
                                    labelsById[id] = lbl
                                    dirtyLabels += lbl
                                }
                                labelsChanged = true
                            }
                        }
                        "LabelDeleted" -> {
                            val id = ev.optString("label_id")
                            if (id.isNotBlank()) {
                                labelsById.remove(id)
                                deletedLabels += id
                                chatsByJid.values.toList().forEach { c ->
                                    if (id in c.labelIds) updateChatLocal(c.jid) { it.copy(labelIds = it.labelIds - id) }
                                }
                                labelsChanged = true
                            }
                        }
                        "ChatLabelChanged" -> {
                            val id = ev.optString("label_id")
                            val chatJid = ev.optString("chat_jid")
                            val labeled = ev.optBoolean("labeled")
                            if (id.isNotBlank() && chatJid.isNotBlank()) {
                                updateChatLocal(chatJid) { c ->
                                    c.copy(labelIds = if (labeled) c.labelIds + id else c.labelIds - id)
                                }
                                dirtyChatLabels += Triple(chatJid, id, labeled)
                            }
                        }
                        "MessageLabelChanged" -> {
                            val id = ev.optString("label_id")
                            val chatJid = ev.optString("chat_jid")
                            val msgId = ev.optString("message_id")
                            val labeled = ev.optBoolean("labeled")
                            if (id.isNotBlank() && chatJid.isNotBlank() && msgId.isNotBlank()) {
                                val list = getMsgs(chatJid)
                                val idx = list.indexOfFirst { it.id == msgId }
                                if (idx >= 0) {
                                    val m = list[idx]
                                    list[idx] = m.copy(labelIds = if (labeled) m.labelIds + id else m.labelIds - id)
                                    dirtyMsgChats.add(chatJid)
                                }
                            }
                        }
                        "LabelsRebuilt" -> {
                            val newLabels = ev.optJSONArray("labels")?.let { arr ->
                                (0 until arr.length()).map { j ->
                                    val o = arr.getJSONObject(j)
                                    ChatLabel(
                                        id = o.optString("id"),
                                        name = o.optString("name"),
                                        colorIndex = o.optInt("color", 0),
                                        listType = if (o.isNull("list_type")) null else o.optInt("list_type"),
                                    )
                                }
                            }.orEmpty()
                            val mappings = ev.optJSONArray("chat_labels")?.let { arr ->
                                (0 until arr.length()).mapNotNull { j ->
                                    val o = arr.getJSONObject(j)
                                    val cj = o.optString("chat_jid")
                                    val lid = o.optString("label_id")
                                    if (cj.isNotBlank() && lid.isNotBlank()) cj to lid else null
                                }
                            }.orEmpty()
                            labelsById.clear()
                            newLabels.forEach { labelsById[it.id] = it }
                            labelsChanged = true
                            val mapByChat = HashMap<String, MutableSet<String>>()
                            mappings.forEach { (cj, lid) -> mapByChat.getOrPut(cj) { mutableSetOf() }.add(lid) }
                            chatsByJid.values.toList().forEach { c ->
                                val nextIds = mapByChat[c.jid]?.toSet() ?: emptySet()
                                if (c.labelIds != nextIds) updateChatLocal(c.jid) { it.copy(labelIds = nextIds) }
                            }
                            replacedLabels = newLabels to mappings
                        }
                        "QuickReplyEdited" -> {
                            val id = ev.optString("id")
                            if (id.isNotBlank()) {
                                if (ev.optBoolean("deleted")) {
                                    quickRepliesById.remove(id)
                                    deletedQuickReplies += id
                                } else {
                                    val kw = ev.optJSONArray("keywords")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
                                    val qr = QuickReply(id, ev.optString("shortcut"), ev.optString("message"), kw, ev.optInt("count"))
                                    quickRepliesById[id] = qr
                                    dirtyQuickReplies += qr
                                }
                                quickRepliesChanged = true
                            }
                        }
                        "QuickReplyDeleted" -> {
                            val id = ev.optString("id")
                            if (id.isNotBlank()) {
                                quickRepliesById.remove(id)
                                deletedQuickReplies += id
                                quickRepliesChanged = true
                            }
                        }
                        // ------------------------------------------------------------------
                        // Statuses
                        // ------------------------------------------------------------------
                        "StatusReceived", "StatusMediaPosted" -> ev.optJSONObject("status")?.let { s ->
                            val mediaKindStr = s.optJSONObject("kind")?.optString("media").orEmpty()
                            val id = s.optString("id")
                            val refObj = JSONObject()
                            listOf("photo_ref", "video_ref", "poster_ref").forEach { key ->
                                s.optJSONObject(key)?.let { refObj.put(key, it) }
                            }
                            if (id.isNotBlank() && refObj.length() > 0) {
                                mediaRefs[STATUS_BROADCAST_JID to id] = refObj
                            }
                            val existing = statusesList.firstOrNull { it.id == id }
                            val isPhoto = mediaKindStr.equals("Photo", true) || s.optString("photo_thumbnail").isNotBlank()
                            val isVideo = mediaKindStr.equals("Video", true) || s.optString("video_thumbnail").isNotBlank()
                            val refJsonStr = if (refObj.length() > 0) refObj.toString() else existing?.mediaRefJson
                            val thumbB64 = s.optString("photo_thumbnail").ifBlank { s.optString("video_thumbnail").ifBlank { existing?.thumbnailB64.orEmpty() } }.ifBlank { null }
                            val initMediaState = when {
                                !existing?.localPath.isNullOrBlank() -> MediaDownloadState.CACHED
                                !thumbB64.isNullOrBlank() -> MediaDownloadState.PREVIEW_ONLY
                                else -> existing?.mediaState ?: MediaDownloadState.NONE
                            }
                            val post = StatusPost(
                                id = id,
                                authorJid = s.optString("author_jid"),
                                authorName = s.optString("author_name").ifBlank { resolveName(s.optString("author_jid")) },
                                body = s.optString("body"),
                                timestamp = s.optLong("timestamp"),
                                fromMe = s.optBoolean("from_me"),
                                isPhoto = isPhoto,
                                isVideo = isVideo,
                                localPath = existing?.localPath,
                                mimeType = existing?.mimeType ?: when {
                                    isVideo -> "video/mp4"
                                    isPhoto -> "image/jpeg"
                                    else -> null
                                },
                                backgroundArgb = if (s.isNull("background_argb")) existing?.backgroundArgb else s.optLong("background_argb"),
                                thumbnailB64 = thumbB64,
                                mediaState = initMediaState,
                                mediaRefJson = refJsonStr,
                                mediaSha256 = existing?.mediaSha256,
                                seen = existing?.seen ?: false,
                                muted = existing?.muted ?: false,
                                sourceKind = StatusSourceKind.CONNECTED_WHATSAPP,
                            )
                            if (post.id.isNotBlank()) {
                                statusesList.removeAll { it.id == post.id }
                                statusesList.add(0, post)
                                dirtyStatuses += post
                                statusesChanged = true
                            }
                        }
                        "StatusDeleted" -> {
                            val id = ev.optString("message_id")
                            if (statusesList.removeAll { it.id == id }) {
                                deletedStatuses += id
                                statusesChanged = true
                            }
                        }
                        "StatusMuteChanged" -> {
                            val authorJid = ev.optString("author_jid")
                            val muted = ev.optBoolean("muted")
                            for (idx in statusesList.indices) {
                                if (statusesList[idx].authorJid == authorJid && statusesList[idx].muted != muted) {
                                    val updated = statusesList[idx].copy(muted = muted)
                                    statusesList[idx] = updated
                                    dirtyStatuses += updated
                                    statusesChanged = true
                                }
                            }
                        }
                        // ------------------------------------------------------------------
                        // Calls & Call History
                        // ------------------------------------------------------------------
                        "CallHistoryRecord" -> ev.optJSONObject("record")?.let { r ->
                            val id = r.optString("id").ifBlank { r.optString("call_id") }
                            val chatJid = r.optString("chat_jid")
                            if (id.isNotBlank() && chatJid.isNotBlank()) {
                                val entry = CallLogEntry(
                                    id = id,
                                    chatJid = chatJid,
                                    displayName = resolveName(chatJid),
                                    video = r.optBoolean("video"),
                                    outgoing = r.optBoolean("outgoing"),
                                    missed = r.optBoolean("missed"),
                                    durationSecs = r.optInt("duration_secs"),
                                    startedAt = r.optLong("started_at"),
                                )
                                callsById[id] = entry
                                dirtyCalls += entry
                                callsChanged = true
                            }
                        }
                        "CallMissed" -> {
                            val id = ev.optString("call_id")
                            val chatJid = ev.optString("chat_jid")
                            if (id.isNotBlank() && chatJid.isNotBlank()) {
                                val entry = CallLogEntry(
                                    id = id,
                                    chatJid = chatJid,
                                    displayName = resolveName(chatJid),
                                    missed = true,
                                    startedAt = ev.optLong("at"),
                                )
                                callsById[id] = entry
                                dirtyCalls += entry
                                callsChanged = true
                            }
                        }
                        "IncomingCall" -> st = st.copy(
                            activeCall = ActiveCall(
                                callId = ev.optString("call_id"),
                                chatJid = ev.optString("chat_jid"),
                                displayName = resolveName(ev.optString("chat_jid")),
                                video = ev.optBoolean("video"),
                                incoming = true,
                                phase = CallPhase.INCOMING,
                            ),
                        )
                        "CallChanged" -> {
                            val ph = when (ev.optString("phase")) {
                                "Ringing" -> CallPhase.RINGING
                                "Connecting" -> CallPhase.CONNECTING
                                "Active" -> CallPhase.ACTIVE
                                else -> CallPhase.ENDED
                            }
                            st = if (ph == CallPhase.ENDED) st.copy(activeCall = null)
                            else st.copy(activeCall = st.activeCall?.copy(phase = ph, seconds = ev.optInt("seconds")))
                        }
                        // ------------------------------------------------------------------
                        // Business & Catalog
                        // ------------------------------------------------------------------
                        "BusinessProfileFetched" -> {
                            val chatJid = ev.optString("chat_jid")
                            val prof = ev.optJSONObject("profile")?.let { parseBusinessProfile(it) }
                            if (chatJid.isNotBlank() && prof != null) {
                                st = st.copy(businessProfiles = st.businessProfiles + (chatJid to prof))
                            }
                        }
                        "OwnBusinessProfileFetched" -> {
                            val prof = ev.optJSONObject("profile")?.let { parseBusinessProfile(it) }
                            if (prof != null) st = st.copy(ownBusinessProfile = prof)
                        }
                        "BusinessCategoriesFetched" -> ev.optJSONArray("categories")?.let { arr ->
                            val cats = (0 until arr.length()).map { j ->
                                val o = arr.getJSONObject(j)
                                BusinessCategory(o.optString("id"), o.optString("name"))
                            }
                            if (cats.isNotEmpty()) st = st.copy(businessCategories = cats)
                        }
                        "CatalogFetched" -> {
                            val chatJid = ev.optString("chat_jid")
                            val arr = ev.optJSONArray("products")
                            if (chatJid.isNotBlank() && arr != null) {
                                val products = (0 until arr.length()).map { parseBusinessProduct(arr.getJSONObject(it)) }
                                st = st.copy(businessCatalogs = st.businessCatalogs + (chatJid to products))
                            }
                        }
                        "CollectionsFetched" -> {
                            val chatJid = ev.optString("chat_jid")
                            val arr = ev.optJSONArray("collections")
                            if (chatJid.isNotBlank() && arr != null) {
                                val cols = (0 until arr.length()).map { j ->
                                    val c = arr.getJSONObject(j)
                                    val prods = c.optJSONArray("products")?.let { pa ->
                                        (0 until pa.length()).map { parseBusinessProduct(pa.getJSONObject(it)) }
                                    }.orEmpty()
                                    BusinessCollection(c.optString("id"), c.optString("name"), prods)
                                }
                                st = st.copy(businessCollections = st.businessCollections + (chatJid to cols))
                            }
                        }
                        "OrderDetailsFetched" -> {
                            val orderId = ev.optString("order_id")
                            val o = ev.optJSONObject("order")
                            if (orderId.isNotBlank() && o != null) {
                                val items = o.optJSONArray("items")?.let { ia ->
                                    (0 until ia.length()).map { j ->
                                        val itObj = ia.getJSONObject(j)
                                        val variant = itObj.optJSONArray("variant")?.let { va ->
                                            (0 until va.length()).joinToString(", ") { k ->
                                                val v = va.getJSONObject(k)
                                                "${v.optString("dimension")}: ${v.optString("value")}"
                                            }
                                        }.orEmpty()
                                        OrderItem(
                                            name = itObj.optString("name"),
                                            priceAmount1000 = itObj.optLong("price_amount_1000"),
                                            currency = itObj.optString("price_currency", "USD"),
                                            quantity = itObj.optInt("quantity", 1),
                                            variant = variant,
                                        )
                                    }
                                }.orEmpty()
                                val details = OrderDetails(
                                    orderId = orderId,
                                    items = items,
                                    subtotal1000 = o.optLong("subtotal_amount_1000"),
                                    total1000 = o.optLong("total_amount_1000"),
                                    currency = o.optString("currency", "USD"),
                                )
                                st = st.copy(orderDetails = st.orderDetails + (orderId to details))
                            }
                        }
                        // ------------------------------------------------------------------
                        // History Paging
                        // ------------------------------------------------------------------
                        "HistoryBoundary" -> {
                            val chatJid = ev.optString("chat_jid")
                            val more = ev.optBoolean("more_on_phone")
                            if (chatJid.isNotBlank()) {
                                st = st.copy(
                                    chatsWithMoreHistory = if (more) st.chatsWithMoreHistory + chatJid else st.chatsWithMoreHistory - chatJid,
                                )
                            }
                        }
                        "HistoryPageFetched" -> {
                            val chatJid = ev.optString("chat_jid")
                            val end = ev.optBoolean("end_of_history")
                            if (chatJid.isNotBlank()) {
                                st = st.copy(
                                    loadingHistoryChats = st.loadingHistoryChats - chatJid,
                                    chatsWithMoreHistory = if (end) st.chatsWithMoreHistory - chatJid else st.chatsWithMoreHistory,
                                )
                            }
                        }
                        "HistoryFetchFailed" -> {
                            val chatJid = ev.optString("chat_jid")
                            val msg = ev.optString("message", "Could not load older messages")
                            st = st.copy(loadingHistoryChats = st.loadingHistoryChats - chatJid)
                            toasts += msg
                        }
                    }
                }.onFailure { err ->
                    bugs += BatchBug("bridge", evType.ifBlank { "unknown" }, err.message ?: "event error", BugSeverity.WARNING)
                }
            }

            // Finalize single sorted snapshots.
            val finalChats = if (chatsDirtySort) sortChats(chatsByJid.values) else st.chats
            val finalMsgs = if (dirtyMsgChats.isNotEmpty()) {
                val map = HashMap(st.messagesByChat)
                dirtyMsgChats.forEach { jid ->
                    val list = msgsByChat[jid]
                    if (list != null) {
                        list.sortBy { it.timestamp }
                        map[jid] = list.toList()
                    }
                }
                deletedChats.forEach { map.remove(it) }
                map
            } else if (deletedChats.isNotEmpty()) {
                st.messagesByChat - deletedChats
            } else st.messagesByChat

            val nextState = st.copy(
                chats = finalChats,
                messagesByChat = finalMsgs,
                calls = if (callsChanged) callsById.values.sortedByDescending { it.startedAt } else st.calls,
                labels = if (labelsChanged) labelsById.values.toList() else st.labels,
                quickReplies = if (quickRepliesChanged) quickRepliesById.values.toList() else st.quickReplies,
                channels = if (channelsChanged) channelsByJid.values.toList() else st.channels,
                communities = if (communitiesChanged) communitiesByJid.values.toList() else st.communities,
                statuses = if (statusesChanged) statusesList.sortedByDescending { it.timestamp } else st.statuses,
            )

            return BatchResult(
                nextState = nextState,
                dirtyChats = dirtyChats,
                deletedChats = deletedChats,
                clearedChats = clearedChats,
                dirtyMessages = dirtyMessages,
                deletedMessages = deletedMessages,
                dirtyCalls = dirtyCalls,
                dirtyLabels = dirtyLabels,
                deletedLabels = deletedLabels,
                dirtyChatLabels = dirtyChatLabels,
                replacedLabels = replacedLabels,
                dirtyQuickReplies = dirtyQuickReplies,
                deletedQuickReplies = deletedQuickReplies,
                dirtyStatuses = dirtyStatuses,
                deletedStatuses = deletedStatuses,
                mediaRefs = mediaRefs,
                settingsChanged = settingsChanged,
                syncActivitySeen = syncActivitySeen,
                pairedStateChange = pairedStateChange,
                keepAliveText = keepAliveText,
                stopKeepAlive = stopKeepAlive,
                offlineSyncCompleted = offlineSyncCompleted,
                stopSessionOnQrExpired = stopSessionOnQrExpired,
                avatarRequests = avatarRequests,
                resetAvatarRequests = resetAvatarRequests,
                followUpCommands = followUpCommands,
                resolvedStatusIds = resolvedStatusIds,
                newIncomingMessages = newIncomingMessages,
                mediaNotifications = mediaNotifications,
                bugs = bugs,
                toasts = toasts,
            )
        }

        private fun parseChannel(c: JSONObject): Channel = Channel(
            jid = c.optString("jid"),
            name = c.optString("name"),
            description = c.optString("description"),
            followers = c.optLong("followers"),
            verified = c.optBoolean("verified"),
            role = when (c.optString("role")) {
                "Owner" -> ChannelRole.OWNER
                "Admin" -> ChannelRole.ADMIN
                "Follower" -> ChannelRole.FOLLOWER
                else -> ChannelRole.GUEST
            },
            muted = c.optBoolean("muted"),
            followerMuted = c.optBoolean("follower_muted"),
            inviteCode = c.optString("invite_code").ifBlank { null },
            createdAt = c.optLong("created_at"),
        )

        private fun parseBusinessProfile(p: JSONObject): BusinessProfile {
            val websites = p.optJSONArray("websites")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val cats = p.optJSONArray("categories")?.let { a ->
                (0 until a.length()).map { j ->
                    val o = a.getJSONObject(j)
                    BusinessCategory(o.optString("id"), o.optString("name"))
                }
            }.orEmpty()
            val hours = p.optJSONArray("hours")?.let { a ->
                (0 until a.length()).map { j ->
                    val o = a.getJSONObject(j)
                    BusinessHours(
                        day = o.optString("day"),
                        mode = o.optString("mode"),
                        openMinutes = if (o.isNull("open_minutes")) null else o.optInt("open_minutes"),
                        closeMinutes = if (o.isNull("close_minutes")) null else o.optInt("close_minutes"),
                    )
                }
            }.orEmpty()
            return BusinessProfile(
                description = p.optString("description"),
                email = p.optString("email").ifBlank { null },
                websites = websites,
                categories = cats,
                address = p.optString("address").ifBlank { null },
                hoursTimezone = p.optString("hours_timezone").ifBlank { null },
                hours = hours,
            )
        }

        private fun parseBusinessProduct(p: JSONObject): BusinessProduct = BusinessProduct(
            id = p.optString("id"),
            name = p.optString("name"),
            description = p.optString("description"),
            priceAmount1000 = if (p.isNull("price_amount_1000")) null else p.optLong("price_amount_1000"),
            saleAmount1000 = if (p.isNull("sale_amount_1000")) null else p.optLong("sale_amount_1000"),
            currency = p.optString("price_currency", "USD"),
            availability = p.optString("availability", "IN_STOCK"),
            hidden = p.optBoolean("hidden"),
            imageUrl = p.optString("image_url").ifBlank { null },
        )

        private fun parseLiveMessage(m: JSONObject): Message {
            val k = m.optJSONObject("kind")
            val content: MessageContent = when (k?.optString("kind")) {
                "Poll" -> {
                    val opts = k.optJSONArray("options")?.let { a ->
                        (0 until a.length()).map { idx ->
                            val o = a.getJSONObject(idx)
                            PollOption(o.optString("label"), o.optInt("votes"))
                        }
                    }.orEmpty()
                    val mv = k.optJSONArray("my_votes")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty()
                    val cor = if (k.isNull("correct")) null else k.optInt("correct")
                    MessageContent.Poll(k.optString("question"), opts, k.optBoolean("multiple"), mv, cor)
                }
                "Event" -> MessageContent.Event(
                    name = k.optString("name"),
                    description = k.optString("description"),
                    startTime = k.optLong("start_time"),
                    endTime = k.optLong("end_time"),
                    location = k.optString("location"),
                    joinLink = k.optString("join_link"),
                    scheduledCall = k.optBoolean("scheduled_call"),
                    extraGuests = k.optBoolean("extra_guests"),
                    canceled = k.optBoolean("canceled"),
                    myRsvp = if (k.isNull("my_rsvp")) null else when (k.optString("my_rsvp")) {
                        "Going" -> EventRsvp.GOING
                        "Maybe" -> EventRsvp.MAYBE
                        "NotGoing" -> EventRsvp.NOT_GOING
                        else -> null
                    },
                    going = k.optInt("going"),
                    maybe = k.optInt("maybe"),
                    notGoing = k.optInt("not_going"),
                )
                "Location" -> MessageContent.Location(k.optString("name"), k.optDouble("latitude"), k.optDouble("longitude"))
                "Contact" -> MessageContent.Contact(k.optString("name"), k.optString("phone"))
                "Order" -> MessageContent.Order(
                    k.optString("order_id"),
                    k.optString("token"),
                    k.optInt("item_count"),
                    k.optLong("total_amount_1000"),
                    k.optString("currency"),
                    k.optString("status"),
                )
                "Product" -> MessageContent.Product(
                    title = k.optString("title"),
                    description = k.optString("description"),
                    priceAmount1000 = if (k.isNull("price_amount_1000")) null else k.optLong("price_amount_1000"),
                    currency = k.optString("currency"),
                    retailerId = k.optString("retailer_id"),
                    url = k.optString("url"),
                    catalogTitle = k.optString("catalog_title"),
                    footer = k.optString("footer"),
                    thumbnailB64 = k.optString("thumbnail").ifBlank { null },
                )
                "Buttons" -> {
                    val btns = k.optJSONArray("buttons")?.let { a ->
                        (0 until a.length()).map { idx ->
                            val b = a.getJSONObject(idx)
                            val act = b.optJSONObject("action")?.let { ao ->
                                ButtonAction(ao.optString("type"), ao.optString("value"))
                            }
                            InteractiveButton(b.optString("id"), b.optString("text"), b.optInt("index"), act)
                        }
                    }.orEmpty()
                    MessageContent.Buttons(k.optString("footer"), k.optString("flavor", "Buttons"), btns)
                }
                "ListMsg" -> {
                    val secs = k.optJSONArray("sections")?.let { a ->
                        (0 until a.length()).map { idx ->
                            val s = a.getJSONObject(idx)
                            val rows = s.optJSONArray("rows")?.let { ra ->
                                (0 until ra.length()).map { j ->
                                    val r = ra.getJSONObject(j)
                                    ListMsgRow(r.optString("id"), r.optString("title"), r.optString("description"))
                                }
                            }.orEmpty()
                            ListMsgSection(s.optString("title"), rows)
                        }
                    }.orEmpty()
                    MessageContent.ListMsg(k.optString("description"), k.optString("button_label", "Options"), k.optString("footer"), secs)
                }
                "Carousel" -> {
                    val cards = k.optJSONArray("cards")?.let { a ->
                        (0 until a.length()).map { idx ->
                            val c = a.getJSONObject(idx)
                            val btns = c.optJSONArray("buttons")?.let { ba -> (0 until ba.length()).map { ba.optString(it) } }.orEmpty()
                            CarouselCard(
                                title = c.optString("title"),
                                body = c.optString("body"),
                                imageLabel = c.optString("image").ifBlank { null },
                                thumbnailB64 = c.optString("thumbnail").ifBlank { null },
                                buttons = btns,
                            )
                        }
                    }.orEmpty()
                    MessageContent.Carousel(k.optString("body"), cards)
                }
                "Media" -> MessageContent.Media(
                    mediaKind = runCatching { MediaKind.valueOf(k.optString("media", "DOCUMENT").uppercase()) }.getOrDefault(MediaKind.DOCUMENT),
                    caption = k.optString("caption"),
                    seconds = k.optInt("seconds"),
                    sizeBytes = k.optLong("size_bytes"),
                    fileName = m.optString("document_name").ifBlank { null },
                    pageCount = if (m.isNull("document_page_count")) null else m.optInt("document_page_count"),
                    width = if (m.isNull("video_width")) null else m.optInt("video_width"),
                    height = if (m.isNull("video_height")) null else m.optInt("video_height"),
                    gifPlayback = m.optBoolean("gif_playback"),
                    videoNote = m.optBoolean("video_note"),
                    stickerAnimated = m.optBoolean("sticker_animated"),
                    stickerLottie = m.optBoolean("sticker_lottie"),
                    waveform = decodeWaveform(m.optString("voice_waveform").ifBlank { null }),
                )
                "Notice" -> MessageContent.Notice(
                    when (k.optString("notice")) {
                        "Business" -> NoticeKind.BUSINESS
                        "MetaAi" -> NoticeKind.META_AI
                        "OneTimeCode" -> NoticeKind.ONE_TIME_CODE
                        else -> NoticeKind.ENCRYPTION
                    },
                )
                "Unsupported" -> MessageContent.Unsupported(k.optString("label"))
                "Unavailable" -> MessageContent.Unavailable
                "Other" -> MessageContent.Other(k.optString("label"))
                else -> MessageContent.Text
            }
            val reactions = m.optJSONArray("reactions")?.let { a ->
                (0 until a.length()).map { idx ->
                    val r = a.getJSONObject(idx)
                    ReactionCount(r.optString("emoji"), r.optInt("count"))
                }
            }.orEmpty()
            val mentions = m.optJSONArray("mentions")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            val linkPreview = m.optJSONObject("link_preview")?.let { lp ->
                LinkPreview(
                    title = lp.optString("title"),
                    description = lp.optString("description"),
                    url = lp.optString("url"),
                    thumbnailB64 = lp.optString("thumbnail").ifBlank { null },
                )
            }
            val thumb = m.optString("photo_thumbnail")
                .ifBlank { m.optString("video_thumbnail") }
                .ifBlank { m.optString("sticker_thumbnail") }
                .ifBlank { m.optString("document_thumbnail") }
                .ifBlank { m.optString("location_thumbnail") }
                .ifBlank { null }
            return Message(
                id = m.optString("id"),
                chatJid = m.optString("chat_jid"),
                serverId = if (m.isNull("server_id")) null else m.optLong("server_id"),
                sender = m.optString("sender").ifBlank { null },
                senderJid = m.optString("sender_jid").ifBlank { null },
                body = m.optString("body"),
                timestamp = m.optLong("timestamp"),
                fromMe = m.optBoolean("from_me"),
                content = content,
                delivery = m.optString("delivery").ifBlank { null }?.let { runCatching { DeliveryState.valueOf(it.uppercase()) }.getOrNull() },
                reactions = reactions,
                myReaction = m.optString("my_reaction").ifBlank { null },
                viewsCount = if (m.isNull("views_count")) null else m.optLong("views_count"),
                quotedId = m.optString("quoted_id").ifBlank { null },
                quotedSender = m.optString("quoted_sender").ifBlank { null },
                quotedBody = m.optString("quoted_body").ifBlank { null },
                linkPreview = linkPreview,
                edited = m.optBoolean("edited"),
                forwarded = m.optBoolean("forwarded"),
                forwardingScore = m.optInt("forwarding_score"),
                starred = m.optBoolean("starred"),
                pinned = m.optBoolean("pinned"),
                viewOnce = m.optBoolean("view_once"),
                expiresAt = m.optLong("expires_at"),
                mentions = mentions,
                thumbnailB64 = thumb,
                commentParentId = m.optString("comment_parent_id").ifBlank { null },
            )
        }
    }
}
