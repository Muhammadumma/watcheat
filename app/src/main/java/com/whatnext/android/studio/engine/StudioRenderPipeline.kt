package com.whatnext.android.studio.engine

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.BitmapOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.google.common.collect.ImmutableList
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.model.*
import java.io.File

/**
 * Real Media3 Transformer rendering & export pipeline.
 * Renders directly from the non-destructive [StudioProject] sources, applying trims,
 * orientation/scale/flip, color grading, resolution/FPS/codec/bitrate settings, and
 * bitmap overlays for text layers, subtitles, stickers, vignette, and borders.
 */
@OptIn(UnstableApi::class)
class StudioRenderPipeline(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeTransformer: Transformer? = null
    private var progressRunnable: Runnable? = null

    fun exportDir(): File = File(context.filesDir, "studio_exports").apply { mkdirs() }

    /**
     * Exports [project] to an MP4 file using Media3 Transformer.
     * Callbacks run on the main thread.
     */
    fun startVideoExport(
        project: StudioProject,
        config: ExportConfig,
        onProgress: (Int) -> Unit,
        onComplete: (ExportRecord) -> Unit,
        onError: (String) -> Unit,
    ) {
        cancel()
        val visualClips = project.clips
            .filter { (it.isVideo || it.isImage) && !it.mediaUri.isNullOrBlank() }
            .sortedBy { it.timelineStartMs }

        if (visualClips.isEmpty()) {
            onError("Add at least one video or image clip before exporting.")
            return
        }

        val caps = ExportEngine.probeDeviceCaps()
        val est = ExportEngine.buildEstimate(project, config, caps)
        val avail = ExportEngine.availableStorageBytes(context)
        if (avail < est.estimatedSizeBytes + 20_000_000L) {
            onError("Insufficient storage space. Free up space and retry.")
            return
        }

        val safeName = project.name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(32).ifBlank { "PLife" }
        val outFile = File(exportDir(), "${safeName}_${System.currentTimeMillis()}.mp4")
        val targetMime = if (config.codec == VideoCodecOption.H265 && caps.supportsH265) {
            MimeTypes.VIDEO_H265
        } else {
            MimeTypes.VIDEO_H264
        }

        val editedItems = mutableListOf<EditedMediaItem>()
        val textClips = project.clips.filter { it.textSpec != null || !it.stickerGlyph.isNullOrBlank() }

        for (clip in visualClips) {
            val uri = Uri.parse(clip.mediaUri!!)
            val mediaItemBuilder = MediaItem.Builder().setUri(uri)
            if (clip.isVideo) {
                mediaItemBuilder.setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.sourceInMs.coerceAtLeast(0L))
                        .setEndPositionMs(clip.sourceOutMs.coerceAtLeast(clip.sourceInMs + 100L))
                        .build(),
                )
            } else {
                mediaItemBuilder.setImageDurationMs(clip.timelineDurationMs.coerceAtLeast(500L))
            }

            val videoEffects = mutableListOf<Effect>()
            // Target output resolution & aspect ratio
            videoEffects += Presentation.createForWidthAndHeight(est.width, est.height, Presentation.LAYOUT_SCALE_TO_FIT)

            // Transform: scale, rotation, flip
            val tr = clip.transform
            if (tr.rotationDeg != 0f || tr.scale != 1f || tr.flipH || tr.flipV) {
                videoEffects += ScaleAndRotateTransformation.Builder()
                    .setRotationDegrees(-tr.rotationDeg)
                    .setScale(
                        tr.scale * (if (tr.flipH) -1f else 1f),
                        tr.scale * (if (tr.flipV) -1f else 1f),
                    )
                    .build()
            }

            // Color grading mapped onto GPU shader effects
            val g = clip.colorGrade
            val rGain = (g.redGain + g.brightness * 0.5f + g.exposure * 0.6f + g.temperature * 0.25f).coerceIn(0f, 2f)
            val gGain = (g.greenGain + g.brightness * 0.5f + g.exposure * 0.6f - g.tint * 0.2f).coerceIn(0f, 2f)
            val bGain = (g.blueGain + g.brightness * 0.5f + g.exposure * 0.6f - g.temperature * 0.25f).coerceIn(0f, 2f)
            if (kotlin.math.abs(rGain - 1f) > 0.01f || kotlin.math.abs(gGain - 1f) > 0.01f || kotlin.math.abs(bGain - 1f) > 0.01f) {
                videoEffects += RgbAdjustment.Builder()
                    .setRedScale(rGain)
                    .setGreenScale(gGain)
                    .setBlueScale(bGain)
                    .build()
            }
            if (kotlin.math.abs(g.contrast) > 0.01f) {
                videoEffects += Contrast(g.contrast.coerceIn(-1f, 1f))
            }
            if (kotlin.math.abs(g.hueDeg) > 0.5f || kotlin.math.abs(g.saturation) > 0.01f) {
                videoEffects += HslAdjustment.Builder()
                    .adjustHue(g.hueDeg.coerceIn(-180f, 180f))
                    .adjustSaturation((g.saturation * 100f).coerceIn(-100f, 100f))
                    .adjustLightness((g.highlights * 15f + g.shadows * 15f).coerceIn(-100f, 100f))
                    .build()
            }

            // Composite static bitmap overlay for text, stickers, subtitles, vignette
            val hasOverlay = textClips.isNotEmpty() || project.subtitles.isNotEmpty() || g.vignette > 0.05f
            if (hasOverlay) {
                val overlayBmp = renderOverlayBitmap(est.width, est.height, clip, textClips, project.subtitles, g.vignette)
                if (overlayBmp != null) {
                    val bitmapOverlay: TextureOverlay = BitmapOverlay.createStaticBitmapOverlay(overlayBmp)
                    videoEffects += OverlayEffect(ImmutableList.of(bitmapOverlay))
                }
            }

            val edited = EditedMediaItem.Builder(mediaItemBuilder.build())
                .setRemoveAudio(clip.audio.muted || clip.audio.volume <= 0.001f)
                .setEffects(Effects(ImmutableList.of(), videoEffects))
                .apply {
                    if (clip.isImage) setFrameRate(est.fps)
                }
                .build()
            editedItems += edited
        }

        val encoderFactory = DefaultEncoderFactory.Builder(context)
            .setEnableFallback(true)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate((est.videoBitrateMbps * 1_000_000f).toInt().coerceAtLeast(500_000))
                    .build(),
            )
            .build()

        val mainSeq = EditedMediaItemSequence(editedItems)
        val composition = Composition.Builder(listOf(mainSeq)).build()

        val transformer = Transformer.Builder(context)
            .setVideoMimeType(targetMime)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    stopProgressPolling()
                    activeTransformer = null
                    val galleryUri = if (config.saveToGallery) {
                        StatusMediaManager.saveFileToGallery(context, outFile, "video/mp4", "P Life Studio").pathOrUri
                    } else null
                    val record = ExportRecord(
                        projectId = project.id,
                        projectName = project.name,
                        outputPath = outFile.absolutePath,
                        galleryUri = galleryUri,
                        width = est.width,
                        height = est.height,
                        fps = est.fps,
                        codec = if (targetMime == MimeTypes.VIDEO_H265) "H.265/HEVC" else "H.264/AVC",
                        durationMs = exportResult.durationMs.takeIf { it > 0L } ?: project.totalDurationMs,
                        sizeBytes = outFile.length(),
                        isPhoto = false,
                    )
                    mainHandler.post {
                        onProgress(100)
                        onComplete(record)
                    }
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    stopProgressPolling()
                    activeTransformer = null
                    outFile.delete()
                    mainHandler.post {
                        onError(exportException.localizedMessage ?: "Video export failed (${exportException.errorCodeName})")
                    }
                }
            })
            .build()

        activeTransformer = transformer
        val progressHolder = ProgressHolder()
        val poll = object : Runnable {
            override fun run() {
                val t = activeTransformer ?: return
                val state = t.getProgress(progressHolder)
                if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                    onProgress(progressHolder.progress.coerceIn(0, 99))
                }
                mainHandler.postDelayed(this, 180L)
            }
        }
        progressRunnable = poll

        mainHandler.post {
            runCatching {
                transformer.start(composition, outFile.absolutePath)
                mainHandler.postDelayed(poll, 180L)
            }.onFailure { err ->
                stopProgressPolling()
                activeTransformer = null
                onError("Could not start export: ${err.message ?: "unknown error"}")
            }
        }
    }

    fun cancel() {
        stopProgressPolling()
        mainHandler.post {
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
        }
    }

    private fun stopProgressPolling() {
        progressRunnable?.let { mainHandler.removeCallbacks(it) }
        progressRunnable = null
    }

    private fun renderOverlayBitmap(
        width: Int,
        height: Int,
        clip: TimelineClip,
        textClips: List<TimelineClip>,
        subtitles: List<SubtitleEntry>,
        vignette: Float,
    ): Bitmap? = runCatching {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        if (vignette > 0.05f) {
            val radius = maxOf(width, height) * 0.75f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    width / 2f,
                    height / 2f,
                    radius,
                    intArrayOf(Color.TRANSPARENT, Color.argb((vignette * 190).toInt().coerceIn(0, 220), 0, 0, 0)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        }

        val scaleRatio = width / 1080f
        textClips.filter { it.timelineStartMs < clip.timelineEndMs && it.timelineEndMs > clip.timelineStartMs }.forEach { tc ->
            val spec = tc.textSpec
            if (spec != null && spec.text.isNotBlank()) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = spec.colorHex.toInt()
                    textSize = spec.fontSizeSp * 2.4f * scaleRatio * tc.transform.scale
                    typeface = when (spec.fontFamily) {
                        "serif" -> Typeface.create(Typeface.SERIF, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                        "mono" -> Typeface.create(Typeface.MONOSPACE, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                        else -> Typeface.create(Typeface.SANS_SERIF, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                    }
                    textAlign = when (spec.alignment) {
                        TextAlignMode.LEFT -> Paint.Align.LEFT
                        TextAlignMode.RIGHT -> Paint.Align.RIGHT
                        TextAlignMode.CENTER -> Paint.Align.CENTER
                    }
                    alpha = (tc.transform.opacity * 255).toInt().coerceIn(0, 255)
                    if (spec.shadowEnabled) setShadowLayer(8f * scaleRatio, 2f * scaleRatio, 3f * scaleRatio, Color.argb(180, 0, 0, 0))
                }
                val cx = width / 2f + tc.transform.posX * (width / 2f)
                val cy = height / 2f + tc.transform.posY * (height / 2f)
                val lines = spec.text.lines()
                val lineH = paint.textSize * spec.lineSpacing
                val topY = cy - ((lines.size - 1) * lineH) / 2f
                lines.forEachIndexed { i, line ->
                    val y = topY + i * lineH
                    spec.backgroundHex?.let { bg ->
                        val w = paint.measureText(line)
                        val pad = 22f * scaleRatio
                        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg.toInt() }
                        canvas.drawRoundRect(cx - w / 2f - pad, y - paint.textSize, cx + w / 2f + pad, y + pad * 0.45f, 16f * scaleRatio, 16f * scaleRatio, bgPaint)
                    }
                    canvas.drawText(line, cx, y, paint)
                }
            } else if (!tc.stickerGlyph.isNullOrBlank()) {
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 140f * scaleRatio * tc.transform.scale
                    textAlign = Paint.Align.CENTER
                }
                canvas.drawText(tc.stickerGlyph, width / 2f + tc.transform.posX * (width / 2f), height / 2f + tc.transform.posY * (height / 2f), paint)
            }
        }

        // Render active subtitle at bottom safe zone
        val activeSub = subtitles.firstOrNull { it.startMs < clip.timelineEndMs && it.endMs > clip.timelineStartMs }
        if (activeSub != null && activeSub.text.isNotBlank()) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = activeSub.styleColorHex.toInt()
                textSize = activeSub.fontSizeSp * 2.1f * scaleRatio
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            }
            val w = paint.measureText(activeSub.text)
            val y = height - 180f * scaleRatio
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = activeSub.backgroundHex.toInt() }
            canvas.drawRoundRect(width / 2f - w / 2f - 24f * scaleRatio, y - paint.textSize, width / 2f + w / 2f + 24f * scaleRatio, y + 18f * scaleRatio, 14f * scaleRatio, 14f * scaleRatio, bgPaint)
            canvas.drawText(activeSub.text, width / 2f, y, paint)
        }
        bmp
    }.getOrNull()
}
