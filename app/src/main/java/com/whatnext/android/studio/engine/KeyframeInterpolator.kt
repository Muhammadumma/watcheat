package com.whatnext.android.studio.engine

import com.whatnext.android.studio.model.*
import kotlin.math.pow

/**
 * Pure keyframe interpolation engine supporting Linear, Ease-In, Ease-Out, and Smooth (cubic)
 * curves across position, scale, rotation, opacity, crop, volume, and effect intensity.
 */
object KeyframeInterpolator {
    fun ease(t: Float, easing: EasingType): Float {
        val x = t.coerceIn(0f, 1f)
        return when (easing) {
            EasingType.LINEAR -> x
            EasingType.EASE_IN -> x.pow(2.2f)
            EasingType.EASE_OUT -> 1f - (1f - x).pow(2.2f)
            EasingType.SMOOTH -> x * x * (3f - 2f * x) // smoothstep
        }
    }

    /** Evaluates a keyframe property on [clip] at [localTimeMs] (relative to clip start). */
    fun evaluate(clip: TimelineClip, property: KeyframeProperty, localTimeMs: Long, fallback: Float): Float {
        val track = clip.keyframes.firstOrNull { it.property == property } ?: return fallback
        val frames = track.keyframes.sortedBy { it.timeOffsetMs }
        if (frames.isEmpty()) return fallback
        if (localTimeMs <= frames.first().timeOffsetMs) return frames.first().value
        if (localTimeMs >= frames.last().timeOffsetMs) return frames.last().value

        for (i in 0 until frames.lastIndex) {
            val a = frames[i]
            val b = frames[i + 1]
            if (localTimeMs in a.timeOffsetMs..b.timeOffsetMs) {
                val span = (b.timeOffsetMs - a.timeOffsetMs).coerceAtLeast(1L).toFloat()
                val rawT = (localTimeMs - a.timeOffsetMs).toFloat() / span
                val eased = ease(rawT, b.easing)
                return a.value + (b.value - a.value) * eased
            }
        }
        return fallback
    }

    /** Resolves an animated [ClipTransform] at [localTimeMs]. */
    fun evaluateTransform(clip: TimelineClip, localTimeMs: Long): ClipTransform {
        val base = clip.transform
        return base.copy(
            posX = evaluate(clip, KeyframeProperty.POS_X, localTimeMs, base.posX),
            posY = evaluate(clip, KeyframeProperty.POS_Y, localTimeMs, base.posY),
            scale = evaluate(clip, KeyframeProperty.SCALE, localTimeMs, base.scale).coerceAtLeast(0.05f),
            rotationDeg = evaluate(clip, KeyframeProperty.ROTATION, localTimeMs, base.rotationDeg),
            opacity = evaluate(clip, KeyframeProperty.OPACITY, localTimeMs, base.opacity).coerceIn(0f, 1f),
        )
    }

    /** Adds or updates a keyframe at [timeOffsetMs] for [property]. */
    fun setKeyframe(
        clip: TimelineClip,
        property: KeyframeProperty,
        timeOffsetMs: Long,
        value: Float,
        easing: EasingType = EasingType.SMOOTH,
    ): TimelineClip {
        val existingTrack = clip.keyframes.firstOrNull { it.property == property }
        val newFrame = Keyframe(timeOffsetMs.coerceIn(0L, clip.timelineDurationMs), value, easing)
        val updatedFrames = if (existingTrack == null) {
            listOf(newFrame)
        } else {
            (existingTrack.keyframes.filterNot { kotlin.math.abs(it.timeOffsetMs - newFrame.timeOffsetMs) < 40L } + newFrame)
                .sortedBy { it.timeOffsetMs }
        }
        val newTrack = KeyframeTrack(property, updatedFrames)
        val others = clip.keyframes.filterNot { it.property == property }
        return clip.copy(keyframes = others + newTrack)
    }

    /** Removes a keyframe near [timeOffsetMs] for [property]. */
    fun removeKeyframe(clip: TimelineClip, property: KeyframeProperty, timeOffsetMs: Long): TimelineClip {
        val updated = clip.keyframes.mapNotNull { track ->
            if (track.property != property) track
            else {
                val kept = track.keyframes.filterNot { kotlin.math.abs(it.timeOffsetMs - timeOffsetMs) < 50L }
                if (kept.isEmpty()) null else track.copy(keyframes = kept)
            }
        }
        return clip.copy(keyframes = updated)
    }
}
