package com.whatnext.android.studio.engine

import com.whatnext.android.studio.model.*
import java.util.UUID

/**
 * Pure non-destructive timeline manipulation engine + Undo/Redo history stack.
 * All editing operations return new [StudioProject] instances without mutating source files.
 */
object TimelineEngine {

    /** Generic bounded undo/redo stack for non-destructive [StudioProject] snapshots. */
    class UndoRedoStack<T>(private val maxSize: Int = 40) {
        private val undo = ArrayDeque<T>()
        private val redo = ArrayDeque<T>()

        val canUndo: Boolean get() = undo.isNotEmpty()
        val canRedo: Boolean get() = redo.isNotEmpty()

        fun push(previousState: T) {
            if (undo.size >= maxSize) undo.removeFirst()
            undo.addLast(previousState)
            redo.clear()
        }

        fun undo(current: T): T? {
            if (undo.isEmpty()) return null
            redo.addLast(current)
            return undo.removeLast()
        }

        fun redo(current: T): T? {
            if (redo.isEmpty()) return null
            undo.addLast(current)
            return redo.removeLast()
        }

        fun clear() {
            undo.clear()
            redo.clear()
        }
    }

    /** Appends a clip at the end of its track (or at [atMs] when specified). */
    fun addClip(project: StudioProject, clip: TimelineClip, atMs: Long? = null): StudioProject {
        val trackClips = project.clips.filter { it.trackId == clip.trackId }
        val start = atMs ?: (trackClips.maxOfOrNull { it.timelineEndMs } ?: 0L)
        val placed = clip.copy(timelineStartMs = start.coerceAtLeast(0L))
        return project.copy(clips = project.clips + placed, updatedAtMs = System.currentTimeMillis())
    }

    /** Trims a clip's source in/out points non-destructively (clamped to source bounds). */
    fun trimClip(project: StudioProject, clipId: String, newSourceInMs: Long, newSourceOutMs: Long): StudioProject {
        val updated = project.clips.map { c ->
            if (c.id != clipId) c
            else {
                val safeIn = newSourceInMs.coerceIn(0L, (c.sourceDurationMs - 100L).coerceAtLeast(0L))
                val safeOut = newSourceOutMs.coerceIn(safeIn + 100L, c.sourceDurationMs.coerceAtLeast(safeIn + 100L))
                c.copy(sourceInMs = safeIn, sourceOutMs = safeOut)
            }
        }
        return project.copy(clips = updated, updatedAtMs = System.currentTimeMillis())
    }

    /** Moves a clip along its timeline (and optionally onto another track). */
    fun moveClip(project: StudioProject, clipId: String, newStartMs: Long, newTrackId: String? = null): StudioProject {
        val updated = project.clips.map { c ->
            if (c.id != clipId) c
            else c.copy(
                timelineStartMs = newStartMs.coerceAtLeast(0L),
                trackId = newTrackId ?: c.trackId,
            )
        }
        return project.copy(clips = updated, updatedAtMs = System.currentTimeMillis())
    }

