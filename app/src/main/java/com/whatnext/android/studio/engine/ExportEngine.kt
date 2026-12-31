package com.whatnext.android.studio.engine

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaCodecList
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.StatFs
import com.whatnext.android.studio.model.*
import kotlin.math.roundToLong

data class DeviceEncoderCaps(
    val supportsH264: Boolean,
    val supportsH265: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val maxFps: Int,
)

data class ExportEstimate(
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoBitrateMbps: Float,
    val audioBitrateKbps: Int,
    val estimatedSizeBytes: Long,
    val isUpscaling: Boolean,
    val qualityNotice: String,
    val warning: String? = null,
)

/**
 * Pure export validation, bitrate recommendation, file-size estimation,
 * and real device capability / storage / thermal probing.
 */
object ExportEngine {
    /** Recommended starting video bitrate ranges (Mbps) aligned with industry encoding targets. */
    fun recommendedBitrateMbps(shortSide: Int, fps: Int, preset: ExportPreset, codec: VideoCodecOption): Float {
        val base = when {
            shortSide <= 480 -> if (fps >= 50) 4.5f else 3.0f
            shortSide <= 720 -> if (fps >= 50) 10.0f else 7.5f
            shortSide <= 1080 -> if (fps >= 50) 22.0f else 14.0f
            shortSide <= 1440 -> if (fps >= 50) 36.0f else 27.0f
            else -> if (fps >= 50) 75.0f else 48.0f // 4K
        }
        val presetScale = when (preset) {
            ExportPreset.SMALL -> 0.55f
            ExportPreset.BALANCED -> 0.85f
            ExportPreset.HIGH -> 1.15f
            ExportPreset.MAXIMUM -> 1.45f
            ExportPreset.CUSTOM -> 1.0f
        }
        val codecScale = if (codec == VideoCodecOption.H265) 0.72f else 1.0f
        return ((base * presetScale * codecScale) * 10f).roundToLong() / 10f
    }

    /** Estimates MP4 output file size in bytes (including ~3% container overhead). */
    fun estimateFileSizeBytes(durationMs: Long, videoBitrateMbps: Float, audioBitrateKbps: Int): Long {
        val secs = (durationMs.coerceAtLeast(100L)) / 1000.0
        val videoBitsPerSec = videoBitrateMbps.coerceAtLeast(0.3f) * 1_000_000.0
        val audioBitsPerSec = audioBitrateKbps.coerceAtLeast(32) * 1_000.0
        val rawBytes = ((videoBitsPerSec + audioBitsPerSec) / 8.0) * secs
        return (rawBytes * 1.03).roundToLong()
    }

    /** Resolves exact even output dimensions, honestly distinguishing preservation vs upscaling. */
    fun buildEstimate(project: StudioProject, config: ExportConfig, caps: DeviceEncoderCaps? = null): ExportEstimate {
        val srcClip = project.clips.firstOrNull { (it.isVideo || it.isImage) && it.mediaWidth > 0 && it.mediaHeight > 0 }
        val srcW = srcClip?.mediaWidth ?: project.canvasWidth
        val srcH = srcClip?.mediaHeight ?: project.canvasHeight
        val srcShort = minOf(srcW, srcH)

        val (rawW, rawH) = when (config.resolution) {
            ResolutionPreset.ORIGINAL -> TimelineEngine.fitDimensions(project.canvasWidth, project.canvasHeight, srcShort.coerceAtLeast(480))
            ResolutionPreset.CUSTOM -> TimelineEngine.makeEven(config.customWidth) to TimelineEngine.makeEven(config.customHeight)
            else -> TimelineEngine.fitDimensions(project.canvasWidth, project.canvasHeight, config.resolution.shortSide)
        }

        val maxW = caps?.maxWidth ?: 3840
        val maxH = caps?.maxHeight ?: 2160
        val maxDim = maxOf(maxW, maxH)
        val outMax = maxOf(rawW, rawH)
        val clampedScale = if (outMax > maxDim) maxDim.toFloat() / outMax.toFloat() else 1f
        val width = TimelineEngine.makeEven((rawW * clampedScale).toInt())
        val height = TimelineEngine.makeEven((rawH * clampedScale).toInt())

        val outShort = minOf(width, height)
        val fps = if (config.fps <= 0) project.fps.coerceIn(24, 60) else config.fps.coerceIn(24, caps?.maxFps ?: 60)
        val bitrate = if (config.preset == ExportPreset.CUSTOM) {
            config.videoBitrateMbps.coerceIn(0.5f, 100f)
        } else {
            recommendedBitrateMbps(outShort, fps, config.preset, config.codec)
        }
        val audioKbps = config.audioBitrateKbps.coerceIn(64, 320)
        val size = estimateFileSizeBytes(project.totalDurationMs, bitrate, audioKbps)

        val isUpscaling = srcClip != null && outShort > srcShort + 32
        val notice = when {
            isUpscaling -> "Upscaling from ${srcW}x${srcH} to ${width}x${height}. Raising resolution or bitrate does not recreate lost source detail — this is standard scaling, not AI super-resolution."
            config.resolution == ResolutionPreset.ORIGINAL -> "Preserving source resolution (${width}x${height}) with high bitrate to avoid unnecessary quality loss."
            else -> "Exporting at ${width}x${height}, $fps FPS (${config.codec.name}) at ${"%.1f".format(bitrate)} Mbps."
        }
        val warn = if (config.codec == VideoCodecOption.H265 && caps != null && !caps.supportsH265) {
            "H.265 encoder not reported on this device; will fall back safely to H.264."
        } else if (clampedScale < 1f) {
            "Output clamped to ${width}x${height} to match device encoder limits."
        } else null

        return ExportEstimate(
            width = width,
            height = height,
            fps = fps,
            videoBitrateMbps = bitrate,
            audioBitrateKbps = audioKbps,
            estimatedSizeBytes = size,
            isUpscaling = isUpscaling,
            qualityNotice = notice,
            warning = warn,
        )
    }

