package com.whatnext.android.status

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import androidx.core.content.FileProvider
import com.whatnext.android.model.StatusPost
import com.whatnext.android.model.StatusSourceKind
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Represents a saved or user-imported local status media item. */
data class SavedStatusMedia(
    val file: File,
    val name: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isVideo: Boolean,
    val mimeType: String,
    val sourceKind: StatusSourceKind,
)

/** Outcome of a save operation. */
data class StatusSaveResult(
    val success: Boolean,
    val pathOrUri: String? = null,
    val message: String,
    val usedThumbnailFallback: Boolean = false,
)

/**
 * Manages direct saving, sharing, reposting, renaming, deleting, and SAF importing
 * of accessible status media using scoped MediaStore / app-private folders only.
 */
object StatusMediaManager {
    private const val APP_STATUS_DIR = "status_media"
    private const val GALLERY_FOLDER = "P Life Statuses"

    fun appMediaDir(context: Context): File =
        File(context.filesDir, APP_STATUS_DIR).apply { mkdirs() }

    /** Builds a clean, collision-safe filename stem for a status item. */
    fun buildSafeFileName(status: StatusPost, extension: String): String {
        val authorPart = status.authorName
            .replace(Regex("[^A-Za-z0-9_-]"), "_")
            .trim('_')
            .take(24)
            .ifBlank { "status" }
        val idPart = status.id
            .replace(Regex("[^A-Za-z0-9_-]"), "")
            .take(12)
            .ifBlank { System.currentTimeMillis().toString() }
        return "PLife_${authorPart}_${idPart}.${extension.trimStart('.')}"
    }

    /** Resolves raw bytes for a status (full local file first, thumbnail fallback only if explicitly noted). */
    private fun resolveStatusBytes(status: StatusPost): Triple<ByteArray, String, Boolean>? {
        val local = status.localPath?.let { File(it) }
        if (local != null && local.exists() && local.length() > 0L) {
            val ext = local.extension.lowercase().ifBlank { if (status.isVideo) "mp4" else "jpg" }
            val mime = status.mimeType ?: mimeForExtension(ext)
            return Triple(local.readBytes(), mime, false)
        }
        val b64 = status.thumbnailB64
        if (!b64.isNullOrBlank()) {
            val bytes = runCatching { Base64.decode(b64, Base64.DEFAULT) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                return Triple(bytes, "image/jpeg", true)
            }
        }
        return null
    }

    fun mimeForExtension(ext: String): String = when (ext.lowercase().trimStart('.')) {
        "mp4" -> "video/mp4"
        "mov" -> "video/quicktime"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "wav" -> "audio/wav"
        "ogg" -> "audio/ogg"
        else -> "image/jpeg"
    }

    private fun extensionForMime(mime: String): String = when {
        mime.contains("mp4") -> "mp4"
        mime.contains("quicktime") -> "mov"
        mime.contains("webm") -> "webm"
        mime.contains("png") -> "png"
        mime.contains("webp") -> "webp"
        mime.contains("gif") -> "gif"
        mime.startsWith("video/") -> "mp4"
        else -> "jpg"
    }

    /** Saves an accessible status directly to the device Gallery via MediaStore (no recompression). */
    fun saveStatusToGallery(context: Context, status: StatusPost): StatusSaveResult {
        if (!status.isPhoto && !status.isVideo && status.localPath == null && status.thumbnailB64 == null) {
            return StatusSaveResult(false, message = "Text-only status has no image or video file to save.")
        }
        val resolved = resolveStatusBytes(status)
            ?: return StatusSaveResult(false, message = "Status media is not downloaded yet. Wait for it to load or tap retry.")
        val (bytes, mime, isFallback) = resolved
        val isVideo = mime.startsWith("video/")
        val ext = extensionForMime(mime)
        val fileName = buildSafeFileName(status, ext)

        return saveBytesToGallery(
            context = context,
            bytes = bytes,
            fileName = fileName,
            mimeType = mime,
            isVideo = isVideo,
            usedFallback = isFallback,
        )
    }

    /** Copies an existing local media file directly to MediaStore Gallery without recompression. */
    fun saveFileToGallery(context: Context, sourceFile: File, mimeType: String? = null, subFolder: String = GALLERY_FOLDER): StatusSaveResult {
        if (!sourceFile.exists() || sourceFile.length() == 0L) {
            return StatusSaveResult(false, message = "Source file is missing or empty.")
        }
        val mime = mimeType ?: mimeForExtension(sourceFile.extension)
        val isVideo = mime.startsWith("video/")
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relDir = (if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/$subFolder"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, sourceFile.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        return runCatching {
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: return StatusSaveResult(false, message = "MediaStore declined creating the Gallery entry.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input -> input.copyTo(out) }
            } ?: return StatusSaveResult(false, message = "Could not open Gallery output stream.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            StatusSaveResult(true, uri.toString(), "Saved to Gallery ($relDir)")
        }.getOrElse {
            StatusSaveResult(false, message = "Gallery save failed: ${it.message ?: "unknown error"}")
        }
    }

    private fun saveBytesToGallery(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        isVideo: Boolean,
        usedFallback: Boolean,
    ): StatusSaveResult {
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (isVideo) MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            else MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        } else {
            if (isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val relDir = (if (isVideo) Environment.DIRECTORY_MOVIES else Environment.DIRECTORY_PICTURES) + "/$GALLERY_FOLDER"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, relDir)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
        }
        return runCatching {
            val resolver = context.contentResolver
            val uri = resolver.insert(collection, values)
                ?: return StatusSaveResult(false, message = "Could not save to Gallery.")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: return StatusSaveResult(false, message = "Could not write to Gallery.")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            val msg = if (usedFallback) {
                "Saved preview image to Gallery (full media was not yet downloaded)."
            } else {
                "Saved to Gallery without recompression."
            }
            StatusSaveResult(true, uri.toString(), msg, usedFallback)
        }.getOrElse {
            StatusSaveResult(false, message = "Gallery save failed: ${it.message ?: "unknown error"}")
        }
    }