    /** Splits the target clip at [splitAtTimelineMs] into two independent non-destructive segments. */
    fun splitClip(project: StudioProject, clipId: String, splitAtTimelineMs: Long): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        if (splitAtTimelineMs <= target.timelineStartMs + 100L || splitAtTimelineMs >= target.timelineEndMs - 100L) {
            return project
        }
        val offsetTimeline = splitAtTimelineMs - target.timelineStartMs
        val spd = target.speed.constantSpeed.coerceIn(0.1f, 10f)
        val sourceSplit = (target.sourceInMs + (offsetTimeline * spd).toLong()).coerceIn(target.sourceInMs + 100L, target.sourceOutMs - 100L)
        val left = target.copy(sourceOutMs = sourceSplit)
        val right = target.copy(
            id = UUID.randomUUID().toString().take(8),
            timelineStartMs = splitAtTimelineMs,
            sourceInMs = sourceSplit,
            transitionIn = ClipTransition(TransitionType.NONE, 0L),
        )
        val next = project.clips.flatMap { c -> if (c.id == clipId) listOf(left, right) else listOf(c) }
        return project.copy(clips = next, updatedAtMs = System.currentTimeMillis())
    }

    /** Deletes a clip and optionally ripples subsequent clips on the same track left. */
    fun deleteClip(project: StudioProject, clipId: String, ripple: Boolean = false): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        val gap = target.timelineDurationMs
        val remaining = project.clips.filterNot { it.id == clipId }.map { c ->
            if (ripple && c.trackId == target.trackId && c.timelineStartMs >= target.timelineEndMs) {
                c.copy(timelineStartMs = (c.timelineStartMs - gap).coerceAtLeast(0L))
            } else c
        }
        return project.copy(clips = remaining, updatedAtMs = System.currentTimeMillis())
    }

    /** Duplicates a clip immediately after itself on the same track. */
    fun duplicateClip(project: StudioProject, clipId: String): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        val copy = target.copy(
            id = UUID.randomUUID().toString().take(8),
            timelineStartMs = target.timelineEndMs,
            label = "${target.label} (copy)",
        )
        return project.copy(clips = project.clips + copy, updatedAtMs = System.currentTimeMillis())
    }

    /** Merges two adjacent clips from the same source URI on the same track back into one clip. */
    fun mergeWithNextClip(project: StudioProject, clipId: String): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        val next = project.clips
            .filter { it.trackId == target.trackId && it.id != target.id && it.timelineStartMs >= target.timelineStartMs }
            .minByOrNull { it.timelineStartMs }
            ?: return project
        val combinedOut = maxOf(target.sourceOutMs, next.sourceOutMs)
        val merged = target.copy(
            sourceInMs = minOf(target.sourceInMs, next.sourceInMs),
            sourceOutMs = combinedOut,
            sourceDurationMs = maxOf(target.sourceDurationMs, next.sourceDurationMs, combinedOut),
        )
        val result = project.clips.filterNot { it.id == next.id }.map { if (it.id == target.id) merged else it }
        return project.copy(clips = result, updatedAtMs = System.currentTimeMillis())
    }

    /** Inserts a 2-second freeze-frame clip at [atTimelineMs]. */
    fun insertFreezeFrame(project: StudioProject, clipId: String, atTimelineMs: Long, freezeDurationMs: Long = 2000L): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        val frameClip = target.copy(
            id = UUID.randomUUID().toString().take(8),
            label = "Freeze frame",
            isFreezeFrame = true,
            isVideo = false,
            isImage = true,
            timelineStartMs = atTimelineMs.coerceAtLeast(target.timelineStartMs),
            sourceInMs = 0L,
            sourceOutMs = freezeDurationMs,
            sourceDurationMs = freezeDurationMs,
            speed = SpeedConfig(),
        )
        return addClip(project, frameClip, atMs = frameClip.timelineStartMs)
    }

    /** Detaches audio from a video clip onto the audio track and mutes the original video clip. */
    fun detachAudio(project: StudioProject, clipId: String): StudioProject {
        val target = project.clips.firstOrNull { it.id == clipId } ?: return project
        if (!target.isVideo || target.audioDetached) return project
        val audioTrackId = project.tracks.firstOrNull { it.type == StudioTrackType.AUDIO }?.id ?: return project
        val detachedClip = TimelineClip(
            id = UUID.randomUUID().toString().take(8),
            trackId = audioTrackId,
            mediaUri = target.mediaUri,
            label = "Audio • ${target.label}",
            isAudio = true,
            timelineStartMs = target.timelineStartMs,
            sourceInMs = target.sourceInMs,
            sourceOutMs = target.sourceOutMs,
            sourceDurationMs = target.sourceDurationMs,
            speed = target.speed,
            audio = target.audio.copy(muted = false),
            waveformPeaks = target.waveformPeaks.ifEmpty { List(36) { idx -> 0.2f + ((idx * 37) % 80) / 100f } },
        )
        val mutedVideo = target.copy(audioDetached = true, audio = target.audio.copy(muted = true))
        val updatedClips = project.clips.map { if (it.id == target.id) mutedVideo else it } + detachedClip
        return project.copy(clips = updatedClips, updatedAtMs = System.currentTimeMillis())
    }

    /** Replaces the media source of an existing clip while keeping its timing/transform/effects. */
    fun replaceClipMedia(
        project: StudioProject,
        clipId: String,
        newUri: String,
        newLabel: String,
        newDurationMs: Long,
        newWidth: Int = 0,
        newHeight: Int = 0,
    ): StudioProject {
        val updated = project.clips.map { c ->
            if (c.id != clipId) c
            else c.copy(
                mediaUri = newUri,
                label = newLabel,
                sourceInMs = 0L,
                sourceOutMs = newDurationMs.coerceAtLeast(500L),
                sourceDurationMs = newDurationMs.coerceAtLeast(500L),
                mediaWidth = newWidth,
                mediaHeight = newHeight,
            )
        }
        return project.copy(clips = updated, updatedAtMs = System.currentTimeMillis())
    }

    /** Updates a single clip via transform lambda. */
    fun updateClip(project: StudioProject, clipId: String, fn: (TimelineClip) -> TimelineClip): StudioProject =
        project.copy(
            clips = project.clips.map { if (it.id == clipId) fn(it) else it },
            updatedAtMs = System.currentTimeMillis(),
        )

    /** Applies a color grade across all visual (video/image) clips. */
    fun applyColorGradeToAll(project: StudioProject, grade: ColorGrade): StudioProject =
        project.copy(
            clips = project.clips.map { c ->
                if (c.isVideo || c.isImage) c.copy(colorGrade = grade) else c
            },
            updatedAtMs = System.currentTimeMillis(),
        )

    /** Compacts clips on a track sequentially with zero gaps. */
    fun rippleCompactTrack(project: StudioProject, trackId: String): StudioProject {
        val ordered = project.clips.filter { it.trackId == trackId }.sortedBy { it.timelineStartMs }
        var cursor = 0L
        val relocated = HashMap<String, Long>()
        ordered.forEach { c ->
            relocated[c.id] = cursor
            cursor += c.timelineDurationMs
        }
        return project.copy(
            clips = project.clips.map { c -> relocated[c.id]?.let { c.copy(timelineStartMs = it) } ?: c },
            updatedAtMs = System.currentTimeMillis(),
        )
    }

    /** Calculates aspect-ratio-fitted target dimensions preserving orientation and even H.264 alignment. */
    fun fitDimensions(srcW: Int, srcH: Int, targetShortSide: Int): Pair<Int, Int> {
        if (srcW <= 0 || srcH <= 0) return 1080 to 1920
        if (targetShortSide <= 0) return makeEven(srcW) to makeEven(srcH)
        val landscape = srcW >= srcH
        val ratio = if (landscape) srcW.toFloat() / srcH.toFloat() else srcH.toFloat() / srcW.toFloat()
        return if (landscape) {
            makeEven((targetShortSide * ratio).toInt()) to makeEven(targetShortSide)
        } else {
            makeEven(targetShortSide) to makeEven((targetShortSide * ratio).toInt())
        }
    }

    fun makeEven(value: Int): Int = ((value.coerceAtLeast(160) + 1) / 2) * 2
}
