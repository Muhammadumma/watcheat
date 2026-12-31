package com.whatnext.android.tools

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import com.whatnext.android.studio.engine.PhotoRenderEngine
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

data class MediaMetadataInfo(
    val fileName: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val mimeType: String,
    val bitrateBps: Long,
    val rotationDeg: Int,
    val hasAudio: Boolean,
    val hasVideo: Boolean,
)

data class DuplicateMediaGroup(
    val sha256: String,
    val fileSizeBytes: Long,
    val files: List<File>,
)

data class CompressionOutcome(
    val outputFile: File,
    val beforeBytes: Long,
    val afterBytes: Long,
    val message: String,
)

/**
 * Genuine Smart Media Tools engine using Android SDK APIs:
 * MediaExtractor/MediaMuxer lossless audio extraction, MediaMetadataRetriever inspection,
 * image compression/resizing/conversion with before/after sizes, SHA-256 duplicate finder,
 * storage breakdown, and safe cache cleanup.
 */
object SmartMediaToolsEngine {
    fun toolsOutputDir(context: Context): File =
        File(context.filesDir, "studio_exports").apply { mkdirs() }

    /** Reads real container/codec metadata from a content URI or local file path. */
    fun inspectMedia(context: Context, uriOrPath: String, displayName: String = "Media"): MediaMetadataInfo {
        val retriever = MediaMetadataRetriever()
        var durationMs = 0L
        var width = 0
        var height = 0
        var bitrate = 0L
        var rotation = 0
        var hasAudio = false
        var hasVideo = false
        var mime = ""
        var fileSize = 0L

        runCatching {
            if (uriOrPath.startsWith("content://") || uriOrPath.startsWith("file://")) {
                val uri = Uri.parse(uriOrPath)
                retriever.setDataSource(context, uri)
                mime = context.contentResolver.getType(uri).orEmpty()
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { fileSize = it.length.coerceAtLeast(0L) }
            } else {
                val f = File(uriOrPath)
                retriever.setDataSource(f.absolutePath)
                fileSize = f.length()
            }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull() ?: 0L
            rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes"
            hasVideo = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            if (mime.isBlank()) {
                mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE).orEmpty()
            }
        }
        runCatching { retriever.release() }
        return MediaMetadataInfo(
            fileName = displayName,
            fileSizeBytes = fileSize,
            durationMs = durationMs,
            width = width,
            height = height,
            mimeType = mime.ifBlank { "unknown" },
            bitrateBps = bitrate,
            rotationDeg = rotation,
            hasAudio = hasAudio,
            hasVideo = hasVideo,
        )
    }

    /** Losslessly extracts the audio track from a video file into an `.m4a` container using MediaExtractor + MediaMuxer. */
    fun extractAudioToM4a(context: Context, sourceUri: Uri, outputName: String = "extracted_audio"): Result<File> = runCatching {
        val extractor = MediaExtractor()
        extractor.setDataSource(context, sourceUri, null)
        var audioTrackIdx = -1
        var audioFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioTrackIdx = i
                audioFormat = fmt
                break
            }
        }
        require(audioTrackIdx >= 0 && audioFormat != null) { "No audio track found in this video." }
        extractor.selectTrack(audioTrackIdx)

        val safe = outputName.replace(Regex("[^A-Za-z0-9_-]"), "_").take(32).ifBlank { "audio" }
        val outFile = File(toolsOutputDir(context), "${safe}_${System.currentTimeMillis()}.m4a")
        val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val outTrack = muxer.addTrack(audioFormat)
        muxer.start()

        val maxBuf = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
            audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceAtLeast(65536)
        } else 256 * 1024
        val buf = ByteBuffer.allocate(maxBuf)
        val info = MediaCodec.BufferInfo()

        try {
            while (true) {
                info.offset = 0
                info.size = extractor.readSampleData(buf, 0)
                if (info.size < 0) break
                info.presentationTimeUs = extractor.sampleTime
                info.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
                muxer.writeSampleData(outTrack, buf, info)
                extractor.advance()
            }
        } finally {
            runCatching { muxer.stop() }
            runCatching { muxer.release() }
            runCatching { extractor.release() }
        }
        check(outFile.exists() && outFile.length() > 0L) { "Audio extraction produced an empty file." }
        outFile
    }

    /** Compresses, resizes, and/or converts an image to JPEG, PNG, or WebP with real before/after sizes. */
    fun processImage(
        context: Context,
        sourceUri: Uri,
        targetFormat: String, // JPEG | PNG | WEBP
        quality: Int,
        maxDimensionPx: Int,
    ): Result<CompressionOutcome> = runCatching {
        val beforeBytes = context.contentResolver.openAssetFileDescriptor(sourceUri, "r")?.use { it.length.coerceAtLeast(0L) } ?: 0L
        val bmp = PhotoRenderEngine.decodeSampled(context, sourceUri.toString(), maxDim = maxDimensionPx.coerceIn(256, 4096))
            ?: error("Could not decode the selected image.")
        val resized = if (maxOf(bmp.width, bmp.height) > maxDimensionPx && maxDimensionPx >= 256) {
            val scale = maxDimensionPx.toFloat() / maxOf(bmp.width, bmp.height).toFloat()
            Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(64), (bmp.height * scale).toInt().coerceAtLeast(64), true)
        } else bmp

        val ext: String
        val fmt: Bitmap.CompressFormat
        when (targetFormat.uppercase()) {
            "PNG" -> { ext = "png"; fmt = Bitmap.CompressFormat.PNG }
            "WEBP" -> {
                ext = "webp"
                fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            }
            else -> { ext = "jpg"; fmt = Bitmap.CompressFormat.JPEG }
        }
        val outFile = File(toolsOutputDir(context), "PLife_Img_${System.currentTimeMillis()}.$ext")
        FileOutputStream(outFile).use { out ->
            resized.compress(fmt, quality.coerceIn(10, 100), out)
        }
        val afterBytes = outFile.length()
        val delta = if (beforeBytes > 0L) "${((beforeBytes - afterBytes) * 100L / beforeBytes)}% smaller" else "Exported"
        CompressionOutcome(
            outputFile = outFile,
            beforeBytes = beforeBytes,
            afterBytes = afterBytes,
            message = "Converted to ${targetFormat.uppercase()} (${resized.width}x${resized.height}) — $delta",
        )
    }

    /** Finds exact duplicate files inside app-managed media folders via SHA-256 hashing. */
    fun findDuplicateLocalMedia(context: Context): List<DuplicateMediaGroup> {
        val dirs = listOf(
            File(context.filesDir, "status_media"),
            File(context.filesDir, "studio_exports"),
            File(context.filesDir, "downloads"),
        )
        val allFiles = dirs.flatMap { d -> d.listFiles()?.filter { it.isFile && it.length() > 0L }.orEmpty() }
        val byHash = HashMap<String, MutableList<File>>()
        for (f in allFiles) {
            val hash = sha256(f) ?: continue
            byHash.getOrPut(hash) { mutableListOf() }.add(f)
        }
        return byHash.entries
            .filter { it.value.size > 1 }
            .map { (hash, files) -> DuplicateMediaGroup(hash, files.first().length(), files) }
            .sortedByDescending { it.fileSizeBytes * it.files.size }
    }

    private fun sha256(file: File): String? = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                md.update(buf, 0, read)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun computeAppMediaStorage(context: Context): Map<String, Long> {
        fun dirSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirSize(it) } ?: 0L else f.length()
        return linkedMapOf(
            "Saved Statuses" to dirSize(File(context.filesDir, "status_media")),
            "Studio Exports" to dirSize(File(context.filesDir, "studio_exports")),
            "Private Vault" to dirSize(File(context.filesDir, "private_vault")),
            "Downloads" to dirSize(File(context.filesDir, "downloads")),
            "Temp Cache" to dirSize(context.cacheDir),
        )
    }

    fun clearTempCache(context: Context): Long {
        fun dirSize(f: File): Long = if (f.isDirectory) f.listFiles()?.sumOf { dirSize(it) } ?: 0L else f.length()
        val freed = dirSize(context.cacheDir)
        context.cacheDir.listFiles()?.forEach { runCatching { it.deleteRecursively() } }
        return freed
    }
}
