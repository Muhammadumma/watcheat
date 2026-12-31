package com.whatnext.android.studio.engine

import com.whatnext.android.studio.model.SpeedConfig
import com.whatnext.android.studio.model.SpeedCurvePreset
import com.whatnext.android.studio.model.SpeedPoint

/** Evaluates constant and variable multi-point speed curve ramps. */
object SpeedCurveEngine {
    fun presetPoints(preset: SpeedCurvePreset): List<SpeedPoint> = when (preset) {
        SpeedCurvePreset.NORMAL -> emptyList()
        SpeedCurvePreset.MONTAGE -> listOf(
            SpeedPoint(0f, 1.0f), SpeedPoint(0.25f, 3.0f), SpeedPoint(0.5f, 0.5f),
            SpeedPoint(0.75f, 3.5f), SpeedPoint(1.0f, 1.0f),
        )
        SpeedCurvePreset.HERO -> listOf(
            SpeedPoint(0f, 1.0f), SpeedPoint(0.35f, 2.5f), SpeedPoint(0.55f, 0.4f),
            SpeedPoint(0.75f, 2.5f), SpeedPoint(1.0f, 1.0f),
        )
        SpeedCurvePreset.BULLET -> listOf(
            SpeedPoint(0f, 4.0f), SpeedPoint(0.3f, 0.35f), SpeedPoint(0.7f, 0.35f), SpeedPoint(1.0f, 4.0f),
        )
        SpeedCurvePreset.JUMP_CUT -> listOf(
            SpeedPoint(0f, 1.0f), SpeedPoint(0.2f, 5.0f), SpeedPoint(0.4f, 1.0f),
            SpeedPoint(0.6f, 5.0f), SpeedPoint(0.8f, 1.0f), SpeedPoint(1.0f, 3.0f),
        )
        SpeedCurvePreset.FLASH_IN -> listOf(
            SpeedPoint(0f, 4.0f), SpeedPoint(0.45f, 1.0f), SpeedPoint(1.0f, 1.0f),
        )
        SpeedCurvePreset.FLASH_OUT -> listOf(
            SpeedPoint(0f, 1.0f), SpeedPoint(0.55f, 1.0f), SpeedPoint(1.0f, 4.0f),
        )
        SpeedCurvePreset.CUSTOM -> listOf(
            SpeedPoint(0f, 1.0f), SpeedPoint(0.5f, 1.5f), SpeedPoint(1.0f, 1.0f),
        )
    }

    /** Instantaneous speed multiplier at normalized timeline position [t] (0..1). */
    fun speedAt(config: SpeedConfig, t: Float): Float {
        val pts = config.curvePoints.sortedBy { it.normalizedTime }
        if (config.curvePreset == SpeedCurvePreset.NORMAL || pts.size < 2) {
            return config.constantSpeed.coerceIn(0.1f, 10f)
        }
        val clamped = t.coerceIn(0f, 1f)
        if (clamped <= pts.first().normalizedTime) return pts.first().speed.coerceIn(0.1f, 10f)
        if (clamped >= pts.last().normalizedTime) return pts.last().speed.coerceIn(0.1f, 10f)
        for (i in 0 until pts.lastIndex) {
            val a = pts[i]
            val b = pts[i + 1]
            if (clamped in a.normalizedTime..b.normalizedTime) {
                val span = (b.normalizedTime - a.normalizedTime).coerceAtLeast(0.0001f)
                val f = (clamped - a.normalizedTime) / span
                val smooth = f * f * (3f - 2f * f)
                return (a.speed + (b.speed - a.speed) * smooth).coerceIn(0.1f, 10f)
            }
        }
        return config.constantSpeed.coerceIn(0.1f, 10f)
    }

    /** Integrates the curve numerically to compute effective output duration from [sourceDurationMs]. */
    fun effectiveDurationMs(sourceDurationMs: Long, config: SpeedConfig, steps: Int = 64): Long {
        if (sourceDurationMs <= 0L) return 0L
        if (config.curvePreset == SpeedCurvePreset.NORMAL || config.curvePoints.size < 2) {
            return (sourceDurationMs / config.constantSpeed.coerceIn(0.1f, 10f)).toLong().coerceAtLeast(100L)
        }
        var totalSec = 0.0
        val srcDt = (sourceDurationMs / 1000.0) / steps
        for (i in 0 until steps) {
            val t = (i + 0.5f) / steps.toFloat()
            totalSec += srcDt / speedAt(config, t).toDouble()
        }
        return (totalSec * 1000.0).toLong().coerceAtLeast(100L)
    }

    /** Maps a normalized playback position on the clip back to source offset in milliseconds. */
    fun mapToSourceOffsetMs(clipDurationMs: Long, sourceDurationMs: Long, localTimeMs: Long, config: SpeedConfig): Long {
        if (clipDurationMs <= 0L || sourceDurationMs <= 0L) return 0L
        val rawNorm = (localTimeMs.toFloat() / clipDurationMs.toFloat()).coerceIn(0f, 1f)
        val effectiveNorm = if (config.reversed) 1f - rawNorm else rawNorm
        if (config.curvePreset == SpeedCurvePreset.NORMAL || config.curvePoints.size < 2) {
            return (effectiveNorm * sourceDurationMs).toLong().coerceIn(0L, sourceDurationMs)
        }
        val steps = 40
        var acc = 0f
        val weights = FloatArray(steps) { idx -> speedAt(config, (idx + 0.5f) / steps) }
        val totalW = weights.sum().coerceAtLeast(0.001f)
        val targetStep = (effectiveNorm * steps).toInt().coerceIn(0, steps - 1)
        for (i in 0..targetStep) acc += weights[i]
        return ((acc / totalW) * sourceDurationMs).toLong().coerceIn(0L, sourceDurationMs)
    }
}