    /** Applies preset defaults cleanly onto an [ExportConfig]. */
    fun applyPreset(config: ExportConfig, preset: ExportPreset, project: StudioProject): ExportConfig {
        val resolution = when (preset) {
            ExportPreset.SMALL -> ResolutionPreset.P720
            ExportPreset.BALANCED -> ResolutionPreset.P1080
            ExportPreset.HIGH -> ResolutionPreset.P1080
            ExportPreset.MAXIMUM -> ResolutionPreset.ORIGINAL
            ExportPreset.CUSTOM -> config.resolution
        }
        val fps = when (preset) {
            ExportPreset.SMALL -> 30
            ExportPreset.BALANCED -> 30
            ExportPreset.HIGH -> 30
            ExportPreset.MAXIMUM -> project.fps.coerceIn(24, 60)
            ExportPreset.CUSTOM -> config.fps
        }
        val audioKbps = when (preset) {
            ExportPreset.SMALL -> 96
            ExportPreset.BALANCED -> 128
            ExportPreset.HIGH -> 192
            ExportPreset.MAXIMUM -> 256
            ExportPreset.CUSTOM -> config.audioBitrateKbps
        }
        val temp = config.copy(preset = preset, resolution = resolution, fps = fps, audioBitrateKbps = audioKbps)
        val est = buildEstimate(project, temp)
        return temp.copy(videoBitrateMbps = est.videoBitrateMbps)
    }

    fun probeDeviceCaps(): DeviceEncoderCaps {
        var h264 = false
        var h265 = false
        var maxW = 1920
        var maxH = 1080
        var maxFps = 60
        runCatching {
            val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in list.codecInfos) {
                if (!info.isEncoder) continue
                for (type in info.supportedTypes) {
                    if (type.equals("video/avc", true)) {
                        h264 = true
                        runCatching {
                            val vcaps = info.getCapabilitiesForType(type).videoCapabilities
                            maxW = maxOf(maxW, vcaps.supportedWidths.upper)
                            maxH = maxOf(maxH, vcaps.supportedHeights.upper)
                            maxFps = maxOf(maxFps, vcaps.supportedFrameRates.upper.toInt().coerceAtMost(120))
                        }
                    } else if (type.equals("video/hevc", true)) {
                        h265 = true
                    }
                }
            }
        }
        return DeviceEncoderCaps(
            supportsH264 = h264 || true,
            supportsH265 = h265,
            maxWidth = maxW.coerceIn(1280, 4096),
            maxHeight = maxH.coerceIn(720, 4096),
            maxFps = maxFps.coerceIn(30, 120),
        )
    }

    fun availableStorageBytes(context: Context): Long = runCatching {
        val stat = StatFs(context.filesDir.absolutePath)
        stat.availableBytes
    }.getOrDefault(Long.MAX_VALUE)

    fun batteryPercent(context: Context): Int = runCatching {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100) / scale else 100
    }.getOrDefault(100)

    fun isThermallyElevated(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return runCatching {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
            pm.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE
        }.getOrDefault(false)
    }
}
