package com.whatnext.android.studio.model

import kotlinx.serialization.Serializable
import java.util.UUID

@Serializable
enum class StudioProjectType { VIDEO, PHOTO, BLANK_CANVAS, WHATSAPP_STATUS }

@Serializable
enum class StudioTrackType(val label: String) {
    VIDEO("Video"),
    IMAGE("Image"),
    AUDIO("Audio"),
    TEXT("Text"),
    OVERLAY("Overlay"),
    STICKER("Sticker"),
    EFFECT("Effect"),
    ADJUSTMENT("Adjustment"),
    SUBTITLE("Subtitle"),
}

@Serializable
enum class AspectRatioPreset(val label: String, val width: Int, val height: Int, val ratioW: Int, val ratioH: Int) {
    PORTRAIT_9_16("9:16 Status / Reels", 1080, 1920, 9, 16),
    LANDSCAPE_16_9("16:9 YouTube", 1920, 1080, 16, 9),
    SQUARE_1_1("1:1 Square", 1080, 1080, 1, 1),
    PORTRAIT_4_5("4:5 Portrait", 1080, 1350, 4, 5),
    PORTRAIT_3_4("3:4 Portrait", 1080, 1440, 3, 4),
    ORIGINAL("Original", 1080, 1920, 9, 16),
    CUSTOM("Custom", 1080, 1920, 9, 16),
}

@Serializable
enum class BackgroundType(val label: String) { SOLID("Solid Color"), GRADIENT("Gradient"), BLUR("Blurred Media"), IMAGE("Image") }

@Serializable
data class CanvasBackground(
    val type: BackgroundType = BackgroundType.SOLID,
    val colorHex: Long = 0xFF000000L,
    val gradientEndHex: Long = 0xFF1A3429L,
    val blurRadius: Float = 24f,
    val imageUri: String? = null,
    val paddingPx: Int = 0,
)

@Serializable
enum class FitMode(val label: String) { FIT("Fit"), FILL("Fill"), STRETCH("Stretch") }

@Serializable
data class ClipTransform(
    val posX: Float = 0f,       // normalized offset (-1..1)
    val posY: Float = 0f,
    val scale: Float = 1f,
    val rotationDeg: Float = 0f,
    val opacity: Float = 1f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    val cropLeft: Float = 0f,   // 0..0.45
    val cropTop: Float = 0f,
    val cropRight: Float = 0f,
    val cropBottom: Float = 0f,
    val fitMode: FitMode = FitMode.FIT,
)

@Serializable
enum class ColorPreset(val label: String) {
    NONE("Original"),
    CINEMATIC("Cinematic"),
    WARM("Warm"),
    COOL("Cool"),
    CLEAN("Clean"),
    LUXURY("Luxury"),
    NATURAL("Natural"),
    PRODUCT("Product Pro"),
    FURNITURE("Furniture Warm"),
    SOFA_STUDIO("Sofa Studio"),
    ELECTRONICS("Electronics Crisp"),
    FASHION("Fashion Editorial"),
    BUSINESS_AD("Business Ad"),
    HIGH_CONTRAST("High Contrast"),
    SOFT_FILM("Soft Film"),
    BLACK_AND_WHITE("B&W"),
}

