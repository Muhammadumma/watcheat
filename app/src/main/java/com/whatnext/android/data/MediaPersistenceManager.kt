package com.whatnext.android.data

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Durable, deduplicated local media persistence manager.
 *
 * Ensures accessible photos, videos, voice notes, audio, documents, stickers,
 * outgoing attachments, and status media are saved atomically inside durable
 * app-private storage (`filesDir/plife_media/...`) rather than ephemeral caches
 * that Android or Rust cache eviction may wipe.
 */
object MediaPersistenceManager {
    enum class Category(val dirName: String) {
        PHOTOS("photos"),
        VIDEOS("videos"),
        VOICE("voice"),
        AUDIO("audio"),
        DOCUMENTS("docs"),
        STICKERS("stickers"),
        STATUSES("statuses"),
        OUTGOING("outgoing"),
    }

    data class PersistedMedia(
        val file: File,
        val sha256: String,
        val deduplicated: Boolean,
    )

    private const val ROOT_DIR = "plife_media"
    private const val HASH_INDEX_FILE = "hash_index.json"
    private val indexLock = Any()

    fun rootDir(context: Context): File = File(context.filesDir, ROOT_DIR).apply { mkdirs() }

    fun categoryDir(context: Context, category: Category): File =
        File(rootDir(context), category.dirName).apply { mkdirs() }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format("%02x", b))
        return sb.toString()
    }

    fun sha256File(file: File): String? = runCatching {
        if (!file.exists() || file.length() <= 0L) return null
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        val digest = md.digest()
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) sb.append(String.format("%02x", b))
        sb.toString()
    }.getOrNull()

    fun stableFileName(chatJid: String, messageId: String, ext: String): String {
        val cleanJid = chatJid.replace(Regex("[^A-Za-z0-9_-]"), "_").take(28).ifBlank { "chat" }
        val cleanId = messageId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "msg" }
        val cleanExt = ext.trimStart('.').lowercase().ifBlank { "bin" }
        return "${cleanJid}_${cleanId}.$cleanExt"
    }

    /** Returns an existing non-empty local copy for [chatJid]/[messageId], checking both exact path and durable dirs. */
    fun findCachedMedia(context: Context, chatJid: String, messageId: String): File? {
        val cleanJid = chatJid.replace(Regex("[^A-Za-z0-9_-]"), "_").take(28).ifBlank { "chat" }
        val cleanId = messageId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(64).ifBlank { "msg" }
        val prefix = "${cleanJid}_${cleanId}."
        for (cat in Category.entries) {
            val dir = File(rootDir(context), cat.dirName)
            if (!dir.exists()) continue
            val match = dir.listFiles()?.firstOrNull { it.isFile && it.length() > 0L && it.name.startsWith(prefix) }
            if (match != null) return match
        }
        return null
    }

    /** Verifies a stored path still points to a non-empty file on disk. */
    fun verifyPath(path: String?): String? {
        if (path.isNullOrBlank()) return null
        val f = File(path)
        return if (f.exists() && f.isFile && f.length() > 0L) f.absolutePath else null
    }

    /**
     * Atomically persists [bytes] under durable app storage with SHA-256 deduplication.
     * Reuses an existing file if identical bytes were already stored.
     */
    fun saveBytesPersistently(
        context: Context,
        category: Category,
        chatJid: String,
        messageId: String,
        ext: String,
        bytes: ByteArray,
    ): PersistedMedia? {
        if (bytes.isEmpty()) return null
        val root = rootDir(context)
        val sha = sha256Hex(bytes)
        synchronized(indexLock) {
            val idx = loadIndex(root)
            val existingByHash = idx.optString(sha).takeIf { it.isNotBlank() }?.let { File(it) }
            if (existingByHash != null && existingByHash.exists() && existingByHash.length() == bytes.size.toLong()) {
                return PersistedMedia(existingByHash, sha, deduplicated = true)
            }
            val dir = categoryDir(context, category)
            val target = File(dir, stableFileName(chatJid, messageId, ext))
            val tmp = File(dir, "${target.name}.tmp")
            return runCatching {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(target)) {
                    target.writeBytes(bytes)
                    tmp.delete()
                }
                idx.put(sha, target.absolutePath)
                saveIndex(root, idx)
                PersistedMedia(target, sha, deduplicated = false)
            }.onFailure {
                runCatching { tmp.delete() }
            }.getOrNull()
        }
    }

    /**
     * Copies a file produced in an ephemeral backend cache (e.g. Rust `video-cache/` or `downloads/`)
     * into durable `plife_media` storage so cache eviction never deletes persisted media.
     */
    fun adoptExistingFile(
        context: Context,
        category: Category,
        chatJid: String,
        messageId: String,
        sourcePath: String,
    ): PersistedMedia? {
        val src = File(sourcePath)
        if (!src.exists() || !src.isFile || src.length() <= 0L) return null
        val root = rootDir(context)
        // Already inside durable storage?
        if (src.absolutePath.startsWith(root.absolutePath)) {
            val sha = sha256File(src) ?: ""
            return PersistedMedia(src, sha, deduplicated = true)
        }
        val sha = sha256File(src) ?: return null
        synchronized(indexLock) {
            val idx = loadIndex(root)
            val existingByHash = idx.optString(sha).takeIf { it.isNotBlank() }?.let { File(it) }
            if (existingByHash != null && existingByHash.exists() && existingByHash.length() == src.length()) {
                return PersistedMedia(existingByHash, sha, deduplicated = true)
            }
            val ext = src.extension.ifBlank { if (category == Category.VIDEOS) "mp4" else "bin" }
            val dir = categoryDir(context, category)
            val target = File(dir, stableFileName(chatJid, messageId, ext))
            val tmp = File(dir, "${target.name}.tmp")
            return runCatching {
                src.inputStream().use { ins -> tmp.outputStream().use { outs -> ins.copyTo(outs) } }
                if (!tmp.renameTo(target)) {
                    src.copyTo(target, overwrite = true)
                    tmp.delete()
                }
                idx.put(sha, target.absolutePath)
                saveIndex(root, idx)
                PersistedMedia(target, sha, deduplicated = false)
            }.onFailure {
                runCatching { tmp.delete() }
            }.getOrNull()
        }
    }

    fun categoryForMimeOrExt(mime: String?, ext: String?, isStatus: Boolean): Category {
        if (isStatus) return Category.STATUSES
        val m = mime.orEmpty().lowercase()
        val e = ext.orEmpty().lowercase()
        return when {
            m.startsWith("image/webp") || e == "webp" -> Category.STICKERS
            m.startsWith("image/") || e in listOf("jpg", "jpeg", "png", "heic") -> Category.PHOTOS
            m.startsWith("video/") || e in listOf("mp4", "mov", "mkv", "webm") -> Category.VIDEOS
            m.startsWith("audio/ogg") || e == "ogg" -> Category.VOICE
            m.startsWith("audio/") || e in listOf("m4a", "mp3", "wav", "aac") -> Category.AUDIO
            else -> Category.DOCUMENTS
        }
    }

    fun storageBreakdown(context: Context): Map<String, Long> {
        val out = linkedMapOf<String, Long>()
        fun dirBytes(dir: File): Long =
            if (!dir.exists()) 0L
            else dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }

        out["Photos"] = dirBytes(File(rootDir(context), Category.PHOTOS.dirName)) +
            dirBytes(File(rootDir(context), Category.STICKERS.dirName))
        out["Videos"] = dirBytes(File(rootDir(context), Category.VIDEOS.dirName))
        out["Voice & Audio"] = dirBytes(File(rootDir(context), Category.VOICE.dirName)) +
            dirBytes(File(rootDir(context), Category.AUDIO.dirName))
        out["Documents"] = dirBytes(File(rootDir(context), Category.DOCUMENTS.dirName))
        out["Statuses"] = dirBytes(File(rootDir(context), Category.STATUSES.dirName)) +
            dirBytes(File(context.filesDir, "status_media"))
        out["Sent media"] = dirBytes(File(rootDir(context), Category.OUTGOING.dirName))
        out["Temp cache"] = dirBytes(context.cacheDir)
        return out
    }

    /** Clears ONLY temporary caches (`cacheDir` and `studio_cache`). Never touches persisted media. */
    fun clearTempCacheOnly(context: Context): Long {
        var freed = 0L
        listOf(context.cacheDir, File(context.filesDir, "studio_cache")).forEach { dir ->
            if (!dir.exists()) return@forEach
            dir.walkBottomUp().forEach { f ->
                if (f.isFile) {
                    val sz = f.length()
                    if (runCatching { f.delete() }.getOrDefault(false)) freed += sz
                }
            }
        }
        return freed
    }

    /** Finds duplicate persisted media files sharing identical SHA-256 content hashes. */
    fun findDuplicateCount(context: Context): Int {
        val seen = HashSet<String>()
        var dups = 0
        rootDir(context).walkTopDown().filter { it.isFile && it.name != HASH_INDEX_FILE && it.length() > 0L }.forEach { f ->
            val sha = sha256File(f) ?: return@forEach
            if (!seen.add(sha)) dups++
        }
        return dups
    }

    private fun loadIndex(root: File): JSONObject {
        val f = File(root, HASH_INDEX_FILE)
        if (!f.exists()) return JSONObject()
        return runCatching { JSONObject(f.readText()) }.getOrDefault(JSONObject())
    }

    private fun saveIndex(root: File, idx: JSONObject) {
        runCatching {
            val f = File(root, HASH_INDEX_FILE)
            val tmp = File(root, "$HASH_INDEX_FILE.tmp")
            tmp.writeText(idx.toString())
            if (!tmp.renameTo(f)) {
                f.writeText(idx.toString())
                tmp.delete()
            }
        }
    }
}
