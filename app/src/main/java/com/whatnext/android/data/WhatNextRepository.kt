package com.whatnext.android.data

import android.content.Context
import com.whatnext.android.bridge.NativeBridge
import com.whatnext.android.model.*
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

/** Central state repository driving both Live Rust WhatsApp sessions and Demo mode. */
class WhatNextRepository(private val context: Context) {
    private val settingsStore = AppSettingsStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var archiveDb: ArchiveDb
    private var sessionId: Long = 0L
    private var pollJob: Job? = null
    private var pairRequestJob: Job? = null
    private val requestedAvatars = mutableSetOf<String>()
    @Volatile
    private var activeOpenChatJid: String? = null

    private fun maybeRequestAvatar(jid: String) {
        if (_state.value.isDemo || sessionId == 0L || jid.isBlank()) return
        synchronized(requestedAvatars) {
            if (requestedAvatars.size >= 40 || !requestedAvatars.add(jid)) return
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

    fun setActiveOpenChat(jid: String?) {
        activeOpenChatJid = jid
    }

    fun hasSavedWhatsappSession(slot: String = _state.value.settings.activeSlot): Boolean {
        val f = File(context.filesDir, "whatnext/accounts/$slot/session.db")
        return settingsStore.isSlotPaired(slot) && f.exists() && f.length() > 0L
    }

    private fun clearUnpairedSessionFiles(slot: String, force: Boolean = false) {
        if (!force && settingsStore.isSlotPaired(slot)) return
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
        startLiveSession(connectQr = false)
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
        val cachedMsgs = runCatching { archiveDb.loadAllMessages() }.getOrDefault(emptyMap())
        val initial = if (regAccount != null && !savedLiveSession) {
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
                bugIssues = settingsStore.loadBugIssues(),
            )
        } else {
            AppState(
                isLinked = false,
                isLocalOnly = false,
                hasSavedSession = savedLiveSession,
                isAppLocked = hasAppPin,
                hasAppLockPin = hasAppPin,
                hasChatLockPin = hasChatPin,
                settings = effectiveSettings,
                chats = cachedChats,
                messagesByChat = cachedMsgs,
                bugIssues = settingsStore.loadBugIssues(),
            )
        }
        _state = MutableStateFlow(initial)
        state = _state.asStateFlow()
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

    fun startLiveSession(connectQr: Boolean = true) {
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
        clearUnpairedSessionFiles(s.activeSlot)
        synchronized(requestedAvatars) { requestedAvatars.clear() }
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
                val raw = runCatching { NativeBridge.nativePollEvents(sessionId, 64) }.getOrDefault("[]")
                if (raw.length > 2) {
                    runCatching {
                        val arr = JSONArray(raw)
                        for (i in 0 until arr.length()) {
                            handleBridgeEvent(arr.getJSONObject(i))
                        }
                    }
                }
                delay(50L)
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

    fun lockAppNow() {
        if (_state.value.hasAppLockPin) {
            _state.update { it.copy(isAppLocked = true) }
        }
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
                localPath = localPath,
                fileName = fileName,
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
    fun postTextStatus(text: String, bgArgb: Long, fontStyle: Int) {
        if (text.isBlank()) return
        val post = StatusPost(
            id = FormatUtils.mintMessageId(),
            authorJid = "me",
            authorName = "My status",
            body = text.trim(),
            timestamp = System.currentTimeMillis() / 1000L,
            fromMe = true,
            backgroundArgb = bgArgb,
            fontStyle = fontStyle,
        )
        _state.update { it.copy(statuses = listOf(post) + it.statuses) }
        sendCommand(JSONObject().put("type", "PostTextStatus").put("text", text.trim()).put("background_argb", bgArgb.toInt()).put("font", fontStyle))
        showToast("Status posted")
    }

    fun markStatusSeen(statusId: String) {
        _state.update { st -> st.copy(statuses = st.statuses.map { if (it.id == statusId) it.copy(seen = true) else it }) }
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
        _state.update { st ->
            val cur = st.statuses.firstOrNull { it.authorJid == authorJid }?.muted ?: false
            st.copy(statuses = st.statuses.map { if (it.authorJid == authorJid) it.copy(muted = !cur) else it })
        }
    }

    fun deleteStatus(statusId: String) {
        _state.update { st -> st.copy(statuses = st.statuses.filterNot { it.id == statusId }) }
        sendCommand(JSONObject().put("type", "DeleteStatus").put("message_id", statusId).put("recipients", JSONArray()))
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

    fun computeStorageBreakdown(): Map<String, Long> {
        val msgs = _state.value.messagesByChat.values.flatten()
        var photos = 0L; var videos = 0L; var docs = 0L; var voice = 0L
        msgs.forEach { m ->
            val c = m.content as? MessageContent.Media ?: return@forEach
            val sz = c.sizeBytes.takeIf { it > 0 } ?: 180_000L
            when (c.mediaKind) {
                MediaKind.PHOTO, MediaKind.STICKER -> photos += sz
                MediaKind.VIDEO -> videos += sz
                MediaKind.DOCUMENT -> docs += sz
                MediaKind.VOICE, MediaKind.AUDIO -> voice += sz
            }
        }
        return mapOf(
            "Photos" to photos,
            "Videos" to videos,
            "Documents" to docs,
            "Voice & Audio" to voice,
            "Cache" to calculateCacheBytes(),
        )
    }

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

    private fun handleBridgeEvent(ev: JSONObject) {
        when (ev.optString("type")) {
            "QrCode" -> {
                val payload = ev.optString("payload")
                val mat = ev.optJSONObject("matrix")?.let {
                    QrMatrix(it.optInt("size"), it.optString("modules"))
                }
                _state.update {
                    it.copy(
                        whatsappServerReady = true,
                        connectPhase = if (it.isRequestingPairCode || !it.pairCode.isNullOrBlank()) ConnectPhase.PHONE else ConnectPhase.QR,
                        qrPayload = payload,
                        qrMatrix = mat,
                        qrReceivedAtMs = System.currentTimeMillis(),
                        qrExpired = false,
                        connectionStatusDetail = null,
                    )
                }
            }
            "QrExpired" -> {
                val hasActivePairFlow = !_state.value.pairCode.isNullOrBlank() || _state.value.isRequestingPairCode
                _state.update {
                    it.copy(
                        qrExpired = true,
                        whatsappServerReady = if (hasActivePairFlow) it.whatsappServerReady else false,
                    )
                }
                if (!hasActivePairFlow) {
                    // whatsapp-rust closes the socket on QR exhaustion when no pair code is outstanding.
                    stopSession()
                }
            }
            "PairCode" -> {
                val code = ev.optString("code")
                _state.update {
                    it.copy(
                        whatsappServerReady = true,
                        connectPhase = ConnectPhase.PHONE,
                        pairCode = code,
                        isRequestingPairCode = false,
                        pairError = null,
                        connectionStatusDetail = null,
                    )
                }
                if (code.isNotBlank()) {
                    WhatsAppKeepAliveService.start(context, "Enter code $code in WhatsApp → Linked devices")
                }
            }
            "PasskeyConfirmation" -> _state.update { it.copy(whatsappServerReady = true, connectPhase = ConnectPhase.PASSKEY, passkeyCode = ev.optString("code")) }
            "PasskeyFailed" -> {
                val msg = ev.optString("message", "Passkey verification failed")
                _state.update { it.copy(isRequestingPairCode = false, pairError = msg) }
                if (!_state.value.isLinked) WhatsAppKeepAliveService.stop(context)
                showToast(msg)
            }
            "Connected" -> {
                settingsStore.clearRegisteredAccount()
                settingsStore.setSlotPaired(_state.value.settings.activeSlot, true)
                _state.update {
                    it.copy(
                        whatsappServerReady = true,
                        isLinked = true,
                        isLocalOnly = false,
                        hasSavedSession = true,
                        isRequestingPairCode = false,
                        pairError = null,
                        connectionStatusDetail = null,
                        connectionBanner = ConnectionBannerState.ONLINE,
                    )
                }
                WhatsAppKeepAliveService.start(context, "Syncing WhatsApp chats…")
            }
            "LoggedOut" -> {
                settingsStore.setSlotPaired(_state.value.settings.activeSlot, false)
                WhatsAppKeepAliveService.stop(context)
                _state.update {
                    it.copy(
                        whatsappServerReady = false,
                        isLinked = false,
                        isLocalOnly = false,
                        hasSavedSession = false,
                        isRequestingPairCode = false,
                        pairCode = null,
                        connectPhase = ConnectPhase.PHONE,
                        qrPayload = null,
                        qrMatrix = null,
                        qrReceivedAtMs = 0L,
                    )
                }
            }
            "AccountRestricted" -> showToast("WhatsApp temporarily restricted sending on this account.")
            "MetaAiOffered" -> _state.update { it.copy(metaAiOfferedJid = ev.optString("chat_jid").ifBlank { it.metaAiOfferedJid }) }
            "ConnectionLost" -> {
                val reason = ev.optString("reason").ifBlank { null }
                _state.update {
                    it.copy(
                        whatsappServerReady = false,
                        connectionStatusDetail = reason,
                        connectionBanner = ConnectionBannerState.RECONNECTING,
                    )
                }
            }
            "SyncProgress" -> _state.update {
                it.copy(syncPercent = if (ev.isNull("percent")) null else ev.optInt("percent"))
            }
            "SyncCompleted" -> {
                WhatsAppKeepAliveService.stop(context)
                _state.update { it.copy(syncPercent = null, connectionBanner = ConnectionBannerState.ONLINE) }
            }
            "SyncInterrupted" -> _state.update { it.copy(connectionBanner = ConnectionBannerState.SYNC_PAUSED) }
            "TemporaryBan" -> _state.update { it.copy(connectionBanner = ConnectionBannerState.BANNED) }
            "Crashed" -> {
                val summary = ev.optString("summary", "Backend restarted")
                recordBug("backend", "crash", summary, BugSeverity.CRITICAL)
                if (!_state.value.isLinked) WhatsAppKeepAliveService.stop(context)
                _state.update {
                    it.copy(
                        connectionBanner = ConnectionBannerState.CRASHED,
                        isRequestingPairCode = false,
                        pairError = summary,
                    )
                }
            }
            "Error" -> {
                val msg = ev.optString("message", "Unknown error")
                recordBug("backend", "error", msg, BugSeverity.ERROR)
                if (!_state.value.isLinked) WhatsAppKeepAliveService.stop(context)
                _state.update { it.copy(isRequestingPairCode = false, pairError = msg) }
                showToast(msg)
            }
            "OwnProfile" -> ev.optJSONObject("profile")?.let { p ->
                _state.update {
                    it.copy(
                        ownProfile = OwnProfileState(
                            name = p.optString("name", it.ownProfile.name),
                            jid = p.optString("jid"),
                            lid = p.optString("lid"),
                            about = p.optString("about"),
                            username = p.optString("username").ifBlank { null },
                            photoB64 = p.optString("photo").ifBlank { null },
                        ),
                    )
                }
            }
            "ChatUpsert" -> ev.optJSONObject("chat")?.let { c ->
                val jid = c.optString("jid")
                val kind = when (c.optString("kind")) {
                    "Group" -> ChatKind.GROUP
                    "Channel" -> ChatKind.CHANNEL
                    "Broadcast" -> ChatKind.BROADCAST
                    else -> ChatKind.DM
                }
                val newChat = Chat(
                    jid = jid,
                    title = c.optString("title", jid.substringBefore('@')),
                    kind = kind,
                    preview = RichTextParser.flattenPreview(c.optString("preview")),
                    previewSender = c.optString("preview_sender").ifBlank { null },
                    timestamp = c.optLong("timestamp"),
                    unreadCount = c.optInt("unread"),
                    archived = c.optBoolean("archived"),
                    locked = c.optBoolean("locked"),
                    pinned = c.optBoolean("pinned"),
                    muted = c.optBoolean("muted"),
                    muteUntil = c.optLong("mute_until"),
                    disappearingSecs = c.optInt("ephemeral_secs"),
                    parentJid = c.optString("parent_jid").ifBlank { null },
                    isParent = c.optBoolean("is_parent"),
                    metaAi = FormatUtils.isMetaAiJid(jid),
                    verified = FormatUtils.isMetaAiJid(jid),
                    avatarSeed = FormatUtils.avatarSeedForJid(jid),
                )
                runCatching { archiveDb.upsertChat(newChat) }
                _state.update { st ->
                    val existing = st.chats.firstOrNull { it.jid == jid }
                    val merged = if (existing != null) {
                        newChat.copy(
                            unreadCount = if (c.optBoolean("unread_reported") || newChat.unreadCount > 0) newChat.unreadCount else existing.unreadCount,
                            pinned = existing.pinned || newChat.pinned,
                            archived = existing.archived || newChat.archived,
                            muted = existing.muted || newChat.muted,
                            locked = existing.locked || newChat.locked,
                            favorite = existing.favorite,
                            labelIds = existing.labelIds,
                            draft = existing.draft,
                        )
                    } else newChat
                    val next = (st.chats.filterNot { it.jid == jid } + merged)
                        .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp })
                    st.copy(chats = next)
                }
                if (_state.value.chats.firstOrNull { it.jid == jid }?.photoB64.isNullOrBlank()) {
                    maybeRequestAvatar(jid)
                }
            }
            "ChatRenamed" -> {
                val jid = ev.optString("chat_jid")
                val title = ev.optString("title").trim()
                if (jid.isNotBlank() && title.isNotBlank()) {
                    var updated: Chat? = null
                    _state.update { st ->
                        val next = st.chats.map { c ->
                            if (c.jid == jid) c.copy(title = title).also { updated = it } else c
                        }
                        st.copy(chats = next)
                    }
                    updated?.let { runCatching { archiveDb.upsertChat(it) } }
                }
            }
            "SavedContacts" -> ev.optJSONArray("contacts")?.let { arr ->
                val list = mutableListOf<Pair<String, String>>()
                val nameMap = mutableMapOf<String, String>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val jid = o.optString("jid")
                    val name = o.optString("name").trim()
                    if (jid.isNotBlank() && name.isNotBlank()) {
                        list += jid to name
                        nameMap[jid] = name
                    }
                }
                _state.update { st ->
                    val nextChats = st.chats.map { c ->
                        val resolved = nameMap[c.jid]
                        val rawUser = c.jid.substringBefore('@')
                        if (resolved != null && (c.title == rawUser || c.title == "+$rawUser" || c.title.isBlank())) {
                            c.copy(title = resolved)
                        } else c
                    }
                    st.copy(savedContacts = list, chats = nextChats)
                }
            }
            "ContactResolved" -> ev.optJSONObject("chat")?.let { c ->
                val jid = c.optString("jid")
                val title = c.optString("title", jid.substringBefore('@'))
                if (jid.isNotBlank()) {
                    val resolved = Chat(
                        jid = jid,
                        title = title,
                        kind = ChatKind.DM,
                        timestamp = maxOf(c.optLong("timestamp"), System.currentTimeMillis() / 1000L),
                        avatarSeed = FormatUtils.avatarSeedForJid(jid),
                    )
                    _state.update { st ->
                        val existing = st.chats.firstOrNull { it.jid == jid }
                        val merged = existing?.copy(title = if (existing.title.startsWith("+") || existing.title == jid.substringBefore('@')) title else existing.title) ?: resolved
                        st.copy(chats = (st.chats.filterNot { it.jid == jid } + merged).sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp }))
                    }
                    maybeRequestAvatar(jid)
                    showToast("Verified on WhatsApp")
                }
            }
            "ContactNotFound" -> {
                showToast("Number +${ev.optString("phone")} is not registered on WhatsApp")
            }
            "MessageUpsert" -> ev.optJSONObject("message")?.let { m ->
                val msg = parseLiveMessage(m)
                runCatching { archiveDb.upsertMessage(msg) }
                var chatToPersist: Chat? = null
                _state.update { st ->
                    val cur = st.messagesByChat[msg.chatJid].orEmpty()
                    val isExisting = cur.any { it.id == msg.id }
                    val nextMsgs = if (isExisting) cur.map { if (it.id == msg.id) msg else it }
                    else (cur + msg).sortedBy { it.timestamp }
                    val existingChat = st.chats.firstOrNull { it.jid == msg.chatJid }
                    val preview = RichTextParser.flattenPreview(msg.body)
                    val shouldIncUnread = !msg.fromMe && !isExisting && activeOpenChatJid != msg.chatJid
                    val updatedChat = if (existingChat != null) {
                        existingChat.copy(
                            preview = if (preview.isNotBlank()) preview else existingChat.preview,
                            previewDelivery = if (msg.fromMe) msg.delivery else existingChat.previewDelivery,
                            timestamp = maxOf(existingChat.timestamp, msg.timestamp),
                            unreadCount = if (shouldIncUnread) existingChat.unreadCount + 1 else existingChat.unreadCount,
                        )
                    } else {
                        val kind = when {
                            msg.chatJid.endsWith("@g.us") -> ChatKind.GROUP
                            msg.chatJid.endsWith("@newsletter") -> ChatKind.CHANNEL
                            else -> ChatKind.DM
                        }
                        Chat(
                            jid = msg.chatJid,
                            title = msg.sender?.takeIf { it.isNotBlank() } ?: msg.chatJid.substringBefore('@'),
                            kind = kind,
                            preview = preview,
                            previewDelivery = if (msg.fromMe) msg.delivery else null,
                            timestamp = msg.timestamp,
                            unreadCount = if (shouldIncUnread) 1 else 0,
                            metaAi = FormatUtils.isMetaAiJid(msg.chatJid),
                            verified = FormatUtils.isMetaAiJid(msg.chatJid),
                            avatarSeed = FormatUtils.avatarSeedForJid(msg.chatJid),
                        )
                    }
                    chatToPersist = updatedChat
                    val nextChats = (st.chats.filterNot { it.jid == msg.chatJid } + updatedChat)
                        .sortedWith(compareByDescending<Chat> { it.pinned }.thenByDescending { it.timestamp })
                    st.copy(chats = nextChats, messagesByChat = st.messagesByChat + (msg.chatJid to nextMsgs))
                }
                chatToPersist?.let { runCatching { archiveDb.upsertChat(it) } }
            }
            "MessageSendFailed" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map {
                        if (it.id == msgId) it.copy(delivery = DeliveryState.FAILED) else it
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
                showToast("Message could not be delivered — check connection or verify the number is on WhatsApp")
            }
            "SenderNamed" -> {
                val jid = ev.optString("sender_jid").ifBlank { ev.optString("jid") }
                val name = ev.optString("name").trim()
                if (jid.isNotBlank() && name.isNotBlank()) {
                    _state.update { st ->
                        val next = st.chats.map { c ->
                            val rawUser = c.jid.substringBefore('@')
                            if (c.jid == jid && (c.title == rawUser || c.title == "+$rawUser" || c.title.isBlank())) {
                                c.copy(title = name)
                            } else c
                        }
                        st.copy(chats = next)
                    }
                }
            }
            "ChatDeleted", "ChatRemoved" -> {
                val chatJid = ev.optString("chat_jid")
                _state.update { st ->
                    st.copy(
                        chats = st.chats.filterNot { it.jid == chatJid },
                        messagesByChat = st.messagesByChat - chatJid,
                    )
                }
                if (!_state.value.isDemo) runCatching { archiveDb.deleteChat(chatJid) }
            }
            "AvatarBytes" -> {
                val jid = ev.optString("jid")
                val bytesB64 = ev.optString("bytes")
                if (jid.isNotBlank() && bytesB64.isNotBlank()) {
                    var updated: Chat? = null
                    _state.update { st ->
                        val next = st.chats.map { c ->
                            if (c.jid == jid) c.copy(photoB64 = bytesB64).also { updated = it } else c
                        }
                        st.copy(chats = next)
                    }
                    updated?.let { runCatching { archiveDb.upsertChat(it) } }
                }
            }
            "ChatPhoto", "ProfilePhoto" -> {
                val jid = ev.optString("jid")
                val photo = ev.optString("photo")
                if (jid.isNotBlank() && photo.isNotBlank()) {
                    updateChat(jid) { it.copy(photoB64 = photo) }
                }
            }
            "ReactionUpdate" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val emoji = ev.optString("emoji")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                        if (m.id == msgId) {
                            val map = m.reactions.associate { it.emoji to it.count }.toMutableMap()
                            if (emoji.isNotBlank()) map[emoji] = (map[emoji] ?: 0) + 1
                            m.copy(reactions = map.entries.map { ReactionCount(it.key, it.value) })
                        } else m
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "PollVote" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val selected = ev.optJSONArray("selected")?.let { a -> (0 until a.length()).map { a.getInt(it) } } ?: emptyList()
                val fromMe = ev.optBoolean("from_me")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                        if (m.id == msgId && m.content is MessageContent.Poll) {
                            val p = m.content
                            val opts = p.options.mapIndexed { idx, o ->
                                if (idx in selected) o.copy(votes = o.votes + 1) else o
                            }
                            m.copy(content = p.copy(options = opts, myVotes = if (fromMe) selected else p.myVotes))
                        } else m
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "EventResponse" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val resp = ev.optString("response")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map { m ->
                        if (m.id == msgId && m.content is MessageContent.Event) {
                            val e = m.content
                            val next = when (resp) {
                                "Going" -> e.copy(going = e.going + 1)
                                "Maybe" -> e.copy(maybe = e.maybe + 1)
                                else -> e.copy(notGoing = e.notGoing + 1)
                            }
                            m.copy(content = next)
                        } else m
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "GroupMembers" -> {
                val chatJid = ev.optString("chat_jid")
                val arr = ev.optJSONArray("members")
                if (chatJid.isNotBlank() && arr != null) {
                    val members = (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        GroupMember(
                            jid = o.optString("jid"),
                            name = o.optString("name", o.optString("jid").substringBefore('@')),
                            isAdmin = o.optBoolean("is_admin"),
                            label = o.optString("label").ifBlank { null },
                        )
                    }
                    _state.update { it.copy(groupMembers = it.groupMembers + (chatJid to members)) }
                }
            }
            "GroupInviteLink" -> {
                val chatJid = ev.optString("chat_jid")
                val link = ev.optString("link")
                if (chatJid.isNotBlank() && link.isNotBlank()) {
                    _state.update { it.copy(groupInviteLinks = it.groupInviteLinks + (chatJid to link)) }
                }
            }
            "JoinRequests" -> {
                val chatJid = ev.optString("chat_jid")
                val arr = ev.optJSONArray("requests")
                if (chatJid.isNotBlank() && arr != null) {
                    val reqs = (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        o.optString("jid") to o.optString("name", o.optString("jid").substringBefore('@'))
                    }
                    _state.update { it.copy(groupJoinRequests = it.groupJoinRequests + (chatJid to reqs)) }
                }
            }
            "ChatReadChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(unreadCount = ev.optInt("unread_count", 0)) }
            "PinChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(pinned = ev.optBoolean("pinned")) }
            "ArchiveChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(archived = ev.optBoolean("archived")) }
            "MuteChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(muted = ev.optBoolean("muted"), muteUntil = ev.optLong("mute_until")) }
            "LockChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(locked = ev.optBoolean("locked")) }
            "DisappearingChanged" -> updateChat(ev.optString("chat_jid")) { it.copy(disappearingSecs = ev.optInt("duration_secs")) }
            "StarChanged" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val starred = ev.optBoolean("starred")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map { if (it.id == msgId) it.copy(starred = starred) else it }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "MessageDeletedForMe" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().filterNot { it.id == msgId }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
                if (!_state.value.isDemo) runCatching { archiveDb.deleteMessage(chatJid, msgId) }
            }
            "MessageSent" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val echoId = ev.optString("echo_id").ifBlank { msgId }
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map {
                        if (it.id == echoId || it.id == msgId) it.copy(id = msgId, delivery = DeliveryState.SENT) else it
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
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
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map {
                        if (it.id in ids) it.copy(delivery = ds) else it
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "TypingReceived" -> {
                val chatJid = ev.optString("chat_jid")
                updateChat(chatJid) { it.copy(typing = ev.optBoolean("typing")) }
            }
            "PresenceReceived" -> {
                val chatJid = ev.optString("chat_jid")
                val online = ev.optBoolean("online")
                updateChat(chatJid) { it.copy(online = online, subtitle = if (online) "online" else it.subtitle) }
            }
            "MessageEdited" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                val body = ev.optString("new_body")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map { if (it.id == msgId) it.copy(body = body, edited = true) else it }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "MessageRevoked" -> {
                val chatJid = ev.optString("chat_jid")
                val msgId = ev.optString("message_id")
                _state.update { st ->
                    val list = st.messagesByChat[chatJid].orEmpty().map {
                        if (it.id == msgId) it.copy(body = "This message was deleted", revoked = true, content = MessageContent.Text) else it
                    }
                    st.copy(messagesByChat = st.messagesByChat + (chatJid to list))
                }
            }
            "ChannelsListed" -> ev.optJSONArray("channels")?.let { arr ->
                val list = (0 until arr.length()).map { parseChannel(arr.getJSONObject(it)) }
                _state.update { it.copy(channels = list) }
            }
            "ParticipatingCommunities" -> ev.optJSONArray("communities")?.let { arr ->
                val list = (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    Community(o.optString("jid"), o.optString("name", "Community"), o.optString("description"), o.optInt("participant_count"))
                }
                _state.update { it.copy(communities = list) }
            }
            "StatusReceived" -> ev.optJSONObject("status")?.let { s ->
                val post = StatusPost(
                    id = s.optString("id"),
                    authorJid = s.optString("author_jid"),
                    authorName = s.optString("author_name", s.optString("author_jid").substringBefore('@')),
                    body = s.optString("body"),
                    timestamp = s.optLong("timestamp"),
                    fromMe = s.optBoolean("from_me"),
                    backgroundArgb = if (s.isNull("background_argb")) null else s.optLong("background_argb"),
                    thumbnailB64 = s.optString("photo_thumbnail").ifBlank { s.optString("video_thumbnail").ifBlank { null } },
                )
                _state.update { st -> st.copy(statuses = listOf(post) + st.statuses.filterNot { it.id == post.id }) }
            }
            "IncomingCall" -> _state.update {
                it.copy(
                    activeCall = ActiveCall(
                        callId = ev.optString("call_id"),
                        chatJid = ev.optString("chat_jid"),
                        displayName = it.chats.firstOrNull { c -> c.jid == ev.optString("chat_jid") }?.title ?: ev.optString("chat_jid").substringBefore('@'),
                        video = ev.optBoolean("video"),
                        incoming = true,
                        phase = CallPhase.INCOMING,
                    ),
                )
            }
            "CallChanged" -> {
                val ph = when (ev.optString("phase")) {
                    "Ringing" -> CallPhase.RINGING
                    "Connecting" -> CallPhase.CONNECTING
                    "Active" -> CallPhase.ACTIVE
                    else -> CallPhase.ENDED
                }
                _state.update {
                    if (ph == CallPhase.ENDED) it.copy(activeCall = null)
                    else it.copy(activeCall = it.activeCall?.copy(phase = ph, seconds = ev.optInt("seconds")))
                }
            }
        }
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

    private fun parseLiveMessage(m: JSONObject): Message {
        val k = m.optJSONObject("kind")
        val content: MessageContent = when (k?.optString("kind")) {
            "Poll" -> {
                val opts = k.optJSONArray("options")?.let { a ->
                    (0 until a.length()).map { i ->
                        val o = a.getJSONObject(i)
                        PollOption(o.optString("label"), o.optInt("votes"))
                    }
                }.orEmpty()
                val mv = k.optJSONArray("my_votes")?.let { a -> (0 until a.length()).map { a.getInt(it) } }.orEmpty()
                MessageContent.Poll(k.optString("question"), opts, k.optBoolean("multiple"), mv)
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
                going = k.optInt("going"),
                maybe = k.optInt("maybe"),
                notGoing = k.optInt("not_going"),
            )
            "Location" -> MessageContent.Location(k.optString("name"), k.optDouble("latitude"), k.optDouble("longitude"))
            "Contact" -> MessageContent.Contact(k.optString("name"), k.optString("phone"))
            "Order" -> MessageContent.Order(k.optString("order_id"), k.optString("token"), k.optInt("item_count"), k.optLong("total_amount_1000"), k.optString("currency"), k.optString("status"))
            "Product" -> MessageContent.Product(k.optString("title"), k.optString("description"), if (k.isNull("price_amount_1000")) null else k.optLong("price_amount_1000"), k.optString("currency"))
            "Media" -> MessageContent.Media(
                mediaKind = runCatching { MediaKind.valueOf(k.optString("media", "DOCUMENT").uppercase()) }.getOrDefault(MediaKind.DOCUMENT),
                caption = k.optString("caption"),
                seconds = k.optInt("seconds"),
                sizeBytes = k.optLong("size_bytes"),
                fileName = m.optString("document_name").ifBlank { null },
                pageCount = if (m.isNull("document_page_count")) null else m.optInt("document_page_count"),
                width = if (m.isNull("video_width")) null else m.optInt("video_width"),
                height = if (m.isNull("video_height")) null else m.optInt("video_height"),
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
            (0 until a.length()).map { i ->
                val r = a.getJSONObject(i)
                ReactionCount(r.optString("emoji"), r.optInt("count"))
            }
        }.orEmpty()
        val thumb = m.optString("photo_thumbnail").ifBlank { m.optString("video_thumbnail").ifBlank { m.optString("sticker_thumbnail").ifBlank { null } } }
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
            edited = m.optBoolean("edited"),
            forwarded = m.optBoolean("forwarded"),
            forwardingScore = m.optInt("forwarding_score"),
            starred = m.optBoolean("starred"),
            pinned = m.optBoolean("pinned"),
            viewOnce = m.optBoolean("view_once"),
            expiresAt = m.optLong("expires_at"),
            thumbnailB64 = thumb,
            commentParentId = m.optString("comment_parent_id").ifBlank { null },
        )
    }
}