@Serializable
data class ColorGrade(
    val preset: ColorPreset = ColorPreset.NONE,
    val brightness: Float = 0f,     // -1..1
    val exposure: Float = 0f,       // -1..1
    val contrast: Float = 0f,       // -1..1
    val saturation: Float = 0f,     // -1..1
    val highlights: Float = 0f,     // -1..1
    val shadows: Float = 0f,        // -1..1
    val temperature: Float = 0f,    // -1..1
    val tint: Float = 0f,           // -1..1
    val sharpness: Float = 0f,      // 0..1
    val fade: Float = 0f,           // 0..1
    val vignette: Float = 0f,       // 0..1
    val grain: Float = 0f,          // 0..1
    val hueDeg: Float = 0f,         // -180..180
    val redGain: Float = 1f,        // 0..2
    val greenGain: Float = 1f,      // 0..2
    val blueGain: Float = 1f,       // 0..2
    val blur: Float = 0f,           // 0..1
    val perspectiveSkewX: Float = 0f, // -0.3..0.3 (photo studio)
    val perspectiveSkewY: Float = 0f,
    val lutPath: String? = null,
) {
    companion object {
        fun forPreset(p: ColorPreset): ColorGrade = when (p) {
            ColorPreset.NONE -> ColorGrade(preset = p)
            ColorPreset.CINEMATIC -> ColorGrade(preset = p, contrast = 0.22f, saturation = -0.10f, temperature = -0.08f, shadows = -0.12f, vignette = 0.28f, blueGain = 1.05f, redGain = 1.04f)
            ColorPreset.WARM -> ColorGrade(preset = p, temperature = 0.30f, brightness = 0.04f, saturation = 0.14f, redGain = 1.12f, blueGain = 0.90f)
            ColorPreset.COOL -> ColorGrade(preset = p, temperature = -0.30f, tint = -0.05f, contrast = 0.08f, blueGain = 1.14f, redGain = 0.90f)
            ColorPreset.CLEAN -> ColorGrade(preset = p, brightness = 0.08f, contrast = 0.12f, saturation = 0.06f, sharpness = 0.25f)
            ColorPreset.LUXURY -> ColorGrade(preset = p, contrast = 0.26f, saturation = -0.14f, temperature = 0.12f, highlights = 0.08f, shadows = -0.15f, vignette = 0.35f)
            ColorPreset.NATURAL -> ColorGrade(preset = p, contrast = 0.05f, saturation = 0.08f, exposure = 0.04f)
            ColorPreset.PRODUCT -> ColorGrade(preset = p, brightness = 0.10f, contrast = 0.18f, saturation = 0.12f, sharpness = 0.45f, highlights = 0.10f)
            ColorPreset.FURNITURE -> ColorGrade(preset = p, brightness = 0.08f, contrast = 0.16f, temperature = 0.18f, saturation = 0.10f, sharpness = 0.35f, shadows = 0.12f)
            ColorPreset.SOFA_STUDIO -> ColorGrade(preset = p, brightness = 0.12f, contrast = 0.15f, warmthPlaceholder = 0f, temperature = 0.08f, saturation = 0.06f, sharpness = 0.40f, vignette = 0.12f)
            ColorPreset.ELECTRONICS -> ColorGrade(preset = p, contrast = 0.24f, temperature = -0.14f, saturation = 0.08f, sharpness = 0.55f, blueGain = 1.05f)
            ColorPreset.FASHION -> ColorGrade(preset = p, contrast = 0.20f, saturation = -0.05f, fade = 0.12f, temperature = 0.06f, grain = 0.12f, vignette = 0.18f)
            ColorPreset.BUSINESS_AD -> ColorGrade(preset = p, brightness = 0.10f, contrast = 0.22f, saturation = 0.22f, sharpness = 0.40f)
            ColorPreset.HIGH_CONTRAST -> ColorGrade(preset = p, contrast = 0.45f, shadows = -0.25f, highlights = 0.20f, saturation = 0.10f)
            ColorPreset.SOFT_FILM -> ColorGrade(preset = p, fade = 0.28f, contrast = -0.08f, grain = 0.25f, temperature = 0.10f)
            ColorPreset.BLACK_AND_WHITE -> ColorGrade(preset = p, saturation = -1f, contrast = 0.25f, sharpness = 0.20f)
        }

        private fun ColorGrade(
            preset: ColorPreset,
            brightness: Float = 0f,
            contrast: Float = 0f,
            warmthPlaceholder: Float,
            temperature: Float = 0f,
            saturation: Float = 0f,
            sharpness: Float = 0f,
            vignette: Float = 0f,
        ) = ColorGrade(
            preset = preset,
            brightness = brightness,
            contrast = contrast,
            temperature = temperature + warmthPlaceholder,
            saturation = saturation,
            sharpness = sharpness,
            vignette = vignette,
        )
    }
}

