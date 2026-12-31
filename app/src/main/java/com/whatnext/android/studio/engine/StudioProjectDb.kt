package com.whatnext.android.studio.engine

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.whatnext.android.studio.model.ExportRecord
import com.whatnext.android.studio.model.StudioProject
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Local SQLite WAL persistence for Studio projects, drafts, autosave, crash recovery,
 * and export history.
 */
class StudioProjectDb(context: Context) :
    SQLiteOpenHelper(
        context,
        File(File(context.filesDir, "studio").apply { mkdirs() }, "studio.db").absolutePath,
        null,
        DB_VERSION,
    ) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        runCatching { db.enableWriteAheadLogging() }
        runCatching { db.rawQuery("PRAGMA synchronous = NORMAL", null).close() }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS projects (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                project_type TEXT NOT NULL,
                is_draft INTEGER NOT NULL DEFAULT 1,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                crash_dirty INTEGER NOT NULL DEFAULT 0,
                updated_at_ms INTEGER NOT NULL,
                payload_json TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS exports (
                id TEXT PRIMARY KEY,
                project_id TEXT NOT NULL,
                project_name TEXT NOT NULL,
                output_path TEXT NOT NULL,
                gallery_uri TEXT,
                width INTEGER NOT NULL,
                height INTEGER NOT NULL,
                fps INTEGER NOT NULL,
                codec TEXT NOT NULL,
                duration_ms INTEGER NOT NULL,
                size_bytes INTEGER NOT NULL,
                is_photo INTEGER NOT NULL DEFAULT 0,
                is_favorite INTEGER NOT NULL DEFAULT 0,
                created_at_ms INTEGER NOT NULL
            )
            """.trimIndent(),
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun saveProject(project: StudioProject) {
        val now = System.currentTimeMillis()
        val stamped = project.copy(updatedAtMs = now)
        val cv = ContentValues().apply {
            put("id", stamped.id)
            put("name", stamped.name)
            put("project_type", stamped.type.name)
            put("is_draft", if (stamped.isDraft) 1 else 0)
            put("is_favorite", if (stamped.isFavorite) 1 else 0)
            put("crash_dirty", if (stamped.crashDirty) 1 else 0)
            put("updated_at_ms", now)
            put("payload_json", json.encodeToString(stamped))
        }
        writableDatabase.insertWithOnConflict("projects", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadAllProjects(): List<StudioProject> {
        val out = mutableListOf<StudioProject>()
        readableDatabase.rawQuery("SELECT payload_json FROM projects ORDER BY updated_at_ms DESC", null).use { cur ->
            while (cur.moveToNext()) {
                runCatching { json.decodeFromString<StudioProject>(cur.getString(0)) }
                    .getOrNull()
                    ?.let { out += it }
            }
        }
        return out
    }

    fun loadProject(id: String): StudioProject? {
        readableDatabase.rawQuery("SELECT payload_json FROM projects WHERE id = ?", arrayOf(id)).use { cur ->
            if (cur.moveToFirst()) {
                return runCatching { json.decodeFromString<StudioProject>(cur.getString(0)) }.getOrNull()
            }
        }
        return null
    }

    fun findCrashRecoveryProject(): StudioProject? =
        loadAllProjects().firstOrNull { it.crashDirty }

    fun duplicateProject(id: String): StudioProject? {
        val src = loadProject(id) ?: return null
        val copy = src.copy(
            id = UUID.randomUUID().toString().take(12),
            name = "${src.name} (Copy)",
            crashDirty = false,
            createdAtMs = System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
        )
        saveProject(copy)
        return copy
    }

    fun renameProject(id: String, newName: String): StudioProject? {
        val src = loadProject(id) ?: return null
        val updated = src.copy(name = newName.trim().ifBlank { src.name }, updatedAtMs = System.currentTimeMillis())
        saveProject(updated)
        return updated
    }

    fun deleteProject(id: String) {
        writableDatabase.delete("projects", "id = ?", arrayOf(id))
    }

    fun recordExport(record: ExportRecord) {
        val cv = ContentValues().apply {
            put("id", record.id)
            put("project_id", record.projectId)
            put("project_name", record.projectName)
            put("output_path", record.outputPath)
            put("gallery_uri", record.galleryUri)
            put("width", record.width)
            put("height", record.height)
            put("fps", record.fps)
            put("codec", record.codec)
            put("duration_ms", record.durationMs)
            put("size_bytes", record.sizeBytes)
            put("is_photo", if (record.isPhoto) 1 else 0)
            put("is_favorite", if (record.isFavorite) 1 else 0)
            put("created_at_ms", record.createdAtMs)
        }
        writableDatabase.insertWithOnConflict("exports", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun loadExports(): List<ExportRecord> {
        val out = mutableListOf<ExportRecord>()
        readableDatabase.rawQuery("SELECT * FROM exports ORDER BY created_at_ms DESC", null).use { cur ->
            while (cur.moveToNext()) {
                out += ExportRecord(
                    id = cur.getString(cur.getColumnIndexOrThrow("id")),
                    projectId = cur.getString(cur.getColumnIndexOrThrow("project_id")),
                    projectName = cur.getString(cur.getColumnIndexOrThrow("project_name")),
                    outputPath = cur.getString(cur.getColumnIndexOrThrow("output_path")),
                    galleryUri = cur.getString(cur.getColumnIndexOrThrow("gallery_uri")),
                    width = cur.getInt(cur.getColumnIndexOrThrow("width")),
                    height = cur.getInt(cur.getColumnIndexOrThrow("height")),
                    fps = cur.getInt(cur.getColumnIndexOrThrow("fps")),
                    codec = cur.getString(cur.getColumnIndexOrThrow("codec")),
                    durationMs = cur.getLong(cur.getColumnIndexOrThrow("duration_ms")),
                    sizeBytes = cur.getLong(cur.getColumnIndexOrThrow("size_bytes")),
                    isPhoto = cur.getInt(cur.getColumnIndexOrThrow("is_photo")) != 0,
                    isFavorite = cur.getInt(cur.getColumnIndexOrThrow("is_favorite")) != 0,
                    createdAtMs = cur.getLong(cur.getColumnIndexOrThrow("created_at_ms")),
                )
            }
        }
        return out
    }

    fun toggleExportFavorite(id: String, favorite: Boolean) {
        val cv = ContentValues().apply { put("is_favorite", if (favorite) 1 else 0) }
        writableDatabase.update("exports", cv, "id = ?", arrayOf(id))
    }

    fun deleteExport(id: String) {
        writableDatabase.delete("exports", "id = ?", arrayOf(id))
    }

    companion object {
        private const val DB_VERSION = 1
        fun serializeProject(project: StudioProject): String =
            Json { ignoreUnknownKeys = true; encodeDefaults = true }.encodeToString(project)

        fun deserializeProject(raw: String): StudioProject =
            Json { ignoreUnknownKeys = true; encodeDefaults = true }.decodeFromString(raw)
    }
}