    /** Saves an accessible status to the app's dedicated media folder (`filesDir/status_media`). */
    fun saveStatusToAppFolder(context: Context, status: StatusPost): StatusSaveResult {
        val resolved = resolveStatusBytes(status)
            ?: return StatusSaveResult(false, message = "Status media is not downloaded yet.")
        val (bytes, mime, isFallback) = resolved
        val ext = extensionForMime(mime)
        val outFile = File(appMediaDir(context), buildSafeFileName(status, ext))
        return runCatching {
            FileOutputStream(outFile).use { it.write(bytes) }
            val msg = if (isFallback) "Saved preview to app folder." else "Saved to P Life media folder."
            StatusSaveResult(true, outFile.absolutePath, msg, isFallback)
        }.getOrElse {
            StatusSaveResult(false, message = "Save failed: ${it.message}")
        }
    }

    /** Batch-saves multiple accessible statuses with live progress callback `(saved, total)`. */
    fun batchSaveStatuses(
        context: Context,
        statuses: List<StatusPost>,
        toGallery: Boolean,
        onProgress: (Int, Int) -> Unit,
    ): Pair<Int, Int> {
        var ok = 0
        var failed = 0
        val total = statuses.size
        statuses.forEachIndexed { idx, status ->
            val res = if (toGallery) saveStatusToGallery(context, status) else saveStatusToAppFolder(context, status)
            if (res.success) ok++ else failed++
            onProgress(idx + 1, total)
        }
        return ok to failed
    }

    /** Imports user-selected media from Android photo picker / SAF into app status folder. */
    fun importSelectedMediaToAppFolder(context: Context, uri: Uri): SavedStatusMedia? {
        return runCatching {
            val resolver = context.contentResolver
            val mime = resolver.getType(uri) ?: "image/jpeg"
            val ext = extensionForMime(mime)
            val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            val safeName = "Imported_${(displayName ?: "media_${System.currentTimeMillis()}").replace(Regex("[^A-Za-z0-9._-]"), "_")}"
            val finalName = if (safeName.contains('.')) safeName else "$safeName.$ext"
            val outFile = File(appMediaDir(context), finalName)
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { out -> input.copyTo(out) }
            } ?: return null
            val isVideo = mime.startsWith("video/")
            SavedStatusMedia(
                file = outFile,
                name = outFile.name,
                sizeBytes = outFile.length(),
                lastModifiedMs = outFile.lastModified(),
                isVideo = isVideo,
                mimeType = mime,
                sourceKind = StatusSourceKind.USER_SELECTED,
            )
        }.getOrNull()
    }

    fun listSavedStatusMedia(context: Context): List<SavedStatusMedia> {
        return appMediaDir(context)
            .listFiles()
            ?.filter { it.isFile && it.length() > 0L }
            ?.sortedByDescending { it.lastModified() }
            ?.map { f ->
                val mime = mimeForExtension(f.extension)
                val kind = if (f.name.startsWith("Imported_")) StatusSourceKind.USER_SELECTED else StatusSourceKind.LOCALLY_SAVED
                SavedStatusMedia(
                    file = f,
                    name = f.name,
                    sizeBytes = f.length(),
                    lastModifiedMs = f.lastModified(),
                    isVideo = mime.startsWith("video/"),
                    mimeType = mime,
                    sourceKind = kind,
                )
            }.orEmpty()
    }

    fun renameSavedMedia(file: File, newBaseName: String): Result<File> = runCatching {
        val clean = newBaseName.trim().replace(Regex("[^A-Za-z0-9._ -]"), "_").trim()
        require(clean.isNotEmpty()) { "Name cannot be empty" }
        val ext = file.extension
        val targetName = if (ext.isNotEmpty() && !clean.endsWith(".$ext", ignoreCase = true)) "$clean.$ext" else clean
        val target = File(file.parentFile, targetName)
        require(!target.exists()) { "A file with that name already exists" }
        check(file.renameTo(target)) { "Could not rename file" }
        target
    }

    fun deleteSavedMedia(file: File): Boolean = runCatching { file.exists() && file.delete() }.getOrDefault(false)

    fun shareMediaFile(context: Context, file: File, mimeType: String, title: String = "Share media") {
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Opens the authorized Android sharing workflow targeting WhatsApp if installed, otherwise chooser. */
    fun shareToWhatsApp(context: Context, file: File, mimeType: String): Boolean {
        return runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val waIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                setPackage("com.whatsapp")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (waIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(waIntent)
                true
            } else {
                val chooser = Intent.createChooser(
                    Intent(Intent.ACTION_SEND).apply {
                        type = mimeType
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    },
                    "Share to WhatsApp Status",
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(chooser)
                false
            }
        }.getOrDefault(false)
    }

    /** Writes a status's bytes to a shareable cache file and returns it. */
    fun materializeStatusForShare(context: Context, status: StatusPost): Pair<File, String>? {
        val resolved = resolveStatusBytes(status) ?: return null
        val (bytes, mime, _) = resolved
        val ext = extensionForMime(mime)
        val dir = File(context.cacheDir, "media").apply { mkdirs() }
        val file = File(dir, buildSafeFileName(status, ext))
        return runCatching {
            file.writeBytes(bytes)
            file to mime
        }.getOrNull()
    }
}