@Serializable
data class SpeedPoint(val normalizedTime: Float, val speed: Float) // t in 0..1, speed in 0.1..10.0

@Serializable
enum class SpeedCurvePreset(val label: String) {
    NORMAL("Normal"),
    MONTAGE("Montage"),
    HERO("Hero Ramp"),
    BULLET("Bullet"),
    JUMP_CUT("Jump Cut"),
    FLASH_IN("Flash In"),
    FLASH_OUT("Flash Out"),
    CUSTOM("Custom"),
}

@Serializable
data class SpeedConfig(
    val constantSpeed: Float = 1.0f, // 0.1..10.0
    val curvePreset: SpeedCurvePreset = SpeedCurvePreset.NORMAL,
    val curvePoints: List<SpeedPoint> = emptyList(),
    val preservePitch: Boolean = true,
    val reversed: Boolean = false,
)

@Serializable
enum class TransitionType(val label: String) {
    NONE("None"),
    FADE("Fade"),
    DISSOLVE("Dissolve"),
    SLIDE_LEFT("Slide Left"),
    SLIDE_RIGHT("Slide Right"),
    SLIDE_UP("Slide Up"),
    SLIDE_DOWN("Slide Down"),
    ZOOM("Zoom"),
    BLUR("Blur"),
    FLASH("Flash"),
    ROTATION("Rotate"),
    PUSH("Push"),
    WIPE("Wipe"),
    CAMERA_PAN("Camera Pan"),
    GLITCH("Glitch"),
}

@Serializable
data class ClipTransition(
    val type: TransitionType = TransitionType.NONE,
    val durationMs: Long = 500L,
)

@Serializable
enum class EffectType(val label: String) {
    GAUSSIAN_BLUR("Gaussian Blur"),
    MOTION_BLUR("Motion Blur"),
    GLITCH("Glitch"),
    RGB_SPLIT("RGB Separation"),
    FILM_GRAIN("Film Grain"),
    SHARPEN("Sharpen"),
    GLOW("Glow"),
    VIGNETTE("Vignette"),
    PIXELATE("Pixelation"),
    LIGHT_LEAK("Light Leak"),
    CAMERA_SHAKE("Camera Shake"),
    FLASH("Flash"),
    MIRROR("Mirror"),
    ZOOM_PULSE("Zoom Pulse"),
    NOISE("Noise"),
}

@Serializable
data class ClipEffect(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: EffectType,
    val intensity: Float = 0.5f, // 0..1
    val startOffsetMs: Long = 0L,
    val durationMs: Long = 0L,   // 0 = whole clip
)

@Serializable
enum class KeyframeProperty(val label: String) {
    POS_X("Position X"),
    POS_Y("Position Y"),
    SCALE("Scale"),
    ROTATION("Rotation"),
    OPACITY("Opacity"),
    VOLUME("Volume"),
    CROP_ZOOM("Crop Zoom"),
    EFFECT_INTENSITY("Effect Intensity"),
}

@Serializable
enum class EasingType(val label: String) {
    LINEAR("Linear"),
    EASE_IN("Ease In"),
    EASE_OUT("Ease Out"),
    SMOOTH("Smooth"),
}

@Serializable
data class Keyframe(
    val timeOffsetMs: Long,
    val value: Float,
    val easing: EasingType = EasingType.SMOOTH,
)

@Serializable
data class KeyframeTrack(
    val property: KeyframeProperty,
    val keyframes: List<Keyframe> = emptyList(),
)

