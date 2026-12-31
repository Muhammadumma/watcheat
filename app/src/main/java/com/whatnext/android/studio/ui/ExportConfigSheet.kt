package com.whatnext.android.studio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.studio.engine.ExportEngine
import com.whatnext.android.studio.model.*
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.screens.SettingsSwitchRow
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils

/**
 * Advanced Export Configuration Sheet supporting presets, resolution, FPS, codec (H.264/H.265),
 * bitrate slider, honest upscaling vs preservation notice, thermal/battery/storage warnings,
 * live progress, cancel, retry, Save to Gallery, and WhatsApp Status sharing handoff.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportConfigSheet(
    project: StudioProject,
    initialConfig: ExportConfig,
    isExporting: Boolean,
    exportProgress: Int,
    exportError: String?,
    completedRecord: ExportRecord?,
    onDismiss: () -> Unit,
    onStartExport: (ExportConfig) -> Unit,
    onCancelExport: () -> Unit,
    onShareExport: (ExportRecord) -> Unit,
    onShareToWhatsAppStatus: (ExportRecord) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    var config by remember(initialConfig) { mutableStateOf(initialConfig) }
    val caps = remember { ExportEngine.probeDeviceCaps() }
    val estimate = remember(project, config, caps) { ExportEngine.buildEstimate(project, config, caps) }
    val availBytes = remember { ExportEngine.availableStorageBytes(context) }
    val battery = remember { ExportEngine.batteryPercent(context) }
    val thermalHot = remember { ExportEngine.isThermallyElevated(context) }

    ModalBottomSheet(onDismissRequest = { if (!isExporting) onDismiss() }, containerColor = colors.popup) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Export Studio Video", color = colors.textPrimary, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text("${estimate.width}x${estimate.height} • ${estimate.fps} FPS", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            }

            if (isExporting) {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Rendering MP4… $exportProgress%", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(
                        progress = { (exportProgress / 100f).coerceIn(0f, 1f) },
                        color = colors.accent,
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    )
                    Text("Rendering directly from original project sources with hardware acceleration where available.", color = colors.textSecondary, fontSize = 12.sp)
                    OutlinedButton(onClick = onCancelExport, colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.danger)) {
                        Text("Cancel export")
                    }
                }
            } else if (completedRecord != null) {
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.chipActive).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.CheckCircle, null, tint = colors.accent)
                        Text("Export Complete!", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "${completedRecord.width}x${completedRecord.height} • ${completedRecord.fps} FPS • ${completedRecord.codec} • ${FormatUtils.formatBytes(completedRecord.sizeBytes)}",
                        color = colors.textSecondary,
                        fontSize = 12.5.sp,
                    )
                    if (completedRecord.galleryUri != null) {
                        Text("High-quality master copy saved to Gallery.", color = colors.accent, fontSize = 12.sp)
                    }
                    if (config.whatsappStatusCopy) {
                        Text(
                            "Note: WhatsApp may apply additional compression when posting a status. Your high-quality master remains saved in Gallery.",
                            color = colors.textSecondary,
                            fontSize = 11.5.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(onClick = { onShareExport(completedRecord) }, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Filled.Share, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Share", fontSize = 12.5.sp)
                        }
                        Button(
                            onClick = { onShareToWhatsAppStatus(completedRecord) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Filled.Send, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("WhatsApp", fontSize = 12.5.sp)
                        }
                    }
                }
            } else {
                exportError?.let { err ->
                    Row(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.danger.copy(alpha = 0.16f)).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.ErrorOutline, null, tint = colors.danger)
                        Text(err, color = colors.danger, fontSize = 12.5.sp)
                    }
                }

                // Quality Presets
                Text("Quality preset", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExportPreset.entries.forEach { preset ->
                        WhatNextChip(preset.label, config.preset == preset, {
                            config = ExportEngine.applyPreset(config, preset, project)
                        })
                    }
                }
                Text(config.preset.description, color = colors.textSecondary, fontSize = 12.sp)

                // Resolution
                Text("Resolution", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ResolutionPreset.entries.filter { it != ResolutionPreset.CUSTOM }.forEach { res ->
                        WhatNextChip(res.label, config.resolution == res, {
                            config = config.copy(resolution = res, preset = ExportPreset.CUSTOM)
                        })
                    }
                }

                // FPS
                Text("Frame rate", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(24, 25, 30, 50, 60).forEach { fps ->
                        WhatNextChip("$fps FPS", config.fps == fps, {
                            config = config.copy(fps = fps, preset = ExportPreset.CUSTOM)
                        })
                    }
                }

                // Codec
                Text("Codec", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    VideoCodecOption.entries.forEach { codec ->
                        val supported = codec == VideoCodecOption.H264 || caps.supportsH265
                        WhatNextChip(
                            label = if (supported) codec.name else "${codec.name} (fallback)",
                            selected = config.codec == codec,
                            onClick = { config = config.copy(codec = codec) },
                        )
                    }
                }

                // Video Bitrate
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Video bitrate", color = colors.textPrimary, fontSize = 13.sp)
                    Text("${"%.1f".format(estimate.videoBitrateMbps)} Mbps", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(
                    value = config.videoBitrateMbps.coerceIn(1f, 80f),
                    onValueChange = { config = config.copy(videoBitrateMbps = it, preset = ExportPreset.CUSTOM) },
                    valueRange = 1f..80f,
                )

                // Audio Bitrate
                Text("Audio bitrate", color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(96, 128, 192, 256).forEach { kbps ->
                        WhatNextChip("${kbps}k", config.audioBitrateKbps == kbps, {
                            config = config.copy(audioBitrateKbps = kbps)
                        })
                    }
                }

                // Options
                SettingsSwitchRow("Save master copy to Gallery", "Pictures/Movies → P Life Studio", config.saveToGallery) {
                    config = config.copy(saveToGallery = it)
                }
                SettingsSwitchRow("WhatsApp Status share notice", "Keep master file & open WhatsApp after export", config.whatsappStatusCopy) {
                    config = config.copy(whatsappStatusCopy = it)
                }

                // Honest quality & resource summary box
                Column(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.bgTile).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Estimated file size: ${FormatUtils.formatBytes(estimate.estimatedSizeBytes)}  •  Free space: ${FormatUtils.formatBytes(availBytes)}", color = colors.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Text(estimate.qualityNotice, color = if (estimate.isUpscaling) colors.warning else colors.textSecondary, fontSize = 11.5.sp)
                    estimate.warning?.let { Text("⚠ $it", color = colors.warning, fontSize = 11.5.sp) }
                    if (battery < 20) Text("⚠ Low battery ($battery%). Exporting video may drain battery quickly.", color = colors.warning, fontSize = 11.5.sp)
                    if (thermalHot) Text("⚠ Device temperature is elevated. Consider a lower preset.", color = colors.danger, fontSize = 11.5.sp)
                }

                Button(
                    onClick = { onStartExport(config) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text(if (exportError != null) "Retry Export" else "Export Video", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
