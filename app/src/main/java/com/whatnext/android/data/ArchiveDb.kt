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
                disappearing_secs INTEGER NOT NULL DEFAULT 0,
                parent_jid TEXT,
                is_parent INTEGER NOT NULL DEFAULT 0,
                draft TEXT NOT NULL DEFAULT ''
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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Schema v1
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
            put("disappearing_secs", c.disappearingSecs)
            put("parent_jid", c.parentJid)
            put("is_parent", if (c.isParent) 1 else 0)
            put("draft", c.draft)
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
                    disappearingSecs = cur.getInt(cur.getColumnIndexOrThrow("disappearing_secs")),
                    parentJid = cur.getString(cur.getColumnIndexOrThrow("parent_jid")),
                    isParent = cur.getInt(cur.getColumnIndexOrThrow("is_parent")) != 0,
                    labelIds = labelMap[jid]?.toSet() ?: emptySet(),
                    draft = cur.getString(cur.getColumnIndexOrThrow("draft")),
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
        }
        writableDatabase.insertWithOnConflict("messages", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadAllMessages(): Map<String, List<Message>> {
        val map = mutableMapOf<String, MutableList<Message>>()
        readableDatabase.rawQuery("SELECT * FROM messages ORDER BY timestamp ASC", null).use { cur ->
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
                    commentParentId = cur.getString(cur.getColumnIndexOrThrow("comment_parent_id")),
                )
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

    private fun serializeContent(c: MessageContent): String = when (c) {
        is MessageContent.Text -> JSONObject().put("t", "Text").toString()
        is MessageContent.Location -> JSONObject().put("t", "Location").put("n", c.name).put("lat", c.latitude).put("lng", c.longitude).toString()
        is MessageContent.Contact -> JSONObject().put("t", "Contact").put("n", c.name).put("p", c.phone).toString()
        is MessageContent.Media -> JSONObject().put("t", "Media").put("mk", c.mediaKind.name).put("cap", c.caption).put("sec", c.seconds).put("sz", c.sizeBytes).put("fn", c.fileName).put("lp", c.localPath).toString()
        is MessageContent.Notice -> JSONObject().put("t", "Notice").put("nk", c.noticeKind.name).toString()
        is MessageContent.Other -> JSONObject().put("t", "Other").put("l", c.label).toString()
        is MessageContent.Unsupported -> JSONObject().put("t", "Unsupported").put("l", c.label).toString()
        is MessageContent.Unavailable -> JSONObject().put("t", "Unavailable").toString()
        else -> JSONObject().put("t", "Text").toString()
    }

    private fun deserializeContent(raw: String): MessageContent = runCatching {
        val o = JSONObject(raw)
        when (o.optString("t")) {
            "Location" -> MessageContent.Location(o.optString("n"), o.optDouble("lat"), o.optDouble("lng"))
            "Contact" -> MessageContent.Contact(o.optString("n"), o.optString("p"))
            "Media" -> MessageContent.Media(
                mediaKind = runCatching { MediaKind.valueOf(o.optString("mk", "DOCUMENT")) }.getOrDefault(MediaKind.DOCUMENT),
                caption = o.optString("cap"),
                seconds = o.optInt("sec"),
                sizeBytes = o.optLong("sz"),
                fileName = o.optString("fn").ifBlank { null },
                localPath = o.optString("lp").ifBlank { null },
            )
            "Notice" -> MessageContent.Notice(runCatching { NoticeKind.valueOf(o.optString("nk", "ENCRYPTION")) }.getOrDefault(NoticeKind.ENCRYPTION))
            "Other" -> MessageContent.Other(o.optString("l"))
            "Unsupported" -> MessageContent.Unsupported(o.optString("l"))
            "Unavailable" -> MessageContent.Unavailable
            else -> MessageContent.Text
        }
    }.getOrDefault(MessageContent.Text)

    companion object {
        private const val DB_VERSION = 1
    }
}