@Serializable
enum class TextAnimation(val label: String) {
    NONE("None"),
    FADE("Fade In/Out"),
    SLIDE("Slide"),
    BOUNCE("Bounce"),
    TYPEWRITER("Typewriter"),
    ZOOM("Zoom"),
    ROTATE("Rotate"),
    POP("Pop"),
    BLUR_REVEAL("Blur Reveal"),
    CHARACTER("Character Wave"),
}

@Serializable
enum class TypographyPreset(val label: String, val fontFamily: String, val defaultSizeSp: Float, val bold: Boolean, val letterSpacing: Float, val colorHex: Long, val bgHex: Long?, val shadow: Boolean) {
    WHATSAPP_STATUS("WhatsApp Status", "sans", 30f, true, 0.5f, 0xFFFFFFFFL, 0x99000000L, true),
    BUSINESS_AD("Business Ad", "sans", 34f, true, 1.5f, 0xFFFFD600L, 0xCC111111L, true),
    PRODUCT_SHOWCASE("Product Showcase", "serif", 28f, true, 1.2f, 0xFFFFFFFFL, null, true),
    FURNITURE_LUXURY("Furniture Marketing", "serif", 32f, false, 2.5f, 0xFFF5E6C8L, 0x88241C14L, true),
    CINEMATIC("Cinematic", "sans", 24f, false, 4.0f, 0xFFFFFFFFL, null, true),
    MOTIVATIONAL("Motivational", "sans", 36f, true, 0.2f, 0xFF21C063L, 0xAA0B1014L, true),
    SOCIAL_REEL("Social Reel", "mono", 28f, true, 1.0f, 0xFFFFFFFFL, 0xCCFF3D71L, false),
}

@Serializable
enum class TextAlignMode(val label: String) { LEFT("Left"), CENTER("Center"), RIGHT("Right") }

@Serializable
data class TextLayerSpec(
    val text: String = "Tap to edit",
    val fontFamily: String = "sans", // sans | serif | mono
    val fontSizeSp: Float = 28f,
    val bold: Boolean = true,
    val italic: Boolean = false,
    val letterSpacing: Float = 0f,
    val lineSpacing: Float = 1.15f,
    val alignment: TextAlignMode = TextAlignMode.CENTER,
    val colorHex: Long = 0xFFFFFFFFL,
    val gradientEnabled: Boolean = false,
    val gradientEndHex: Long = 0xFF21C063L,
    val backgroundHex: Long? = null,
    val borderColorHex: Long? = null,
    val borderWidthPx: Float = 0f,
    val shadowEnabled: Boolean = true,
    val animation: TextAnimation = TextAnimation.NONE,
    val animationDurationMs: Long = 700L,
    val preset: TypographyPreset? = null,
)

@Serializable
data class AudioConfig(
    val volume: Float = 1.0f,       // 0..2
    val muted: Boolean = false,
    val fadeInMs: Long = 0L,
    val fadeOutMs: Long = 0L,
    val eqLowDb: Float = 0f,        // -12..12
    val eqMidDb: Float = 0f,
    val eqHighDb: Float = 0f,
    val noiseReduction: Boolean = false,
    val duckUnderVoice: Boolean = false,
)

@Serializable
enum class BlendModeOption(val label: String) {
    NORMAL("Normal"),
    MULTIPLY("Multiply"),
    SCREEN("Screen"),
    OVERLAY("Overlay"),
    DARKEN("Darken"),
    LIGHTEN("Lighten"),
    ADD("Add"),
}

@Serializable
data class ChromaKeyConfig(
    val enabled: Boolean = false,
    val keyColorHex: Long = 0xFF00FF00L,
    val strength: Float = 0.35f,  // 0..1
    val feather: Float = 0.15f,   // 0..1
    val spillReduction: Float = 0.3f,
)

@Serializable
data class OverlayConfig(
    val blendMode: BlendModeOption = BlendModeOption.NORMAL,
    val chromaKey: ChromaKeyConfig = ChromaKeyConfig(),
)

