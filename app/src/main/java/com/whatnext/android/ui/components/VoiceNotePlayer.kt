package com.whatnext.android.ui.components

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.MediaDownloadState
import com.whatnext.android.model.Message
import com.whatnext.android.model.MessageContent
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.delay
import java.io.File

/**
 * Real WhatsApp-style voice note player backed by Android [MediaPlayer].
 * Supports cached offline playback, on-demand download trigger, pause/resume,
 * waveform tap-to-seek, elapsed/total duration, speed toggle (1x/1.5x/2x),
 * and sender avatar badge.
 */
@Composable
fun VoiceNotePlayer(
    msg: Message,
    media: MessageContent.Media,
    senderPhotoB64: String? = null,
    senderName: String = "Contact",
    onRequestDownload: (Message) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val localFile = remember(media.localPath) {
        media.localPath?.takeIf { it.isNotBlank() }?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
    }
    var player by remember(localFile?.absolutePath) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(msg.id) { mutableStateOf(false) }
    var positionMs by remember(msg.id) { mutableIntStateOf(0) }
    var durationMs by remember(msg.id, media.seconds) { mutableIntStateOf((media.seconds * 1000).coerceAtLeast(1000)) }
    var speedIdx by remember { mutableIntStateOf(0) }
    val speeds = listOf(1.0f, 1.5f, 2.0f)
    val speedLabels = listOf("1x", "1.5x", "2x")

    DisposableEffect(msg.id) {
        onDispose {
            runCatching { player?.release() }
            player = null
        }
    }

    LaunchedEffect(playing, player) {
        while (playing && player != null) {
            runCatching {
                val mp = player ?: return@runCatching
                if (mp.isPlaying) {
                    positionMs = mp.currentPosition
                    if (mp.duration > 0) durationMs = mp.duration
                }
            }
            delay(80L)
        }
    }

    fun applySpeed(mp: MediaPlayer, speed: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching {
                val params = PlaybackParams().setSpeed(speed)
                mp.playbackParams = params
            }
        }
    }

    fun togglePlay() {
        val file = localFile
        if (file == null) {
            onRequestDownload(msg)
            return
        }
        val current = player
        if (current != null) {
            if (current.isPlaying) {
                runCatching { current.pause() }
                playing = false
            } else {
                applySpeed(current, speeds[speedIdx])
                runCatching { current.start() }
                playing = true
            }
            return
        }
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    playing = false
                    positionMs = 0
                }
                prepare()
                if (duration > 0) durationMs = duration
                applySpeed(this, speeds[speedIdx])
                start()
            }
            player = mp
            playing = true
        }.onFailure {
            playing = false
        }
    }

    val progress = (positionMs.toFloat() / durationMs.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
    val bars = remember(media.waveform) {
        media.waveform.ifEmpty {
            List(26) { i ->
                val v = ((i * 37 + msg.id.hashCode()) and 0xFF) / 255f
                (0.22f + v * 0.72f).coerceIn(0.22f, 0.96f)
            }
        }
    }
    val playIconColor = if (colors.isDark) Color(0xFFD1D7DB) else Color(0xFF54656F)

    Row(
        modifier = Modifier
            .widthIn(min = 210.dp, max = 276.dp)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (!msg.fromMe) {
            Box(modifier = Modifier.size(42.dp)) {
                WhatNextAvatar(senderName, msg.senderJid.hashCode(), size = 40.dp, photoB64 = senderPhotoB64)
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = Color(0xFF21C063),
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.BottomEnd)
                        .clip(CircleShape)
                        .background(if (msg.fromMe) colors.bubbleOut else colors.bubbleIn)
                        .padding(1.dp),
                )
            }
        }

        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .clickable { togglePlay() },
            contentAlignment = Alignment.Center,
        ) {
            when {
                localFile == null && media.downloadState == MediaDownloadState.DOWNLOADING ->
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                localFile == null ->
                    Icon(Icons.Filled.Download, contentDescription = "Download voice note", tint = colors.accent, modifier = Modifier.size(24.dp))
                playing ->
                    Icon(Icons.Filled.Pause, contentDescription = "Pause", tint = playIconColor, modifier = Modifier.size(28.dp))
                else ->
                    Icon(Icons.Filled.PlayArrow, contentDescription = "Play", tint = playIconColor, modifier = Modifier.size(28.dp))
            }
        }

        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp)
                    .pointerInput(localFile, durationMs) {
                        detectTapGestures { offset ->
                            val frac = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val seekMs = (frac * durationMs).toInt()
                            positionMs = seekMs
                            runCatching { player?.seekTo(seekMs) }
                        }
                    },
            ) {
                bars.forEachIndexed { idx, amp ->
                    val frac = idx.toFloat() / bars.size.coerceAtLeast(1)
                    val active = frac <= progress && (playing || positionMs > 0)
                    Box(
                        Modifier
                            .weight(1f)
                            .height((amp.coerceIn(0.18f, 1f) * 20f).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                if (active) Color(0xFF00A884)
                                else if (colors.isDark) Color(0xFF667781) else Color(0xFFB7C0C5),
                            ),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val timeLabel = if (playing || positionMs > 0) {
                    FormatUtils.formatDuration(positionMs / 1000)
                } else {
                    FormatUtils.formatDuration(durationMs / 1000)
                }
                Text(timeLabel, color = colors.textFaint, fontSize = 11.sp)
                if (playing || positionMs > 0) {
                    Text(
                        speedLabels[speedIdx],
                        color = colors.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(colors.bgPanel.copy(alpha = 0.25f))
                            .clickable {
                                speedIdx = (speedIdx + 1) % speeds.size
                                player?.let { applySpeed(it, speeds[speedIdx]) }
                            }
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
        }

        if (msg.fromMe) {
            Box(modifier = Modifier.size(42.dp)) {
                WhatNextAvatar("You", 0, size = 40.dp, photoB64 = senderPhotoB64, isOwn = true)
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = Color(0xFF53BDEB),
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.BottomStart)
                        .clip(CircleShape)
                        .background(colors.bubbleOut)
                        .padding(1.dp),
                )
            }
        }
    }
}
