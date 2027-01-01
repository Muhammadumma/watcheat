package com.whatnext.android.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.whatnext.android.model.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Per-account SQLite chat archive (mirrors crates/store). */
class ArchiveDb(context: Context, slot: String) :
    SQLiteOpenHelper(
        context,
        File(File(context.filesDir, "accounts/$slot").apply { mkdirs() }, "archive.db").absolutePath,
        null,
        DB_VERSION,
    ) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
        runCatching { db.rawQuery("PRAGMA synchronous = NORMAL", null).close() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS chats (
                jid TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                kind TEXT NOT NULL,
                subtitle TEXT NOT NULL DEFAULT '',
                preview TEXT NOT NULL DEFAULT '',
                preview_sender TEXT,
                preview_delivery TEXT,
                timestamp INTEGER NOT NULL DEFAULT 0,
                unread INTEGER NOT NULL DEFAULT 0,
                mention_count INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                archived INTEGER NOT NULL DEFAULT 0,
                muted INTEGER NOT NULL DEFAULT 0,
                mute_until INTEGER NOT NULL DEFAULT 0,
                favorite INTEGER NOT NULL DEFAULT 0,
                locked INTEGER NOT NULL DEFAULT 0,
                blocked INTEGER NOT NULL DEFAULT 0,
                saved INTEGER NOT NULL DEFAULT 0,
                verified INTEGER NOT NULL DEFAULT 0,
                meta_ai INTEGER NOT NULL DEFAULT 0,
                own INTEGER NOT NULL DEFAULT 0,
                about TEXT,
                username TEXT,
                avatar_seed INTEGER NOT NULL DEFAULT 0,
                photo_b64 TEXT,
                disappearing_secs INTEGER NOT NULL DEFAULT 0,
                parent_jid TEXT,
                is_parent INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT '',
                saved_contact_name TEXT,
                device_contact_name TEXT,
                push_name TEXT,
                business_name TEXT,
                custom_display_name TEXT,
                phone_number TEXT,
                last_seen INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS messages (
                chat_jid TEXT NOT NULL,
                id TEXT NOT NULL,
                server_id INTEGER,
                sender TEXT,
                sender_jid TEXT,
                body TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL DEFAULT 0,
                from_me INTEGER NOT NULL DEFAULT 0,
                delivery TEXT,
                content_json TEXT NOT NULL,
                reactions_json TEXT NOT NULL DEFAULT '[]',
                my_reaction TEXT,
                quoted_id TEXT,
                quoted_sender TEXT,
                quoted_body TEXT,
                edited INTEGER NOT NULL DEFAULT 0,
                revoked INTEGER NOT NULL DEFAULT 0,
                forwarded INTEGER NOT NULL DEFAULT 0,
                forwarding_score INTEGER NOT NULL DEFAULT 0,
                starred INTEGER NOT NULL DEFAULT 0,
                pinned INTEGER NOT NULL DEFAULT 0,
                kept INTEGER NOT NULL DEFAULT 0,
                view_once INTEGER NOT NULL DEFAULT 0,
                expires_at INTEGER NOT NULL DEFAULT 0,
                views_count INTEGER,
                comment_parent_id TEXT,
                thumbnail_b64 TEXT,
                media_ref_json TEXT,
                media_sha256 TEXT,
                download_state TEXT NOT NULL DEFAULT 'NONE',
                PRIMARY KEY (chat_jid, id)
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_chat_ts ON messages(chat_jid, timestamp)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS labels (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                color_index INTEGER NOT NULL DEFAULT 0,
                list_type INTEGER
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS chat_labels (
                chat_jid TEXT NOT NULL,
                label_id TEXT NOT NULL,
                PRIMARY KEY (chat_jid, label_id)
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS quick_replies (
                id TEXT PRIMARY KEY,
                shortcut TEXT NOT NULL,
                message TEXT NOT NULL,
                keywords_json TEXT NOT NULL DEFAULT '[]',
                count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS calls (
                id TEXT PRIMARY KEY,
                chat_jid TEXT NOT NULL,
                display_name TEXT NOT NULL,
                video INTEGER NOT NULL DEFAULT 0,
                outgoing INTEGER NOT NULL DEFAULT 0,
                missed INTEGER NOT NULL DEFAULT 0,
                duration_secs INTEGER NOT NULL DEFAULT 0,
                started_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS statuses (
                id TEXT PRIMARY KEY,
                author_jid TEXT NOT NULL,
                author_name TEXT NOT NULL,
                body TEXT NOT NULL DEFAULT '',
                timestamp INTEGER NOT NULL DEFAULT 0,
                from_me INTEGER NOT NULL DEFAULT 0,
                is_video INTEGER NOT NULL DEFAULT 0,
                is_photo INTEGER NOT NULL DEFAULT 0,
                thumbnail_b64 TEXT,
                local_path TEXT,
                mime_type TEXT,
                duration_ms INTEGER NOT NULL DEFAULT 0,
                background_argb INTEGER,
                font_style INTEGER NOT NULL DEFAULT 0,
                seen INTEGER NOT NULL DEFAULT 0,
                muted INTEGER NOT NULL DEFAULT 0,
                source_kind TEXT NOT NULL DEFAULT 'CONNECTED_WHATSAPP',
                media_ref_json TEXT,
                media_sha256 TEXT,
                download_state TEXT NOT NULL DEFAULT 'NONE'
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN photo_b64 TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN thumbnail_b64 TEXT") }
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS calls (
                    id TEXT PRIMARY KEY,
                    chat_jid TEXT NOT NULL,
                    display_name TEXT NOT NULL,
                    video INTEGER NOT NULL DEFAULT 0,
                    outgoing INTEGER NOT NULL DEFAULT 0,
                    missed INTEGER NOT NULL DEFAULT 0,
                    duration_secs INTEGER NOT NULL DEFAULT 0,
                    started_at INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
        }
        if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN saved_contact_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN push_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN business_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN custom_display_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN phone_number TEXT") }
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN last_seen INTEGER") }
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS statuses (
                    id TEXT PRIMARY KEY,
                    author_jid TEXT NOT NULL,
                    author_name TEXT NOT NULL,
                    body TEXT NOT NULL DEFAULT '',
                    timestamp INTEGER NOT NULL DEFAULT 0,
                    from_me INTEGER NOT NULL DEFAULT 0,
                    is_video INTEGER NOT NULL DEFAULT 0,
                    is_photo INTEGER NOT NULL DEFAULT 0,
                    thumbnail_b64 TEXT,
                    local_path TEXT,
                    mime_type TEXT,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    background_argb INTEGER,
                    font_style INTEGER NOT NULL DEFAULT 0,
                    seen INTEGER NOT NULL DEFAULT 0,
                    muted INTEGER NOT NULL DEFAULT 0,
                    source_kind TEXT NOT NULL DEFAULT 'CONNECTED_WHATSAPP'
                )
                """.trimIndent(),
            )
        }
        if (oldVersion < 4) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN device_contact_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
        }
    }

    fun runInTransaction(block: () -> Unit) {
        val db = writableDatabase
        db.beginTransactionNonExclusive()
        try {
            block()
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertChat(c: Chat) {
        val cv = ContentValues().apply {
            put("jid", c.jid)
            put("title", c.title)
            put("kind", c.kind.name)
            put("subtitle", c.subtitle)
            put("preview", c.preview)
            put("preview_sender", c.previewSender)
            put("preview_delivery", c.previewDelivery?.name)
            put("timestamp", c.timestamp)
            put("unread", c.unreadCount)
            put("mention_count", c.mentionCount)
            put("pinned", if (c.pinned) 1 else 0)
            put("archived", if (c.archived) 1 else 0)
            put("muted", if (c.muted) 1 else 0)
            put("mute_until", c.muteUntil)
            put("favorite", if (c.favorite) 1 else 0)
            put("locked", if (c.locked) 1 else 0)
            put("blocked", if (c.blocked) 1 else 0)
            put("saved", if (c.saved) 1 else 0)
            put("verified", if (c.verified) 1 else 0)
            put("meta_ai", if (c.metaAi) 1 else 0)
            put("own", if (c.own) 1 else 0)
            put("about", c.about)
            put("username", c.username)
            put("avatar_seed", c.avatarSeed)
            put("photo_b64", c.photoB64)
            put("disappearing_secs", c.disappearingSecs)
            put("parent_jid", c.parentJid)
            put("is_parent", if (c.isParent) 1 else 0)
            put("draft", c.draft)
            put("saved_contact_name", c.savedContactName)
            put("device_contact_name", c.deviceContactName)
            put("push_name", c.pushName)
            put("business_name", c.businessName)
            put("custom_display_name", c.customDisplayName)
            put("phone_number", c.phoneNumber)
            put("last_seen", c.lastSeen)
        }
        writableDatabase.insertWithOnConflict("chats", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadChats(): List<Chat> {
        val labelMap = mutableMapOf<String, MutableSet<String>>()
        readableDatabase.rawQuery("SELECT chat_jid, label_id FROM chat_labels", null).use { cur ->
            while (cur.moveToNext()) {
                labelMap.getOrPut(cur.getString(0)) { mutableSetOf() }.add(cur.getString(1))
            }
        }
        val out = mutableListOf<Chat>()
        readableDatabase.rawQuery("SELECT * FROM chats ORDER BY pinned DESC, timestamp DESC", null).use { cur ->
            val photoCol = cur.getColumnIndex("photo_b64")
            val savedNameCol = cur.getColumnIndex("saved_contact_name")
            val deviceNameCol = cur.getColumnIndex("device_contact_name")
            val pushNameCol = cur.getColumnIndex("push_name")
            val bizNameCol = cur.getColumnIndex("business_name")
            val customNameCol = cur.getColumnIndex("custom_display_name")
            val phoneCol = cur.getColumnIndex("phone_number")
            val lastSeenCol = cur.getColumnIndex("last_seen")
            while (cur.moveToNext()) {
                val jid = cur.getString(cur.getColumnIndexOrThrow("jid"))
                out += Chat(
                    jid = jid,
                    title = cur.getString(cur.getColumnIndexOrThrow("title")),
                    kind = runCatching { ChatKind.valueOf(cur.getString(cur.getColumnIndexOrThrow("kind"))) }.getOrDefault(ChatKind.DM),
                    subtitle = cur.getString(cur.getColumnIndexOrThrow("subtitle")),
                    preview = cur.getString(cur.getColumnIndexOrThrow("preview")),
                    previewSender = cur.getString(cur.getColumnIndexOrThrow("preview_sender")),
                    previewDelivery = cur.getString(cur.getColumnIndexOrThrow("preview_delivery"))?.let { runCatching { DeliveryState.valueOf(it) }.getOrNull() },
                    timestamp = cur.getLong(cur.getColumnIndexOrThrow("timestamp")),
                    unreadCount = cur.getInt(cur.getColumnIndexOrThrow("unread")),
                    mentionCount = cur.getInt(cur.getColumnIndexOrThrow("mention_count")),
                    pinned = cur.getInt(cur.getColumnIndexOrThrow("pinned")) != 0,
                    archived = cur.getInt(cur.getColumnIndexOrThrow("archived")) != 0,
                    muted = cur.getInt(cur.getColumnIndexOrThrow("muted")) != 0,
                    muteUntil = cur.getLong(cur.getColumnIndexOrThrow("mute_until")),
                    favorite = cur.getInt(cur.getColumnIndexOrThrow("favorite")) != 0,
                    locked = cur.getInt(cur.getColumnIndexOrThrow("locked")) != 0,
                    blocked = cur.getInt(cur.getColumnIndexOrThrow("blocked")) != 0,
                    saved = cur.getInt(cur.getColumnIndexOrThrow("saved")) != 0,
                    verified = cur.getInt(cur.getColumnIndexOrThrow("verified")) != 0,
                    metaAi = cur.getInt(cur.getColumnIndexOrThrow("meta_ai")) != 0,
                    own = cur.getInt(cur.getColumnIndexOrThrow("own")) != 0,
                    about = cur.getString(cur.getColumnIndexOrThrow("about")),
                    username = cur.getString(cur.getColumnIndexOrThrow("username")),
                    avatarSeed = cur.getInt(cur.getColumnIndexOrThrow("avatar_seed")),
                    photoB64 = if (photoCol >= 0 && !cur.isNull(photoCol)) cur.getString(photoCol) else null,
                    disappearingSecs = cur.getInt(cur.getColumnIndexOrThrow("disappearing_secs")),
                    parentJid = cur.getString(cur.getColumnIndexOrThrow("parent_jid")),
                    isParent = cur.getInt(cur.getColumnIndexOrThrow("is_parent")) != 0,
                    labelIds = labelMap[jid]?.toSet() ?: emptySet(),
                    draft = cur.getString(cur.getColumnIndexOrThrow("draft")),
                    savedContactName = if (savedNameCol >= 0 && !cur.isNull(savedNameCol)) cur.getString(savedNameCol) else null,
                    deviceContactName = if (deviceNameCol >= 0 && !cur.isNull(deviceNameCol)) cur.getString(deviceNameCol) else null,
                    pushName = if (pushNameCol >= 0 && !cur.isNull(pushNameCol)) cur.getString(pushNameCol) else null,
                    businessName = if (bizNameCol >= 0 && !cur.isNull(bizNameCol)) cur.getString(bizNameCol) else null,
                    customDisplayName = if (customNameCol >= 0 && !cur.isNull(customNameCol)) cur.getString(customNameCol) else null,
                    phoneNumber = if (phoneCol >= 0 && !cur.isNull(phoneCol)) cur.getString(phoneCol) else null,
                    lastSeen = if (lastSeenCol >= 0 && !cur.isNull(lastSeenCol)) cur.getLong(lastSeenCol) else null,
                )
            }
        }
        return out
    }

    fun deleteChat(jid: String) {
        writableDatabase.delete("messages", "chat_jid = ?", arrayOf(jid))
        writableDatabase.delete("chats", "jid = ?", arrayOf(jid))
        writableDatabase.delete("chat_labels", "chat_jid = ?", arrayOf(jid))
    }

    fun clearChat(jid: String, keepStarred: Boolean) {
        if (keepStarred) {
            writableDatabase.delete("messages", "chat_jid = ? AND starred = 0", arrayOf(jid))
        } else {
            writableDatabase.delete("messages", "chat_jid = ?", arrayOf(jid))
        if (oldVersion < 4) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN device_contact_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
        }
    }

    fun saveDraft(jid: String, draft: String) {
        val cv = ContentValues().apply { put("draft", draft) }
        writableDatabase.update("chats", cv, "jid = ?", arrayOf(jid))
    }

    fun upsertMessage(m: Message) {
        val reactionsJson = JSONArray().apply {
            m.reactions.forEach { put(JSONObject().put("e", it.emoji).put("c", it.count)) }
        }.toString()
        val cv = ContentValues().apply {
            put("chat_jid", m.chatJid)
            put("id", m.id)
            put("server_id", m.serverId)
            put("sender", m.sender)
            put("sender_jid", m.senderJid)
            put("body", m.body)
            put("timestamp", m.timestamp)
            put("from_me", if (m.fromMe) 1 else 0)
            put("delivery", m.delivery?.name)
            put("content_json", serializeContent(m.content))
            put("reactions_json", reactionsJson)
            put("my_reaction", m.myReaction)
            put("quoted_id", m.quotedId)
            put("quoted_sender", m.quotedSender)
            put("quoted_body", m.quotedBody)
            put("edited", if (m.edited) 1 else 0)
            put("revoked", if (m.revoked) 1 else 0)
            put("forwarded", if (m.forwarded) 1 else 0)
            put("forwarding_score", m.forwardingScore)
            put("starred", if (m.starred) 1 else 0)
            put("pinned", if (m.pinned) 1 else 0)
            put("kept", if (m.kept) 1 else 0)
            put("view_once", if (m.viewOnce) 1 else 0)
            put("expires_at", m.expiresAt)
            put("views_count", m.viewsCount)
            put("comment_parent_id", m.commentParentId)
            put("thumbnail_b64", m.thumbnailB64)
            put("media_ref_json", m.mediaRefJson)
            val mc = m.content as? MessageContent.Media
            put("media_sha256", mc?.mediaSha256)
            put("download_state", (mc?.downloadState ?: MediaDownloadState.NONE).name)
        }
        writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadAllMessages(): Map<String, List<Message>> {
        val map = mutableMapOf<String, MutableList<Message>>()
        readableDatabase.rawQuery("SELECT * FROM messages ORDER BY timestamp ASC", null).use { cur ->
            val thumbCol = cur.getColumnIndex("thumbnail_b64")
            val refCol = cur.getColumnIndex("media_ref_json")
            val shaCol = cur.getColumnIndex("media_sha256")
            val dlCol = cur.getColumnIndex("download_state")
            while (cur.moveToNext()) {
                val chatJid = cur.getString(cur.getColumnIndexOrThrow("chat_jid"))
                val reactions = runCatching {
                    val arr = JSONArray(cur.getString(cur.getColumnIndexOrThrow("reactions_json")))
                    (0 until arr.length()).map {
                        val o = arr.getJSONObject(it)
                        ReactionCount(o.getString("e"), o.getInt("c"))
                    }
                }.getOrDefault(emptyList())
                val m = Message(
                    id = cur.getString(cur.getColumnIndexOrThrow("id")),
                    chatJid = chatJid,
                    serverId = cur.getColumnIndexOrThrow("server_id").let { if (cur.isNull(it)) null else cur.getLong(it) },
                    sender = cur.getString(cur.getColumnIndexOrThrow("sender")),
                    senderJid = cur.getString(cur.getColumnIndexOrThrow("sender_jid")),
                    body = cur.getString(cur.getColumnIndexOrThrow("body")),
                    timestamp = cur.getLong(cur.getColumnIndexOrThrow("timestamp")),
                    fromMe = cur.getInt(cur.getColumnIndexOrThrow("from_me")) != 0,
                    delivery = cur.getString(cur.getColumnIndexOrThrow("delivery"))?.let { runCatching { DeliveryState.valueOf(it) }.getOrNull() },
                    content = deserializeContent(cur.getString(cur.getColumnIndexOrThrow("content_json"))),
                    reactions = reactions,
                    myReaction = cur.getString(cur.getColumnIndexOrThrow("my_reaction")),
                    quotedId = cur.getString(cur.getColumnIndexOrThrow("quoted_id")),
                    quotedSender = cur.getString(cur.getColumnIndexOrThrow("quoted_sender")),
                    quotedBody = cur.getString(cur.getColumnIndexOrThrow("quoted_body")),
                    edited = cur.getInt(cur.getColumnIndexOrThrow("edited")) != 0,
                    revoked = cur.getInt(cur.getColumnIndexOrThrow("revoked")) != 0,
                    forwarded = cur.getInt(cur.getColumnIndexOrThrow("forwarded")) != 0,
                    forwardingScore = cur.getInt(cur.getColumnIndexOrThrow("forwarding_score")),
                    starred = cur.getInt(cur.getColumnIndexOrThrow("starred")) != 0,
                    pinned = cur.getInt(cur.getColumnIndexOrThrow("pinned")) != 0,
                    kept = cur.getInt(cur.getColumnIndexOrThrow("kept")) != 0,
                    viewOnce = cur.getInt(cur.getColumnIndexOrThrow("view_once")) != 0,
                    expiresAt = cur.getLong(cur.getColumnIndexOrThrow("expires_at")),
                    viewsCount = cur.getColumnIndexOrThrow("views_count").let { if (cur.isNull(it)) null else cur.getLong(it) },
                    thumbnailB64 = if (thumbCol >= 0 && !cur.isNull(thumbCol)) cur.getString(thumbCol) else null,
                    commentParentId = cur.getString(cur.getColumnIndexOrThrow("comment_parent_id")),
                    mediaRefJson = if (refCol >= 0 && !cur.isNull(refCol)) cur.getString(refCol) else null,
                ).let { parsed ->
                    val mc = parsed.content as? MessageContent.Media
                    if (mc != null) {
                        val sha = if (shaCol >= 0 && !cur.isNull(shaCol)) cur.getString(shaCol) else null
                        val dlRaw = if (dlCol >= 0 && !cur.isNull(dlCol)) cur.getString(dlCol) else "NONE"
                        val dlState = runCatching { MediaDownloadState.valueOf(dlRaw) }.getOrDefault(MediaDownloadState.NONE)
                        parsed.copy(content = mc.copy(mediaSha256 = sha ?: mc.mediaSha256, downloadState = if (mc.downloadState != MediaDownloadState.NONE) mc.downloadState else dlState))
                    } else parsed
                }
                map.getOrPut(chatJid) { mutableListOf() }.add(m)
            }
        }
        return map
    }

    fun deleteMessage(chatJid: String, id: String) {
        writableDatabase.delete("messages", "chat_jid = ? AND id = ?", arrayOf(chatJid, id))
    }

    fun deleteExpired(nowSec: Long) {
        writableDatabase.delete("messages", "expires_at > 0 AND expires_at <= ? AND kept = 0", arrayOf(nowSec.toString()))
    }

    fun upsertCall(entry: CallLogEntry) {
        val cv = ContentValues().apply {
            put("id", entry.id)
            put("chat_jid", entry.chatJid)
            put("display_name", entry.displayName)
            put("video", if (entry.video) 1 else 0)
            put("outgoing", if (entry.outgoing) 1 else 0)
            put("missed", if (entry.missed) 1 else 0)
            put("duration_secs", entry.durationSecs)
            put("started_at", entry.startedAt)
        }
        writableDatabase.insertWithOnConflict("calls", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadCalls(): List<CallLogEntry> {
        val out = mutableListOf<CallLogEntry>()
        readableDatabase.rawQuery("SELECT * FROM calls ORDER BY started_at DESC", null).use { cur ->
            while (cur.moveToNext()) {
                out += CallLogEntry(
                    id = cur.getString(cur.getColumnIndexOrThrow("id")),
                    chatJid = cur.getString(cur.getColumnIndexOrThrow("chat_jid")),
                    displayName = cur.getString(cur.getColumnIndexOrThrow("display_name")),
                    video = cur.getInt(cur.getColumnIndexOrThrow("video")) != 0,
                    outgoing = cur.getInt(cur.getColumnIndexOrThrow("outgoing")) != 0,
                    missed = cur.getInt(cur.getColumnIndexOrThrow("missed")) != 0,
                    durationSecs = cur.getInt(cur.getColumnIndexOrThrow("duration_secs")),
                    startedAt = cur.getLong(cur.getColumnIndexOrThrow("started_at")),
                )
            }
        }
        return out
    }

    fun upsertLabel(label: ChatLabel) {
        val cv = ContentValues().apply {
            put("id", label.id)
            put("name", label.name)
            put("color_index", label.colorIndex)
            put("list_type", label.listType)
        }
        writableDatabase.insertWithOnConflict("labels", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteLabel(id: String) {
        writableDatabase.delete("labels", "id = ?", arrayOf(id))
        writableDatabase.delete("chat_labels", "label_id = ?", arrayOf(id))
    }

    fun loadLabels(): List<ChatLabel> {
        val out = mutableListOf<ChatLabel>()
        readableDatabase.rawQuery("SELECT id, name, color_index, list_type FROM labels", null).use { cur ->
            while (cur.moveToNext()) {
                out += ChatLabel(
                    id = cur.getString(0),
                    name = cur.getString(1),
                    colorIndex = cur.getInt(2),
                    listType = if (cur.isNull(3)) null else cur.getInt(3),
                )
            }
        }
        return out
    }

    fun setChatLabel(chatJid: String, labelId: String, labeled: Boolean) {
        if (labeled) {
            val cv = ContentValues().apply {
                put("chat_jid", chatJid)
                put("label_id", labelId)
            }
            writableDatabase.insertWithOnConflict("chat_labels", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            writableDatabase.delete("chat_labels", "chat_jid = ? AND label_id = ?", arrayOf(chatJid, labelId))
        if (oldVersion < 4) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN device_contact_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
        }
    }

    fun replaceLabelsAndMappings(labels: List<ChatLabel>, chatLabels: List<Pair<String, String>>) {
        writableDatabase.delete("labels", null, null)
        writableDatabase.delete("chat_labels", null, null)
        labels.forEach { upsertLabel(it) }
        chatLabels.forEach { (jid, lid) -> setChatLabel(jid, lid, true) }
    }

    fun upsertQuickReply(qr: QuickReply) {
        val cv = ContentValues().apply {
            put("id", qr.id)
            put("shortcut", qr.shortcut)
            put("message", qr.message)
            put("keywords_json", JSONArray(qr.keywords).toString())
            put("count", qr.count)
        }
        writableDatabase.insertWithOnConflict("quick_replies", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteQuickReply(id: String) {
        writableDatabase.delete("quick_replies", "id = ?", arrayOf(id))
    }

    fun upsertStatus(s: StatusPost) {
        val cv = ContentValues().apply {
            put("id", s.id)
            put("author_jid", s.authorJid)
            put("author_name", s.authorName)
            put("body", s.body)
            put("timestamp", s.timestamp)
            put("from_me", if (s.fromMe) 1 else 0)
            put("is_video", if (s.isVideo) 1 else 0)
            put("is_photo", if (s.isPhoto) 1 else 0)
            put("thumbnail_b64", s.thumbnailB64)
            put("local_path", s.localPath)
            put("mime_type", s.mimeType)
            put("duration_ms", s.durationMs)
            put("background_argb", s.backgroundArgb)
            put("font_style", s.fontStyle)
            put("seen", if (s.seen) 1 else 0)
            put("muted", if (s.muted) 1 else 0)
            put("source_kind", s.sourceKind.name)
            put("media_ref_json", s.mediaRefJson)
            put("media_sha256", s.mediaSha256)
            put("download_state", s.mediaState.name)
        }
        writableDatabase.insertWithOnConflict("statuses", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteStatus(id: String) {
        writableDatabase.delete("statuses", "id = ?", arrayOf(id))
    }

    fun markStatusSeen(id: String) {
        val cv = ContentValues().apply { put("seen", 1) }
        writableDatabase.update("statuses", cv, "id = ?", arrayOf(id))
    }

    fun updateStatusLocalPath(id: String, localPath: String, mimeType: String? = null) {
        val cv = ContentValues().apply {
            put("local_path", localPath)
            if (mimeType != null) put("mime_type", mimeType)
        }
        writableDatabase.update("statuses", cv, "id = ?", arrayOf(id))
    }

    fun loadStatuses(): List<StatusPost> {
        val out = mutableListOf<StatusPost>()
        readableDatabase.rawQuery("SELECT * FROM statuses ORDER BY timestamp DESC", null).use { cur ->
            val srcCol = cur.getColumnIndex("source_kind")
            val mimeCol = cur.getColumnIndex("mime_type")
            val durCol = cur.getColumnIndex("duration_ms")
            val refCol = cur.getColumnIndex("media_ref_json")
            val shaCol = cur.getColumnIndex("media_sha256")
            val dlCol = cur.getColumnIndex("download_state")
            while (cur.moveToNext()) {
                out += StatusPost(
                    id = cur.getString(cur.getColumnIndexOrThrow("id")),
                    authorJid = cur.getString(cur.getColumnIndexOrThrow("author_jid")),
                    authorName = cur.getString(cur.getColumnIndexOrThrow("author_name")),
                    body = cur.getString(cur.getColumnIndexOrThrow("body")),
                    timestamp = cur.getLong(cur.getColumnIndexOrThrow("timestamp")),
                    fromMe = cur.getInt(cur.getColumnIndexOrThrow("from_me")) != 0,
                    isVideo = cur.getInt(cur.getColumnIndexOrThrow("is_video")) != 0,
                    isPhoto = cur.getInt(cur.getColumnIndexOrThrow("is_photo")) != 0,
                    thumbnailB64 = cur.getColumnIndexOrThrow("thumbnail_b64").let { if (cur.isNull(it)) null else cur.getString(it) },
                    localPath = cur.getColumnIndexOrThrow("local_path").let { if (cur.isNull(it)) null else cur.getString(it) },
                    mimeType = if (mimeCol >= 0 && !cur.isNull(mimeCol)) cur.getString(mimeCol) else null,
                    durationMs = if (durCol >= 0 && !cur.isNull(durCol)) cur.getLong(durCol) else 0L,
                    backgroundArgb = cur.getColumnIndexOrThrow("background_argb").let { if (cur.isNull(it)) null else cur.getLong(it) },
                    fontStyle = cur.getInt(cur.getColumnIndexOrThrow("font_style")),
                    seen = cur.getInt(cur.getColumnIndexOrThrow("seen")) != 0,
                    muted = cur.getInt(cur.getColumnIndexOrThrow("muted")) != 0,
                    sourceKind = if (srcCol >= 0 && !cur.isNull(srcCol)) {
                        runCatching { StatusSourceKind.valueOf(cur.getString(srcCol)) }.getOrDefault(StatusSourceKind.CONNECTED_WHATSAPP)
                    } else StatusSourceKind.CONNECTED_WHATSAPP,
                    mediaRefJson = if (refCol >= 0 && !cur.isNull(refCol)) cur.getString(refCol) else null,
                    mediaSha256 = if (shaCol >= 0 && !cur.isNull(shaCol)) cur.getString(shaCol) else null,
                    mediaState = if (dlCol >= 0 && !cur.isNull(dlCol)) {
                        runCatching { MediaDownloadState.valueOf(cur.getString(dlCol)) }.getOrDefault(MediaDownloadState.NONE)
                    } else MediaDownloadState.NONE,
                )
            }
        }
        return out
    }

    fun loadQuickReplies(): List<QuickReply> {
        val out = mutableListOf<QuickReply>()
        readableDatabase.rawQuery("SELECT id, shortcut, message, keywords_json, count FROM quick_replies", null).use { cur ->
            while (cur.moveToNext()) {
                val kw = runCatching {
                    val arr = JSONArray(cur.getString(3))
                    (0 until arr.length()).map { arr.getString(it) }
                }.getOrDefault(emptyList())
                out += QuickReply(
                    id = cur.getString(0),
                    shortcut = cur.getString(1),
                    message = cur.getString(2),
                    keywords = kw,
                    count = cur.getInt(4),
                )
            }
        }
        return out
    }

    private fun serializeContent(c: MessageContent): String = when (c) {
        is MessageContent.Text -> JSONObject().put("t", "Text").toString()
        is MessageContent.Poll -> JSONObject()
            .put("t", "Poll")
            .put("q", c.question)
            .put("m", c.multiple)
            .put("cor", c.correct ?: JSONObject.NULL)
            .put("mv", JSONArray(c.myVotes))
            .put("opts", JSONArray().apply {
                c.options.forEach { put(JSONObject().put("l", it.label).put("v", it.votes)) }
            })
            .toString()
        is MessageContent.Event -> JSONObject()
            .put("t", "Event")
            .put("n", c.name)
            .put("d", c.description)
            .put("st", c.startTime)
            .put("et", c.endTime)
            .put("loc", c.location)
            .put("jl", c.joinLink)
            .put("sc", c.scheduledCall)
            .put("eg", c.extraGuests)
            .put("can", c.canceled)
            .put("rsvp", c.myRsvp?.name ?: JSONObject.NULL)
            .put("g", c.going)
            .put("mb", c.maybe)
            .put("ng", c.notGoing)
            .toString()
        is MessageContent.Location -> JSONObject()
            .put("t", "Location")
            .put("n", c.name)
            .put("lat", c.latitude)
            .put("lng", c.longitude)
            .toString()
        is MessageContent.Order -> JSONObject()
            .put("t", "Order")
            .put("oid", c.orderId)
            .put("tok", c.token)
            .put("cnt", c.itemCount)
            .put("tot", c.totalAmount1000)
            .put("cur", c.currency)
            .put("st", c.status)
            .toString()
        is MessageContent.Product -> JSONObject()
            .put("t", "Product")
            .put("ti", c.title)
            .put("d", c.description)
            .put("p", c.priceAmount1000 ?: JSONObject.NULL)
            .put("cur", c.currency)
            .put("rid", c.retailerId)
            .put("url", c.url)
            .put("ct", c.catalogTitle)
            .put("ft", c.footer)
            .put("th", c.thumbnailB64 ?: JSONObject.NULL)
            .toString()
        is MessageContent.Contact -> JSONObject()
            .put("t", "Contact")
            .put("n", c.name)
            .put("p", c.phone)
            .toString()
        is MessageContent.Carousel -> JSONObject()
            .put("t", "Carousel")
            .put("b", c.body)
            .put("cards", JSONArray().apply {
                c.cards.forEach { card ->
                    put(
                        JSONObject()
                            .put("ti", card.title)
                            .put("b", card.body)
                            .put("img", card.imageLabel ?: JSONObject.NULL)
                            .put("th", card.thumbnailB64 ?: JSONObject.NULL)
                            .put("btns", JSONArray(card.buttons)),
                    )
                }
            })
            .toString()
        is MessageContent.Buttons -> JSONObject()
            .put("t", "Buttons")
            .put("ft", c.footer)
            .put("fl", c.flavor)
            .put("btns", JSONArray().apply {
                c.buttons.forEach { b ->
                    put(
                        JSONObject()
                            .put("id", b.id)
                            .put("tx", b.text)
                            .put("idx", b.index)
                            .put(
                                "act",
                                b.action?.let { JSONObject().put("t", it.type).put("v", it.value) } ?: JSONObject.NULL,
                            ),
                    )
                }
            })
            .toString()
        is MessageContent.ListMsg -> JSONObject()
            .put("t", "ListMsg")
            .put("d", c.description)
            .put("bl", c.buttonLabel)
            .put("ft", c.footer)
            .put("secs", JSONArray().apply {
                c.sections.forEach { s ->
                    put(
                        JSONObject()
                            .put("ti", s.title)
                            .put("rows", JSONArray().apply {
                                s.rows.forEach { r ->
                                    put(JSONObject().put("id", r.id).put("ti", r.title).put("d", r.description))
                                }
                            }),
                    )
                }
            })
            .toString()
        is MessageContent.Media -> JSONObject()
            .put("t", "Media")
            .put("mk", c.mediaKind.name)
            .put("cap", c.caption)
            .put("sec", c.seconds)
            .put("sz", c.sizeBytes)
            .put("fn", c.fileName ?: JSONObject.NULL)
            .put("lp", c.localPath ?: JSONObject.NULL)
            .put("pg", c.pageCount ?: JSONObject.NULL)
            .put("w", c.width ?: JSONObject.NULL)
            .put("h", c.height ?: JSONObject.NULL)
            .put("gif", c.gifPlayback)
            .put("vn", c.videoNote)
            .put("sa", c.stickerAnimated)
            .put("sl", c.stickerLottie)
            .put("ds", c.downloadState.name)
            .put("sha", c.mediaSha256 ?: JSONObject.NULL)
            .toString()
        is MessageContent.Notice -> JSONObject().put("t", "Notice").put("nk", c.noticeKind.name).toString()
        is MessageContent.Other -> JSONObject().put("t", "Other").put("l", c.label).toString()
        is MessageContent.Unsupported -> JSONObject().put("t", "Unsupported").put("l", c.label).toString()
        is MessageContent.Unavailable -> JSONObject().put("t", "Unavailable").toString()
    }

    private fun deserializeContent(raw: String): MessageContent = runCatching {
        val o = JSONObject(raw)
        when (o.optString("t")) {
            "Poll" -> {
                val opts = o.optJSONArray("opts")?.let { a ->
                    (0 until a.length()).map { i ->
                        val item = a.getJSONObject(i)
                        PollOption(item.optString("l"), item.optInt("v"))
                    }
                }.orEmpty()
                val mv = o.optJSONArray("mv")?.let { a ->
                    (0 until a.length()).map { a.getInt(it) }
                }.orEmpty()
                MessageContent.Poll(
                    question = o.optString("q"),
                    options = opts,
                    multiple = o.optBoolean("m"),
                    myVotes = mv,
                    correct = if (o.isNull("cor")) null else o.optInt("cor"),
                )
            }
            "Event" -> MessageContent.Event(
                name = o.optString("n"),
                description = o.optString("d"),
                startTime = o.optLong("st"),
                endTime = o.optLong("et"),
                location = o.optString("loc"),
                joinLink = o.optString("jl"),
                scheduledCall = o.optBoolean("sc"),
                extraGuests = o.optBoolean("eg"),
                canceled = o.optBoolean("can"),
                myRsvp = if (o.isNull("rsvp")) null else runCatching { EventRsvp.valueOf(o.optString("rsvp")) }.getOrNull(),
                going = o.optInt("g"),
                maybe = o.optInt("mb"),
                notGoing = o.optInt("ng"),
            )
            "Location" -> MessageContent.Location(o.optString("n"), o.optDouble("lat"), o.optDouble("lng"))
            "Order" -> MessageContent.Order(
                orderId = o.optString("oid"),
                token = o.optString("tok"),
                itemCount = o.optInt("cnt"),
                totalAmount1000 = o.optLong("tot"),
                currency = o.optString("cur"),
                status = o.optString("st"),
            )
            "Product" -> MessageContent.Product(
                title = o.optString("ti"),
                description = o.optString("d"),
                priceAmount1000 = if (o.isNull("p")) null else o.optLong("p"),
                currency = o.optString("cur"),
                retailerId = o.optString("rid"),
                url = o.optString("url"),
                catalogTitle = o.optString("ct"),
                footer = o.optString("ft"),
                thumbnailB64 = if (o.isNull("th")) null else o.optString("th").ifBlank { null },
            )
            "Contact" -> MessageContent.Contact(o.optString("n"), o.optString("p"))
            "Carousel" -> {
                val cards = o.optJSONArray("cards")?.let { a ->
                    (0 until a.length()).map { i ->
                        val c = a.getJSONObject(i)
                        val btns = c.optJSONArray("btns")?.let { ba ->
                            (0 until ba.length()).map { ba.getString(it) }
                        }.orEmpty()
                        CarouselCard(
                            title = c.optString("ti"),
                            body = c.optString("b"),
                            imageLabel = if (c.isNull("img")) null else c.optString("img").ifBlank { null },
                            thumbnailB64 = if (c.isNull("th")) null else c.optString("th").ifBlank { null },
                            buttons = btns,
                        )
                    }
                }.orEmpty()
                MessageContent.Carousel(o.optString("b"), cards)
            }
            "Buttons" -> {
                val btns = o.optJSONArray("btns")?.let { a ->
                    (0 until a.length()).map { i ->
                        val b = a.getJSONObject(i)
                        val act = b.optJSONObject("act")?.let { ao ->
                            ButtonAction(ao.optString("t"), ao.optString("v"))
                        }
                        InteractiveButton(b.optString("id"), b.optString("tx"), b.optInt("idx"), act)
                    }
                }.orEmpty()
                MessageContent.Buttons(o.optString("ft"), o.optString("fl", "Buttons"), btns)
            }
            "ListMsg" -> {
                val secs = o.optJSONArray("secs")?.let { a ->
                    (0 until a.length()).map { i ->
                        val s = a.getJSONObject(i)
                        val rows = s.optJSONArray("rows")?.let { ra ->
                            (0 until ra.length()).map { j ->
                                val r = ra.getJSONObject(j)
                                ListMsgRow(r.optString("id"), r.optString("ti"), r.optString("d"))
                            }
                        }.orEmpty()
                        ListMsgSection(s.optString("ti"), rows)
                    }
                }.orEmpty()
                MessageContent.ListMsg(o.optString("d"), o.optString("bl", "Options"), o.optString("ft"), secs)
            }
            "Media" -> MessageContent.Media(
                mediaKind = runCatching { MediaKind.valueOf(o.optString("mk", "DOCUMENT")) }.getOrDefault(MediaKind.DOCUMENT),
                caption = o.optString("cap"),
                seconds = o.optInt("sec"),
                sizeBytes = o.optLong("sz"),
                fileName = if (o.isNull("fn")) null else o.optString("fn").ifBlank { null },
                localPath = if (o.isNull("lp")) null else o.optString("lp").ifBlank { null },
                pageCount = if (o.isNull("pg")) null else o.optInt("pg"),
                width = if (o.isNull("w")) null else o.optInt("w"),
                height = if (o.isNull("h")) null else o.optInt("h"),
                gifPlayback = o.optBoolean("gif"),
                videoNote = o.optBoolean("vn"),
                stickerAnimated = o.optBoolean("sa"),
                stickerLottie = o.optBoolean("sl"),
                downloadState = runCatching { MediaDownloadState.valueOf(o.optString("ds", "NONE")) }.getOrDefault(MediaDownloadState.NONE),
                mediaSha256 = if (o.isNull("sha")) null else o.optString("sha").ifBlank { null },
            )
            "Notice" -> MessageContent.Notice(runCatching { NoticeKind.valueOf(o.optString("nk", "ENCRYPTION")) }.getOrDefault(NoticeKind.ENCRYPTION))
            "Other" -> MessageContent.Other(o.optString("l"))
            "Unsupported" -> MessageContent.Unsupported(o.optString("l"))
            "Unavailable" -> MessageContent.Unavailable
            else -> MessageContent.Text
        if (oldVersion < 4) {
            runCatching { db.execSQL("ALTER TABLE chats ADD COLUMN device_contact_name TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE messages ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_ref_json TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN media_sha256 TEXT") }
            runCatching { db.execSQL("ALTER TABLE statuses ADD COLUMN download_state TEXT NOT NULL DEFAULT 'NONE'") }
        }
    }.getOrDefault(MessageContent.Text)

    companion object {
        private const val DB_VERSION = 4
    }
}