@Serializable
data class SubtitleEntry(
    val id: String = UUID.randomUUID().toString().take(8),
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val styleColorHex: Long = 0xFFFFFFFFL,
    val backgroundHex: Long = 0xAA000000L,
    val fontSizeSp: Float = 18f,
)

@Serializable
data class TimelineClip(
    val id: String = UUID.randomUUID().toString().take(8),
    val trackId: String,
    val mediaUri: String? = null,
    val label: String = "Clip",
    val isVideo: Boolean = false,
    val isImage: Boolean = false,
    val isAudio: Boolean = false,
    val isFreezeFrame: Boolean = false,
    val timelineStartMs: Long = 0L,
    val sourceInMs: Long = 0L,
    val sourceOutMs: Long = 5000L,
    val sourceDurationMs: Long = 5000L,
    val mediaWidth: Int = 0,
    val mediaHeight: Int = 0,
    val fileSizeBytes: Long = 0L,
    val mimeType: String? = null,
    val transform: ClipTransform = ClipTransform(),
    val colorGrade: ColorGrade = ColorGrade(),
    val speed: SpeedConfig = SpeedConfig(),
    val audio: AudioConfig = AudioConfig(),
    val transitionIn: ClipTransition = ClipTransition(),
    val effects: List<ClipEffect> = emptyList(),
    val keyframes: List<KeyframeTrack> = emptyList(),
    val textSpec: TextLayerSpec? = null,
    val overlay: OverlayConfig = OverlayConfig(),
    val stickerGlyph: String? = null,
    val audioDetached: Boolean = false,
    val waveformPeaks: List<Float> = emptyList(),
) {
    /** Timeline duration in milliseconds accounting for source range and speed multiplier. */
    val timelineDurationMs: Long
        get() {
            val raw = (sourceOutMs - sourceInMs).coerceAtLeast(100L)
            val spd = if (speed.curvePreset != SpeedCurvePreset.NORMAL && speed.curvePoints.isNotEmpty()) {
                speed.curvePoints.map { it.speed }.average().toFloat().coerceIn(0.1f, 10f)
            } else {
                speed.constantSpeed.coerceIn(0.1f, 10f)
            }
            return (raw / spd).toLong().coerceAtLeast(100L)
        }

    val timelineEndMs: Long get() = timelineStartMs + timelineDurationMs
}

@Serializable
data class StudioTrack(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: StudioTrackType,
    val name: String,
    val muted: Boolean = false,
    val hidden: Boolean = false,
    val locked: Boolean = false,
)

@Serializable
enum class VideoCodecOption(val label: String, val mimeType: String) {
    H264("H.264 / AVC (Best compatibility)", "video/avc"),
    H265("H.265 / HEVC (Smaller files)", "video/hevc"),
}

@Serializable
enum class ResolutionPreset(val label: String, val shortSide: Int) {
    ORIGINAL("Original", 0),
    P480("480p SD", 480),
    P720("720p HD", 720),
    P1080("1080p Full HD", 1080),
    P1440("1440p QHD", 1440),
    P4K("4K UHD", 2160),
    CUSTOM("Custom", -1),
}

@Serializable
enum class ExportPreset(val label: String, val description: String) {
    SMALL("Small size", "Compact bitrate for limited storage & fast sharing"),
    BALANCED("Balanced", "Clean visual quality with reasonable file size"),
    HIGH("High quality", "Higher bitrate with minimal compression artifacts"),
    MAXIMUM("Maximum quality", "Preserves source resolution with high bitrate"),
    CUSTOM("Custom", "Manually control resolution, FPS, codec & bitrate"),
}

