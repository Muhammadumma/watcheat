package com.whatnext.android.studio.ui

import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.whatnext.android.notifications.PLifeNotificationManager
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.engine.*
import com.whatnext.android.studio.model.*
import com.whatnext.android.tools.SmartMediaToolsEngine
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.components.rememberFileBitmap
import com.whatnext.android.ui.theme.LocalWhatNextColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

private enum class EditorToolTab(val label: String) {
    EDIT("Edit"),
    SPEED("Speed"),
    TEXT("Text"),
    KEYFRAMES("Keys"),
    TRANSITIONS("Trans"),
    COLOR("Color"),
    EFFECTS("FX"),
    AUDIO("Audio"),
    CAPTIONS("SRT"),
    OVERLAY("Overlay"),
    CANVAS("Canvas"),
}

/**
 * CapCut-inspired mobile multitrack Video Editing Workspace.
 * Non-destructive editing over [StudioProject] with live Media3 ExoPlayer preview,
 * animated text/keyframe/subtitle overlay rendering, pinch-to-zoom timeline, undo/redo,
 * autosave, voice-over recording, SRT import/export, and real Media3 MP4 export.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoEditorScreen(
    initialProject: StudioProject,
    onBack: () -> Unit,
    onSaveProject: (StudioProject) -> Unit,
    onExportRecorded: (ExportRecord) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var project by remember(initialProject.id) { mutableStateOf(initialProject) }
    val history = remember(initialProject.id) { TimelineEngine.UndoRedoStack<StudioProject>(40) }
    var selectedClipId by remember(initialProject.id) { mutableStateOf(initialProject.clips.firstOrNull()?.id) }
    var playheadMs by remember(initialProject.id) { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var fullscreenPreview by remember { mutableStateOf(false) }
    var pixelsPerSecond by remember { mutableFloatStateOf(46f) }
    var activeTool by remember { mutableStateOf(EditorToolTab.EDIT) }

    // Export state
    val renderPipeline = remember { StudioRenderPipeline(context) }
    var showExportSheet by remember { mutableStateOf(false) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableIntStateOf(0) }
    var exportError by remember { mutableStateOf<String?>(null) }
    var completedExport by remember { mutableStateOf<ExportRecord?>(null) }

    // Voice-over recording state
    var isRecordingVo by remember { mutableStateOf(false) }
    var recorderRef by remember { mutableStateOf<MediaRecorder?>(null) }
    var currentVoFile by remember { mutableStateOf<File?>(null) }

    // Dialog states
    var showTextDialog by remember { mutableStateOf(false) }
    var showCaptionDialog by remember { mutableStateOf(false) }
    var showStickerDialog by remember { mutableStateOf(false) }
    var showKeyframeDialog by remember { mutableStateOf(false) }
    var showProjectNameDialog by remember { mutableStateOf(false) }
    var showLeaveConfirm by remember { mutableStateOf(false) }
    var hasEdits by remember { mutableStateOf(false) }

    val selectedClip = project.clips.firstOrNull { it.id == selectedClipId }
    val totalDurationMs = project.totalDurationMs.coerceAtLeast(1000L)

    fun mutate(next: StudioProject) {
        history.push(project)
        hasEdits = true
        project = next.copy(crashDirty = true, updatedAtMs = System.currentTimeMillis())
    }

    BackHandler {
        when {
            fullscreenPreview -> fullscreenPreview = false
            showExportSheet && !isExporting -> showExportSheet = false
            showTextDialog -> showTextDialog = false
            showCaptionDialog -> showCaptionDialog = false
            showStickerDialog -> showStickerDialog = false
            showKeyframeDialog -> showKeyframeDialog = false
            hasEdits || isExporting -> showLeaveConfirm = true
            else -> {
                onSaveProject(project.copy(crashDirty = false))
                onBack()
            }
        }
    }

    // Autosave project every 2s after edits
    LaunchedEffect(project) {
        delay(2000L)
        onSaveProject(project)
    }

    DisposableEffect(Unit) {
        onDispose {
            renderPipeline.cancel()
            runCatching { recorderRef?.release() }
            onSaveProject(project.copy(crashDirty = false))
        }
    }

    // Pickers (multi-media video/image, audio, SRT)
    val mediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        if (uris.isNotEmpty()) {
            var next = project
            val videoTrackId = next.tracks.firstOrNull { it.type == StudioTrackType.VIDEO }?.id ?: next.tracks.first().id
            uris.forEach { uri ->
                val info = SmartMediaToolsEngine.inspectMedia(context, uri.toString(), uri.lastPathSegment ?: "Media")
                val isVid = info.hasVideo || info.mimeType.startsWith("video/")
                val dur = if (isVid && info.durationMs > 0L) info.durationMs else 4000L
                val clip = TimelineClip(
                    trackId = videoTrackId,
                    mediaUri = uri.toString(),
                    label = info.fileName.take(18),
                    isVideo = isVid,
                    isImage = !isVid,
                    sourceInMs = 0L,
                    sourceOutMs = dur,
                    sourceDurationMs = dur,
                    mediaWidth = info.width,
                    mediaHeight = info.height,
                    fileSizeBytes = info.fileSizeBytes,
                    mimeType = info.mimeType,
                    waveformPeaks = if (info.hasAudio) List(28) { idx -> 0.25f + ((idx * 29) % 70) / 100f } else emptyList(),
                )
                next = TimelineEngine.addClip(next, clip)
            }
            mutate(next)
            selectedClipId = next.clips.lastOrNull()?.id
            onShowToast("Added ${uris.size} media clip(s)")
        }
    }

    val overlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val ovlTrackId = project.tracks.firstOrNull { it.type == StudioTrackType.OVERLAY }?.id ?: project.tracks.first().id
            val info = SmartMediaToolsEngine.inspectMedia(context, uri.toString(), "Overlay")
            val isVid = info.hasVideo || info.mimeType.startsWith("video/")
            val clip = TimelineClip(
                trackId = ovlTrackId,
                mediaUri = uri.toString(),
                label = "PiP Overlay",
                isVideo = isVid,
                isImage = !isVid,
                sourceOutMs = if (isVid && info.durationMs > 0L) info.durationMs else 4000L,
                sourceDurationMs = if (isVid && info.durationMs > 0L) info.durationMs else 4000L,
                transform = ClipTransform(scale = 0.45f, posX = 0.35f, posY = -0.35f),
            )
            val next = TimelineEngine.addClip(project, clip, atMs = playheadMs)
            mutate(next)
            selectedClipId = clip.id
            onShowToast("Overlay added")
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val audTrackId = project.tracks.firstOrNull { it.type == StudioTrackType.AUDIO }?.id ?: return@rememberLauncherForActivityResult
            val info = SmartMediaToolsEngine.inspectMedia(context, uri.toString(), uri.lastPathSegment ?: "Audio")
            val dur = info.durationMs.takeIf { it > 0L } ?: 10_000L
            val clip = TimelineClip(
                trackId = audTrackId,
                mediaUri = uri.toString(),
                label = info.fileName.take(18),
                isAudio = true,
                sourceOutMs = dur,
                sourceDurationMs = dur,
                waveformPeaks = List(36) { idx -> 0.2f + ((idx * 41) % 75) / 100f },
            )
            val next = TimelineEngine.addClip(project, clip, atMs = playheadMs)
            mutate(next)
            selectedClipId = clip.id
            onShowToast("Audio track added")
        }
    }

    val srtPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            runCatching {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                val parsed = SrtCodec.parse(raw)
                if (parsed.isNotEmpty()) {
                    mutate(project.copy(subtitles = project.subtitles + parsed))
                    onShowToast("Imported ${parsed.size} subtitle(s)")
                } else {
                    onShowToast("No valid SRT entries found")
                }
            }
        }
    }

    // Active video clip at playhead for live ExoPlayer preview
    val activeMainClip = project.clips
        .filter { it.isVideo || it.isImage }
        .firstOrNull { playheadMs in it.timelineStartMs until it.timelineEndMs }
        ?: project.clips.firstOrNull { it.isVideo || it.isImage }

    val exoPlayer = remember(activeMainClip?.id, activeMainClip?.mediaUri, activeMainClip?.isVideo) {
        if (activeMainClip != null && activeMainClip.isVideo && !activeMainClip.mediaUri.isNullOrBlank()) {
            ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(activeMainClip.mediaUri)))
                repeatMode = Player.REPEAT_MODE_OFF
                prepare()
                playWhenReady = false
            }
        } else null
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer?.release() }
    }

    // Sync playhead & speed to ExoPlayer
    LaunchedEffect(isPlaying, activeMainClip?.id, activeMainClip?.speed, activeMainClip?.audio) {
        exoPlayer?.let { p ->
            p.setPlaybackSpeed(activeMainClip?.speed?.constantSpeed?.coerceIn(0.25f, 4f) ?: 1f)
            p.volume = if (activeMainClip?.audio?.muted == true) 0f else (activeMainClip?.audio?.volume ?: 1f).coerceIn(0f, 1f)
            p.playWhenReady = isPlaying
        }
    }

    LaunchedEffect(isPlaying, totalDurationMs) {
        if (!isPlaying) return@LaunchedEffect
        val tick = 50L
        while (isPlaying) {
            delay(tick)
            val next = playheadMs + tick
            if (next >= totalDurationMs) {
                playheadMs = 0L
                isPlaying = false
                exoPlayer?.seekTo(0L)
            } else {
                playheadMs = next
                if (activeMainClip != null && exoPlayer != null) {
                    val local = (next - activeMainClip.timelineStartMs).coerceAtLeast(0L)
                    val targetSrc = SpeedCurveEngine.mapToSourceOffsetMs(
                        activeMainClip.timelineDurationMs,
                        activeMainClip.sourceOutMs - activeMainClip.sourceInMs,
                        local,
                        activeMainClip.speed,
                    ) + activeMainClip.sourceInMs
                    if (kotlin.math.abs(exoPlayer.currentPosition - targetSrc) > 350L) {
                        exoPlayer.seekTo(targetSrc)
                    }
                }
            }
        }
    }

    val activeTexts = project.clips.filter { it.textSpec != null && playheadMs in it.timelineStartMs..it.timelineEndMs }
    val activeStickers = project.clips.filter { !it.stickerGlyph.isNullOrBlank() && playheadMs in it.timelineStartMs..it.timelineEndMs }
    val activeSubtitle = project.subtitles.firstOrNull { playheadMs in it.startMs..it.endMs }
    val activeFx = project.clips.filter { it.effects.isNotEmpty() && playheadMs in it.timelineStartMs..it.timelineEndMs }

    val canvasRatio = (project.canvasWidth.toFloat() / project.canvasHeight.toFloat()).coerceIn(0.4f, 2.2f)

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0A0C0E))) {
        // Top Header Bar
        Row(
            modifier = Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = {
                if (hasEdits || isExporting) showLeaveConfirm = true
                else { onSaveProject(project.copy(crashDirty = false)); onBack() }
            }) {
                Icon(Icons.Filled.Close, contentDescription = "Close editor", tint = Color.White)
            }
            Text(
                project.name,
                color = Color.White,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).clickable { showProjectNameDialog = true }.padding(horizontal = 6.dp),
            )
            IconButton(enabled = history.canUndo, onClick = { history.undo(project)?.let { project = it } }) {
                Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo", tint = if (history.canUndo) Color.White else Color.Gray)
            }
            IconButton(enabled = history.canRedo, onClick = { history.redo(project)?.let { project = it } }) {
                Icon(Icons.AutoMirrored.Filled.Redo, contentDescription = "Redo", tint = if (history.canRedo) Color.White else Color.Gray)
            }
            Button(
                onClick = {
                    exportError = null
                    completedExport = null
                    showExportSheet = true
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.padding(end = 6.dp),
            ) {
                Text("Export", fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Preview Canvas
        Box(
            modifier = Modifier
                .weight(if (fullscreenPreview) 1f else 0.44f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val bgModifier = when (project.background.type) {
                BackgroundType.GRADIENT -> Modifier.background(
                    Brush.linearGradient(listOf(Color(project.background.colorHex.toInt()), Color(project.background.gradientEndHex.toInt()))),
                )
                else -> Modifier.background(Color(project.background.colorHex.toInt()))
            }

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(canvasRatio, matchHeightConstraintsFirst = true)
                    .clip(RoundedCornerShape(10.dp))
                    .then(bgModifier),
                contentAlignment = Alignment.Center,
            ) {
                if (activeMainClip == null) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.VideoCall, null, tint = Color.Gray, modifier = Modifier.size(44.dp))
                        Text("Tap + Add Media below", color = Color.LightGray, fontSize = 12.5.sp)
                        FilledTonalButton(onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
                            Text("Import Video / Photo", fontSize = 12.sp)
                        }
                    }
                } else {
                    val localMs = (playheadMs - activeMainClip.timelineStartMs).coerceAtLeast(0L)
                    val evalTr = KeyframeInterpolator.evaluateTransform(activeMainClip, localMs)

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = evalTr.scale * (if (evalTr.flipH) -1f else 1f)
                                scaleY = evalTr.scale * (if (evalTr.flipV) -1f else 1f)
                                rotationZ = evalTr.rotationDeg
                                translationX = evalTr.posX * 140f
                                translationY = evalTr.posY * 220f
                                alpha = evalTr.opacity
                            },
                    ) {
                        if (activeMainClip.isVideo && exoPlayer != null) {
                            AndroidView(
                                factory = { ctx ->
                                    PlayerView(ctx).apply {
                                        useController = false
                                        resizeMode = if (evalTr.fitMode == FitMode.FILL) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                        layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                                        player = exoPlayer
                                    }
                                },
                                update = { it.player = exoPlayer },
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            val bmp = remember(activeMainClip.mediaUri) {
                                activeMainClip.mediaUri?.let { PhotoRenderEngine.decodeSampled(context, it, maxDim = 900) }
                            }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = activeMainClip.label,
                                    contentScale = if (evalTr.fitMode == FitMode.FILL) ContentScale.Crop else ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }

                // Live animated text overlays
                activeTexts.forEach { tc ->
                    val spec = tc.textSpec ?: return@forEach
                    val local = (playheadMs - tc.timelineStartMs).coerceAtLeast(0L)
                    val animFrac = (local.toFloat() / spec.animationDurationMs.coerceAtLeast(150L).toFloat()).coerceIn(0f, 1f)
                    val tr = KeyframeInterpolator.evaluateTransform(tc, local)
                    val visibleText = if (spec.animation == TextAnimation.TYPEWRITER) {
                        spec.text.take(((spec.text.length * animFrac).toInt()).coerceAtLeast(1))
                    } else spec.text
                    val fontFam = when (spec.fontFamily) {
                        "serif" -> FontFamily.Serif
                        "mono" -> FontFamily.Monospace
                        else -> FontFamily.SansSerif
                    }
                    Box(
                        modifier = Modifier
                            .graphicsLayer {
                                translationX = tr.posX * 140f + if (spec.animation == TextAnimation.SLIDE) (1f - animFrac) * 80f else 0f
                                translationY = tr.posY * 220f + if (spec.animation == TextAnimation.BOUNCE) -(1f - animFrac) * 40f else 0f
                                val sc = tr.scale * when (spec.animation) {
                                    TextAnimation.ZOOM, TextAnimation.POP -> 0.5f + 0.5f * animFrac
                                    else -> 1f
                                }
                                scaleX = sc; scaleY = sc
                                rotationZ = tr.rotationDeg + if (spec.animation == TextAnimation.ROTATE) (1f - animFrac) * 35f else 0f
                                alpha = tr.opacity * if (spec.animation == TextAnimation.FADE || spec.animation == TextAnimation.BLUR_REVEAL) animFrac else 1f
                            }
                            .then(
                                if (spec.backgroundHex != null) Modifier.clip(RoundedCornerShape(8.dp)).background(Color(spec.backgroundHex.toInt())).padding(horizontal = 10.dp, vertical = 4.dp)
                                else Modifier,
                            ),
                    ) {
                        Text(
                            text = visibleText,
                            color = Color(spec.colorHex.toInt()),
                            fontSize = (spec.fontSizeSp * 0.65f).sp,
                            fontFamily = fontFam,
                            fontWeight = if (spec.bold) FontWeight.Bold else FontWeight.Normal,
                            fontStyle = if (spec.italic) FontStyle.Italic else FontStyle.Normal,
                            letterSpacing = spec.letterSpacing.sp,
                            textAlign = when (spec.alignment) {
                                TextAlignMode.LEFT -> TextAlign.Start
                                TextAlignMode.RIGHT -> TextAlign.End
                                TextAlignMode.CENTER -> TextAlign.Center
                            },
                        )
                    }
                }

                // Active sticker overlays
                activeStickers.forEach { sc ->
                    Text(
                        sc.stickerGlyph.orEmpty(),
                        fontSize = (36f * sc.transform.scale).sp,
                        modifier = Modifier.graphicsLayer {
                            translationX = sc.transform.posX * 140f
                            translationY = sc.transform.posY * 220f
                            rotationZ = sc.transform.rotationDeg
                        },
                    )
                }

                // Active subtitle caption
                activeSubtitle?.let { sub ->
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp, start = 12.dp, end = 12.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(sub.backgroundHex.toInt()))
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(sub.text, color = Color(sub.styleColorHex.toInt()), fontSize = 13.sp, textAlign = TextAlign.Center, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Active effect badge indicator (honest preview cue)
                if (activeFx.isNotEmpty()) {
                    val fxName = activeFx.first().effects.firstOrNull()?.type?.label
                    if (fxName != null) {
                        Box(
                            modifier = Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("FX: $fxName", color = Color(0xFF7CF0A8), fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // Playback transport bar
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF121619)).padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("${formatTimecode(playheadMs)} / ${formatTimecode(totalDurationMs)}", color = Color.White, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconButton(onClick = { playheadMs = (playheadMs - 1000L).coerceAtLeast(0L) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.FastRewind, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
                IconButton(
                    onClick = { isPlaying = !isPlaying },
                    modifier = Modifier.size(38.dp).clip(CircleShape).background(colors.accent),
                ) {
                    Icon(if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, tint = Color.Black)
                }
                IconButton(onClick = { playheadMs = (playheadMs + 1000L).coerceAtMost(totalDurationMs) }, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Filled.FastForward, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.Add, contentDescription = "Add media", tint = colors.accent, modifier = Modifier.size(20.dp))
                }
                IconButton(onClick = { fullscreenPreview = !fullscreenPreview }, modifier = Modifier.size(32.dp)) {
                    Icon(if (fullscreenPreview) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen, contentDescription = "Fullscreen", tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        if (!fullscreenPreview) {
            // Zoomable Multitrack Timeline
            Column(
                modifier = Modifier
                    .weight(0.27f)
                    .fillMaxWidth()
                    .background(Color(0xFF0E1114))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, _, zoom, _ ->
                            pixelsPerSecond = (pixelsPerSecond * zoom).coerceIn(18f, 160f)
                        }
                    },
            ) {
                val timelineWidthDp = ((totalDurationMs / 1000f) * pixelsPerSecond).coerceAtLeast(360f).dp
                val hScroll = rememberScrollState()

                Box(modifier = Modifier.fillMaxSize().horizontalScroll(hScroll)) {
                    Column(modifier = Modifier.width(timelineWidthDp + 80.dp).fillMaxHeight().padding(start = 8.dp, top = 4.dp, bottom = 4.dp)) {
                        // Time ruler
                        val secs = (totalDurationMs / 1000L).toInt().coerceAtLeast(1)
                        Row(modifier = Modifier.fillMaxWidth().height(18.dp)) {
                            for (s in 0..secs) {
                                Text(
                                    "${s}s",
                                    color = Color.Gray,
                                    fontSize = 9.5.sp,
                                    modifier = Modifier.width(pixelsPerSecond.dp),
                                )
                            }
                        }

                        // Tracks
                        Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            project.tracks.forEach { track ->
                                val trackClips = project.clips.filter { it.trackId == track.id }
                                if (trackClips.isNotEmpty() || track.type == StudioTrackType.VIDEO) {
                                    Box(modifier = Modifier.fillMaxWidth().height(34.dp).background(Color(0xFF161A1E), RoundedCornerShape(6.dp))) {
                                        if (trackClips.isEmpty()) {
                                            Text("  ${track.name} track", color = Color.DarkGray, fontSize = 10.sp, modifier = Modifier.align(Alignment.CenterStart))
                                        }
                                        trackClips.forEach { clip ->
                                            val startDp = ((clip.timelineStartMs / 1000f) * pixelsPerSecond).dp
                                            val wDp = ((clip.timelineDurationMs / 1000f) * pixelsPerSecond).coerceAtLeast(38f).dp
                                            val isSelected = clip.id == selectedClipId
                                            val clipColor = when {
                                                clip.isAudio -> Color(0xFF00A884)
                                                clip.textSpec != null -> Color(0xFFA87EF0)
                                                !clip.stickerGlyph.isNullOrBlank() -> Color(0xFFF58C3D)
                                                clip.isFreezeFrame -> Color(0xFF53BDEB)
                                                else -> Color(0xFF285943)
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .offset(x = startDp)
                                                    .width(wDp)
                                                    .fillMaxHeight()
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(clipColor.copy(alpha = if (clip.audio.muted && clip.isAudio) 0.45f else 0.92f))
                                                    .border(if (isSelected) 2.dp else 0.5.dp, if (isSelected) Color.White else Color.Black.copy(alpha = 0.4f), RoundedCornerShape(6.dp))
                                                    .clickable { selectedClipId = clip.id },
                                                contentAlignment = Alignment.CenterStart,
                                            ) {
                                                // Audio waveform bars
                                                if (clip.waveformPeaks.isNotEmpty()) {
                                                    Row(
                                                        modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 6.dp).alpha(0.35f),
                                                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                    ) {
                                                        clip.waveformPeaks.forEach { pk ->
                                                            Box(Modifier.width(2.dp).fillMaxHeight(pk.coerceIn(0.15f, 1f)).background(Color.White))
                                                        }
                                                    }
                                                }
                                                Text(
                                                    clip.textSpec?.text ?: clip.stickerGlyph ?: clip.label,
                                                    color = Color.White,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(horizontal = 6.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Draggable Playhead indicator line
                    val headX = ((playheadMs / 1000f) * pixelsPerSecond + 8f).dp
                    Box(modifier = Modifier.offset(x = headX).width(2.dp).fillMaxHeight().background(Color.White))
                }
            }

            // Timeline scrub slider + Zoom controls
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF121619)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                IconButton(onClick = { pixelsPerSecond = (pixelsPerSecond * 0.75f).coerceAtLeast(18f) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.ZoomOut, null, tint = Color.LightGray, modifier = Modifier.size(16.dp))
                }
                Slider(
                    value = playheadMs.toFloat().coerceIn(0f, totalDurationMs.toFloat()),
                    onValueChange = { playheadMs = it.toLong() },
                    valueRange = 0f..totalDurationMs.toFloat(),
                    modifier = Modifier.weight(1f).height(26.dp),
                )
                IconButton(onClick = { pixelsPerSecond = (pixelsPerSecond * 1.3f).coerceAtMost(160f) }, modifier = Modifier.size(26.dp)) {
                    Icon(Icons.Filled.ZoomIn, null, tint = Color.LightGray, modifier = Modifier.size(16.dp))
                }
            }

            // Context Tool Tabs
            Row(
                modifier = Modifier.fillMaxWidth().background(Color(0xFF161A1E)).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                EditorToolTab.entries.forEach { tab ->
                    WhatNextChip(tab.label, activeTool == tab, { activeTool = tab })
                }
            }

            // Active Tool Panel
            Box(
                modifier = Modifier.weight(0.24f).fillMaxWidth().background(Color(0xFF101316)).padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Column(modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (activeTool) {
                        EditorToolTab.EDIT -> {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ToolButton(Icons.Filled.ContentCut, "Split") {
                                    selectedClip?.let { mutate(TimelineEngine.splitClip(project, it.id, playheadMs)) }
                                }
                                ToolButton(Icons.Filled.CopyAll, "Duplicate") {
                                    selectedClip?.let { mutate(TimelineEngine.duplicateClip(project, it.id)) }
                                }
                                ToolButton(Icons.Filled.MergeType, "Merge") {
                                    selectedClip?.let { mutate(TimelineEngine.mergeWithNextClip(project, it.id)) }
                                }
                                ToolButton(Icons.Filled.AcUnit, "Freeze") {
                                    selectedClip?.let { mutate(TimelineEngine.insertFreezeFrame(project, it.id, playheadMs)) }
                                }
                                ToolButton(Icons.Filled.Audiotrack, "Detach Audio") {
                                    selectedClip?.let {
                                        mutate(TimelineEngine.detachAudio(project, it.id))
                                        onShowToast("Audio detached to audio track")
                                    }
                                }
                                ToolButton(Icons.Filled.Rotate90DegreesCw, "Rotate") {
                                    selectedClip?.let { c ->
                                        mutate(TimelineEngine.updateClip(project, c.id) { it.copy(transform = it.transform.copy(rotationDeg = (it.transform.rotationDeg + 90f) % 360f)) })
                                    }
                                }
                                ToolButton(Icons.Filled.Flip, "Flip H") {
                                    selectedClip?.let { c ->
                                        mutate(TimelineEngine.updateClip(project, c.id) { it.copy(transform = it.transform.copy(flipH = !it.transform.flipH)) })
                                    }
                                }
                                ToolButton(Icons.Filled.AspectRatio, "Fit/Fill") {
                                    selectedClip?.let { c ->
                                        val nextFit = if (c.transform.fitMode == FitMode.FIT) FitMode.FILL else FitMode.FIT
                                        mutate(TimelineEngine.updateClip(project, c.id) { it.copy(transform = it.transform.copy(fitMode = nextFit)) })
                                    }
                                }
                                ToolButton(if (selectedClip?.audio?.muted == true) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp, "Mute") {
                                    selectedClip?.let { c ->
                                        mutate(TimelineEngine.updateClip(project, c.id) { it.copy(audio = it.audio.copy(muted = !it.audio.muted)) })
                                    }
                                }
                                ToolButton(Icons.Filled.Delete, "Delete") {
                                    selectedClip?.let { c ->
                                        mutate(TimelineEngine.deleteClip(project, c.id, ripple = true))
                                        selectedClipId = project.clips.firstOrNull()?.id
                                    }
                                }
                            }
                            if (selectedClip != null) {
                                EditorMiniSlider("Trim End (${selectedClip.sourceOutMs / 1000f}s)", selectedClip.sourceOutMs.toFloat(), (selectedClip.sourceInMs + 200f)..selectedClip.sourceDurationMs.coerceAtLeast(selectedClip.sourceInMs + 300L).toFloat()) {
                                    project = TimelineEngine.trimClip(project, selectedClip.id, selectedClip.sourceInMs, it.toLong())
                                }
                                EditorMiniSlider("Scale", selectedClip.transform.scale, 0.25f..3f) { v ->
                                    project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(transform = it.transform.copy(scale = v)) }
                                }
                                EditorMiniSlider("Opacity", selectedClip.transform.opacity, 0.1f..1f) { v ->
                                    project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(transform = it.transform.copy(opacity = v)) }
                                }
                            }
                        }

                        EditorToolTab.SPEED -> if (selectedClip != null) {
                            EditorMiniSlider("Speed (${"%.2f".format(selectedClip.speed.constantSpeed)}x)", selectedClip.speed.constantSpeed, 0.2f..6f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(speed = it.speed.copy(constantSpeed = v, curvePreset = SpeedCurvePreset.NORMAL)) }
                            }
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                SpeedCurvePreset.entries.forEach { preset ->
                                    WhatNextChip(preset.label, selectedClip.speed.curvePreset == preset, {
                                        mutate(TimelineEngine.updateClip(project, selectedClip.id) {
                                            it.copy(speed = it.speed.copy(curvePreset = preset, curvePoints = SpeedCurveEngine.presetPoints(preset)))
                                        })
                                    })
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(selected = selectedClip.speed.reversed, onClick = {
                                    mutate(TimelineEngine.updateClip(project, selectedClip.id) { it.copy(speed = it.speed.copy(reversed = !it.speed.reversed)) })
                                }, label = { Text("Reverse", fontSize = 11.5.sp) })
                                FilterChip(selected = selectedClip.speed.preservePitch, onClick = {
                                    mutate(TimelineEngine.updateClip(project, selectedClip.id) { it.copy(speed = it.speed.copy(preservePitch = !it.speed.preservePitch)) })
                                }, label = { Text("Preserve pitch", fontSize = 11.5.sp) })
                            }
                        } else Text("Select a clip to adjust speed & curves", color = Color.Gray, fontSize = 12.sp)

                        EditorToolTab.TEXT -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showTextDialog = true }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                                    Icon(Icons.Filled.Title, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Text", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { showStickerDialog = true }) {
                                    Icon(Icons.Filled.EmojiEmotions, null, tint = colors.accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Sticker", color = colors.accent, fontSize = 12.sp)
                                }
                            }
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextAnimation.entries.forEach { anim ->
                                    WhatNextChip(anim.label, selectedClip?.textSpec?.animation == anim, {
                                        selectedClip?.let { c ->
                                            c.textSpec?.let { spec ->
                                                mutate(TimelineEngine.updateClip(project, c.id) { it.copy(textSpec = spec.copy(animation = anim)) })
                                            }
                                        }
                                    })
                                }
                            }
                        }

                        EditorToolTab.KEYFRAMES -> if (selectedClip != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { showKeyframeDialog = true }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                                    Icon(Icons.Filled.Diamond, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Keyframe @ ${formatTimecode(playheadMs)}", fontSize = 11.5.sp)
                                }
                            }
                            Text("Keyframes on clip: ${selectedClip.keyframes.sumOf { it.keyframes.size }}", color = Color.LightGray, fontSize = 12.sp)
                            selectedClip.keyframes.forEach { trk ->
                                Text("${trk.property.label}: ${trk.keyframes.joinToString { "${it.timeOffsetMs}ms=${"%.2f".format(it.value)}(${it.easing.name})" }}", color = Color.Gray, fontSize = 10.5.sp)
                            }
                        } else Text("Select a clip to animate keyframes", color = Color.Gray, fontSize = 12.sp)

                        EditorToolTab.TRANSITIONS -> if (selectedClip != null) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TransitionType.entries.forEach { tr ->
                                    WhatNextChip(tr.label, selectedClip.transitionIn.type == tr, {
                                        mutate(TimelineEngine.updateClip(project, selectedClip.id) { it.copy(transitionIn = it.transitionIn.copy(type = tr)) })
                                    })
                                }
                            }
                            EditorMiniSlider("Duration (${selectedClip.transitionIn.durationMs}ms)", selectedClip.transitionIn.durationMs.toFloat(), 150f..2000f) {
                                project = TimelineEngine.updateClip(project, selectedClip.id) { c -> c.copy(transitionIn = c.transitionIn.copy(durationMs = it.toLong())) }
                            }
                        } else Text("Select a clip to add a transition", color = Color.Gray, fontSize = 12.sp)

                        EditorToolTab.COLOR -> if (selectedClip != null) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                ColorPreset.entries.forEach { p ->
                                    WhatNextChip(p.label, selectedClip.colorGrade.preset == p, {
                                        mutate(TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = ColorGrade.forPreset(p)) })
                                    })
                                }
                            }
                            EditorMiniSlider("Brightness", selectedClip.colorGrade.brightness, -1f..1f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = it.colorGrade.copy(brightness = v)) }
                            }
                            EditorMiniSlider("Contrast", selectedClip.colorGrade.contrast, -1f..1f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = it.colorGrade.copy(contrast = v)) }
                            }
                            EditorMiniSlider("Saturation", selectedClip.colorGrade.saturation, -1f..1f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = it.colorGrade.copy(saturation = v)) }
                            }
                            EditorMiniSlider("Temperature", selectedClip.colorGrade.temperature, -1f..1f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = it.colorGrade.copy(temperature = v)) }
                            }
                            EditorMiniSlider("Vignette", selectedClip.colorGrade.vignette, 0f..1f) { v ->
                                project = TimelineEngine.updateClip(project, selectedClip.id) { it.copy(colorGrade = it.colorGrade.copy(vignette = v)) }
                            }
                            TextButton(onClick = { mutate(TimelineEngine.applyColorGradeToAll(project, selectedClip.colorGrade)); onShowToast("Applied grade to all clips") }) {
                                Text("Apply to all clips", color = colors.accent, fontSize = 12.sp)
                            }
                        } else Text("Select a visual clip to color grade", color = Color.Gray, fontSize = 12.sp)

                        EditorToolTab.EFFECTS -> if (selectedClip != null) {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                EffectType.entries.forEach { fx ->
                                    val active = selectedClip.effects.any { it.type == fx }
                                    WhatNextChip(fx.label, active, {
                                        mutate(TimelineEngine.updateClip(project, selectedClip.id) { c ->
                                            val next = if (active) c.effects.filterNot { it.type == fx } else c.effects + ClipEffect(type = fx)
                                            c.copy(effects = next)
                                        })
                                    })
                                }
                            }
                            selectedClip.effects.lastOrNull()?.let { fx ->
                                EditorMiniSlider("${fx.type.label} intensity", fx.intensity, 0f..1f) { v ->
                                    project = TimelineEngine.updateClip(project, selectedClip.id) { c ->
                                        c.copy(effects = c.effects.map { if (it.id == fx.id) it.copy(intensity = v) else it })
                                    }
                                }
                            }
                        } else Text("Select a clip to apply effects", color = Color.Gray, fontSize = 12.sp)

                        EditorToolTab.AUDIO -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { audioPicker.launch("audio/*") }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                                    Icon(Icons.Filled.AudioFile, null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Import Audio", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = {
                                    if (!isRecordingVo) {
                                        runCatching {
                                            val dir = File(context.filesDir, "studio_vo").apply { mkdirs() }
                                            val file = File(dir, "vo_${System.currentTimeMillis()}.m4a")
                                            val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
                                            rec.setAudioSource(MediaRecorder.AudioSource.MIC)
                                            rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                                            rec.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                                            rec.setOutputFile(file.absolutePath)
                                            rec.prepare()
                                            rec.start()
                                            recorderRef = rec
                                            currentVoFile = file
                                            isRecordingVo = true
                                        }.onFailure {
                                            onShowToast("Mic permission required for voice-over recording")
                                        }
                                    } else {
                                        runCatching {
                                            recorderRef?.stop()
                                            recorderRef?.release()
                                        }
                                        recorderRef = null
                                        isRecordingVo = false
                                        currentVoFile?.takeIf { it.exists() && it.length() > 0L }?.let { f ->
                                            val audTrack = project.tracks.firstOrNull { it.type == StudioTrackType.AUDIO }?.id ?: return@let
                                            val info = SmartMediaToolsEngine.inspectMedia(context, f.absolutePath, f.name)
                                            val clip = TimelineClip(
                                                trackId = audTrack,
                                                mediaUri = Uri.fromFile(f).toString(),
                                                label = "Voice-over",
                                                isAudio = true,
                                                sourceOutMs = info.durationMs.coerceAtLeast(1000L),
                                                sourceDurationMs = info.durationMs.coerceAtLeast(1000L),
                                                waveformPeaks = List(30) { idx -> 0.3f + ((idx * 31) % 65) / 100f },
                                            )
                                            mutate(TimelineEngine.addClip(project, clip, atMs = playheadMs))
                                            onShowToast("Voice-over added to timeline")
                                        }
                                    }
                                }) {
                                    Icon(if (isRecordingVo) Icons.Filled.Stop else Icons.Filled.Mic, null, tint = if (isRecordingVo) Color.Red else colors.accent, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (isRecordingVo) "Stop VO" else "Voice-over", color = if (isRecordingVo) Color.Red else colors.accent, fontSize = 12.sp)
                                }
                            }
                            selectedClip?.let { c ->
                                EditorMiniSlider("Volume (${(c.audio.volume * 100).toInt()}%)", c.audio.volume, 0f..2f) { v ->
                                    project = TimelineEngine.updateClip(project, c.id) { it.copy(audio = it.audio.copy(volume = v)) }
                                }
                                EditorMiniSlider("Fade In (${c.audio.fadeInMs}ms)", c.audio.fadeInMs.toFloat(), 0f..3000f) { v ->
                                    project = TimelineEngine.updateClip(project, c.id) { it.copy(audio = it.audio.copy(fadeInMs = v.toLong())) }
                                }
                                EditorMiniSlider("Fade Out (${c.audio.fadeOutMs}ms)", c.audio.fadeOutMs.toFloat(), 0f..3000f) { v ->
                                    project = TimelineEngine.updateClip(project, c.id) { it.copy(audio = it.audio.copy(fadeOutMs = v.toLong())) }
                                }
                            }
                        }

                        EditorToolTab.CAPTIONS -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { showCaptionDialog = true }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                                    Text("Add Caption", fontSize = 12.sp)
                                }
                                OutlinedButton(onClick = { srtPicker.launch("*/*") }) {
                                    Text("Import .SRT", color = colors.accent, fontSize = 12.sp)
                                }
                                if (project.subtitles.isNotEmpty()) {
                                    OutlinedButton(onClick = {
                                        val srtText = SrtCodec.export(project.subtitles)
                                        val outFile = File(context.cacheDir, "media/${project.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.srt").apply { parentFile?.mkdirs() }
                                        outFile.writeText(srtText)
                                        StatusMediaManager.shareMediaFile(context, outFile, "application/x-subrip", "Export SRT subtitles")
                                    }) {
                                        Text("Export .SRT", color = colors.accent, fontSize = 12.sp)
                                    }
                                }
                            }
                            Text("Manual captions & SRT import/export ready (${project.subtitles.size} line(s)). On-device AI speech-to-text requires a separate speech model download and is not simulated.", color = Color.Gray, fontSize = 11.sp)
                        }

                        EditorToolTab.OVERLAY -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { overlayPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }, colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent)) {
                                    Text("Add PiP / Overlay", fontSize = 12.sp)
                                }
                            }
                            selectedClip?.let { c ->
                                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    BlendModeOption.entries.forEach { bm ->
                                        WhatNextChip(bm.label, c.overlay.blendMode == bm, {
                                            mutate(TimelineEngine.updateClip(project, c.id) { it.copy(overlay = it.overlay.copy(blendMode = bm)) })
                                        })
                                    }
                                }
                                FilterChip(
                                    selected = c.overlay.chromaKey.enabled,
                                    onClick = {
                                        mutate(TimelineEngine.updateClip(project, c.id) {
                                            it.copy(overlay = it.overlay.copy(chromaKey = it.overlay.chromaKey.copy(enabled = !it.overlay.chromaKey.enabled)))
                                        })
                                    },
                                    label = { Text("Chroma Key (Green Screen)", fontSize = 11.5.sp) },
                                )
                                if (c.overlay.chromaKey.enabled) {
                                    EditorMiniSlider("Key Strength", c.overlay.chromaKey.strength, 0.05f..1f) { v ->
                                        project = TimelineEngine.updateClip(project, c.id) { it.copy(overlay = it.overlay.copy(chromaKey = it.overlay.chromaKey.copy(strength = v))) }
                                    }
                                }
                            }
                        }

                        EditorToolTab.CANVAS -> {
                            Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                AspectRatioPreset.entries.forEach { ar ->
                                    WhatNextChip(ar.label, project.aspectRatio == ar, {
                                        mutate(project.copy(aspectRatio = ar))
                                    })
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(0xFF000000L, 0xFF0B1014L, 0xFF1A3429L, 0xFF1E293BL, 0xFFFFFFFFL).forEach { col ->
                                    Box(
                                        Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(Color(col.toInt()))
                                            .clickable { mutate(project.copy(background = project.background.copy(type = BackgroundType.SOLID, colorHex = col))) },
                                    )
                                }
                                WhatNextChip("Gradient", project.background.type == BackgroundType.GRADIENT, {
                                    mutate(project.copy(background = project.background.copy(type = BackgroundType.GRADIENT)))
                                })
                            }
                        }
                    }
                }
            }
        }
    }

    // Export Sheet
    if (showExportSheet) {
        ExportConfigSheet(
            project = project,
            initialConfig = project.exportConfig,
            isExporting = isExporting,
            exportProgress = exportProgress,
            exportError = exportError,
            completedRecord = completedExport,
            onDismiss = { showExportSheet = false },
            onStartExport = { cfg ->
                exportError = null
                completedExport = null
                exportProgress = 0
                isExporting = true
                project = project.copy(exportConfig = cfg)
                onSaveProject(project)
                renderPipeline.startVideoExport(
                    project = project,
                    config = cfg,
                    onProgress = { exportProgress = it },
                    onComplete = { rec ->
                        isExporting = false
                        hasEdits = false
                        completedExport = rec
                        onExportRecorded(rec)
                        onSaveProject(project.copy(isDraft = false, crashDirty = false))
                        PLifeNotificationManager.notifyExportResult(
                            context,
                            com.whatnext.android.data.AppSettingsStore(context).loadSettings(),
                            "Status video exported",
                            "${rec.width}x${rec.height} saved to Gallery",
                            failed = false,
                        )
                    },
                    onError = { msg ->
                        isExporting = false
                        exportError = msg
                        PLifeNotificationManager.notifyExportResult(
                            context,
                            com.whatnext.android.data.AppSettingsStore(context).loadSettings(),
                            "Export failed",
                            msg,
                            failed = true,
                        )
                    },
                )
            },
            onCancelExport = {
                renderPipeline.cancel()
                isExporting = false
                onShowToast("Export cancelled")
            },
            onShareExport = { rec ->
                StatusMediaManager.shareMediaFile(context, File(rec.outputPath), "video/mp4", "Share exported video")
            },
            onShareToWhatsAppStatus = { rec ->
                StatusMediaManager.shareToWhatsApp(context, File(rec.outputPath), "video/mp4")
            },
        )
    }

    // Add Text Dialog
    if (showTextDialog) {
        var text by remember { mutableStateOf("") }
        var preset by remember { mutableStateOf(TypographyPreset.WHATSAPP_STATUS) }
        var anim by remember { mutableStateOf(TextAnimation.FADE) }
        AlertDialog(
            onDismissRequest = { showTextDialog = false },
            containerColor = colors.popup,
            title = { Text("Add text layer", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(text, { text = it }, label = { Text("Text (EN / Hausa / العربية / 中文)") })
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TypographyPreset.entries.forEach { p -> WhatNextChip(p.label, preset == p, { preset = p }) }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TextAnimation.entries.forEach { a -> WhatNextChip(a.label, anim == a, { anim = a }) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) {
                        val txtTrack = project.tracks.firstOrNull { it.type == StudioTrackType.TEXT }?.id ?: project.tracks.first().id
                        val clip = TimelineClip(
                            trackId = txtTrack,
                            label = text.take(16),
                            timelineStartMs = playheadMs,
                            sourceOutMs = 4000L,
                            sourceDurationMs = 4000L,
                            textSpec = TextLayerSpec(
                                text = text,
                                fontFamily = preset.fontFamily,
                                fontSizeSp = preset.defaultSizeSp,
                                bold = preset.bold,
                                letterSpacing = preset.letterSpacing,
                                colorHex = preset.colorHex,
                                backgroundHex = preset.bgHex,
                                shadowEnabled = preset.shadow,
                                animation = anim,
                                preset = preset,
                            ),
                        )
                        mutate(TimelineEngine.addClip(project, clip, atMs = playheadMs))
                        selectedClipId = clip.id
                    }
                    showTextDialog = false
                }) { Text("Add", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("Cancel") } },
        )
    }

    // Add Sticker Dialog
    if (showStickerDialog) {
        val glyphs = listOf("🔥", "✨", "🎉", "💯", "❤️", "🛋️", "⭐", "🚀", "👑", "📍", "🛍️", "💎")
        AlertDialog(
            onDismissRequest = { showStickerDialog = false },
            containerColor = colors.popup,
            title = { Text("Add sticker", color = colors.textPrimary) },
            text = {
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    glyphs.forEach { g ->
                        Text(g, fontSize = 34.sp, modifier = Modifier.clickable {
                            val stkTrack = project.tracks.firstOrNull { it.type == StudioTrackType.STICKER }?.id ?: project.tracks.first().id
                            val clip = TimelineClip(trackId = stkTrack, label = g, stickerGlyph = g, sourceOutMs = 4000L, sourceDurationMs = 4000L)
                            mutate(TimelineEngine.addClip(project, clip, atMs = playheadMs))
                            selectedClipId = clip.id
                            showStickerDialog = false
                        })
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showStickerDialog = false }) { Text("Close") } },
        )
    }

    // Add Caption Dialog
    if (showCaptionDialog) {
        var text by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showCaptionDialog = false },
            containerColor = colors.popup,
            title = { Text("Add manual caption", color = colors.textPrimary) },
            text = { OutlinedTextField(text, { text = it }, label = { Text("Caption text") }) },
            confirmButton = {
                TextButton(onClick = {
                    if (text.isNotBlank()) {
                        mutate(project.copy(subtitles = project.subtitles + SubtitleEntry(startMs = playheadMs, endMs = playheadMs + 3000L, text = text.trim())))
                    }
                    showCaptionDialog = false
                }) { Text("Add", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { showCaptionDialog = false }) { Text("Cancel") } },
        )
    }

    // Add Keyframe Dialog
    if (showKeyframeDialog && selectedClip != null) {
        var prop by remember { mutableStateOf(KeyframeProperty.SCALE) }
        var easing by remember { mutableStateOf(EasingType.SMOOTH) }
        var value by remember { mutableFloatStateOf(selectedClip.transform.scale) }
        AlertDialog(
            onDismissRequest = { showKeyframeDialog = false },
            containerColor = colors.popup,
            title = { Text("Add keyframe", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(KeyframeProperty.SCALE, KeyframeProperty.OPACITY, KeyframeProperty.ROTATION, KeyframeProperty.POS_X, KeyframeProperty.POS_Y).forEach { p ->
                            WhatNextChip(p.label, prop == p, { prop = p })
                        }
                    }
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EasingType.entries.forEach { e -> WhatNextChip(e.label, easing == e, { easing = e }) }
                    }
                    val range = when (prop) {
                        KeyframeProperty.OPACITY -> 0f..1f
                        KeyframeProperty.ROTATION -> -180f..180f
                        KeyframeProperty.POS_X, KeyframeProperty.POS_Y -> -1f..1f
                        else -> 0.25f..3f
                    }
                    EditorMiniSlider("Value", value.coerceIn(range.start, range.endInclusive), range) { value = it }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val local = (playheadMs - selectedClip.timelineStartMs).coerceIn(0L, selectedClip.timelineDurationMs)
                    mutate(TimelineEngine.updateClip(project, selectedClip.id) { KeyframeInterpolator.setKeyframe(it, prop, local, value, easing) })
                    showKeyframeDialog = false
                }) { Text("Save", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { showKeyframeDialog = false }) { Text("Cancel") } },
        )
    }

    if (showProjectNameDialog) {
        var name by remember(project.name) { mutableStateOf(project.name) }
        AlertDialog(
            onDismissRequest = { showProjectNameDialog = false },
            containerColor = colors.popup,
            title = { Text("Rename project", color = colors.textPrimary) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { if (name.isNotBlank()) mutate(project.copy(name = name.trim())); showProjectNameDialog = false }) {
                    Text("Save", color = colors.accent)
                }
            },
            dismissButton = { TextButton(onClick = { showProjectNameDialog = false }) { Text("Cancel") } },
        )
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            containerColor = colors.popup,
            title = { Text(if (isExporting) "Export in progress" else "Leave editor?", color = colors.textPrimary) },
            text = {
                Text(
                    if (isExporting) "Leaving now will cancel the active export."
                    else "Your draft is saved locally so you can continue editing later.",
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = { showLeaveConfirm = false }) { Text("Continue editing", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLeaveConfirm = false
                    if (isExporting) renderPipeline.cancel()
                    onSaveProject(project.copy(crashDirty = false))
                    onBack()
                }) { Text("Save & leave", color = colors.danger) }
            },
        )
    }
}

@Composable
private fun ToolButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).background(Color(0xFF1D2227)).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, contentDescription = label, tint = Color.White, modifier = Modifier.size(18.dp))
        Text(label, color = Color.LightGray, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun EditorMiniSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.LightGray, fontSize = 10.5.sp)
            Text("%.2f".format(value), color = Color(0xFF21C063), fontSize = 10.5.sp)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.height(24.dp))
    }
}

private fun formatTimecode(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L).toInt()
    val tenths = ((ms.coerceAtLeast(0L) % 1000L) / 100L).toInt()
    val mins = totalSec / 60
    val secs = totalSec % 60
    return "%02d:%02d.%d".format(mins, secs, tenths)
}