@Serializable
data class ExportConfig(
    val preset: ExportPreset = ExportPreset.HIGH,
    val resolution: ResolutionPreset = ResolutionPreset.P1080,
    val customWidth: Int = 1080,
    val customHeight: Int = 1920,
    val fps: Int = 30, // 0 = Original, 24, 25, 30, 50, 60
    val codec: VideoCodecOption = VideoCodecOption.H264,
    val videoBitrateMbps: Float = 14f,
    val audioBitrateKbps: Int = 192,
    val hardwareAcceleration: Boolean = true,
    val saveToGallery: Boolean = true,
    val whatsappStatusCopy: Boolean = false,
    val imageFormat: String = "JPEG", // JPEG | PNG | WEBP (for photo projects)
    val imageQuality: Int = 92,
)

@Serializable
data class ExportRecord(
    val id: String = UUID.randomUUID().toString().take(8),
    val projectId: String,
    val projectName: String,
    val outputPath: String,
    val galleryUri: String? = null,
    val width: Int,
    val height: Int,
    val fps: Int,
    val codec: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val createdAtMs: Long = System.currentTimeMillis(),
    val isPhoto: Boolean = false,
    val isFavorite: Boolean = false,
)

@Serializable
data class StudioProject(
    val id: String = UUID.randomUUID().toString().take(12),
    val name: String = "Untitled Project",
    val type: StudioProjectType = StudioProjectType.VIDEO,
    val aspectRatio: AspectRatioPreset = AspectRatioPreset.PORTRAIT_9_16,
    val customCanvasWidth: Int = 1080,
    val customCanvasHeight: Int = 1920,
    val fps: Int = 30,
    val background: CanvasBackground = CanvasBackground(),
    val tracks: List<StudioTrack> = defaultTracks(type),
    val clips: List<TimelineClip> = emptyList(),
    val subtitles: List<SubtitleEntry> = emptyList(),
    val exportConfig: ExportConfig = ExportConfig(),
    val thumbnailPath: String? = null,
    val isDraft: Boolean = true,
    val isFavorite: Boolean = false,
    val crashDirty: Boolean = false,
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis(),
) {
    val canvasWidth: Int
        get() = when (aspectRatio) {
            AspectRatioPreset.CUSTOM, AspectRatioPreset.ORIGINAL -> customCanvasWidth.coerceAtLeast(160)
            else -> aspectRatio.width
        }

    val canvasHeight: Int
        get() = when (aspectRatio) {
            AspectRatioPreset.CUSTOM, AspectRatioPreset.ORIGINAL -> customCanvasHeight.coerceAtLeast(160)
            else -> aspectRatio.height
        }

    val totalDurationMs: Long
        get() = maxOf(
            clips.maxOfOrNull { it.timelineEndMs } ?: 0L,
            subtitles.maxOfOrNull { it.endMs } ?: 0L,
        )

    companion object {
        fun defaultTracks(type: StudioProjectType): List<StudioTrack> = when (type) {
            StudioProjectType.PHOTO -> listOf(
                StudioTrack(id = "trk_img", type = StudioTrackType.IMAGE, name = "Photo"),
                StudioTrack(id = "trk_txt", type = StudioTrackType.TEXT, name = "Text"),
                StudioTrack(id = "trk_ovl", type = StudioTrackType.OVERLAY, name = "Overlay"),
            )
            else -> listOf(
                StudioTrack(id = "trk_vid", type = StudioTrackType.VIDEO, name = "Main"),
                StudioTrack(id = "trk_ovl", type = StudioTrackType.OVERLAY, name = "Overlay"),
                StudioTrack(id = "trk_txt", type = StudioTrackType.TEXT, name = "Text"),
                StudioTrack(id = "trk_stk", type = StudioTrackType.STICKER, name = "Sticker"),
                StudioTrack(id = "trk_fx", type = StudioTrackType.EFFECT, name = "Effect"),
                StudioTrack(id = "trk_adj", type = StudioTrackType.ADJUSTMENT, name = "Adjust"),
                StudioTrack(id = "trk_aud", type = StudioTrackType.AUDIO, name = "Audio"),
            )
        }
    }
}
