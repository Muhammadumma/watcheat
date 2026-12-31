package com.whatnext.android.tools

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.model.ExportRecord
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Smart Media Tools Hub: real audio extraction (MediaExtractor+MediaMuxer),
 * image compressor/resizer/converter (before/after byte counts), video metadata viewer,
 * SHA-256 duplicate finder, storage dashboard, cache cleaner, export history,
 * favorites, and shortcuts to Contacts & Privacy Dashboard.
 */
@Composable
fun SmartToolsScreen(
    exports: List<ExportRecord>,
    onToggleExportFavorite: (ExportRecord) -> Unit,
    onDeleteExport: (ExportRecord) -> Unit,
    onOpenContacts: () -> Unit,
    onOpenPrivacyDashboard: () -> Unit,
    onOpenMediaInStudio: (File, Boolean) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var storage by remember { mutableStateOf(SmartMediaToolsEngine.computeAppMediaStorage(context)) }
    var duplicates by remember { mutableStateOf<List<DuplicateMediaGroup>>(emptyList()) }
    var metadataResult by remember { mutableStateOf<MediaMetadataInfo?>(null) }
    var compressionResult by remember { mutableStateOf<CompressionOutcome?>(null) }
    var busyMessage by remember { mutableStateOf<String?>(null) }
    var imgFormat by remember { mutableStateOf("JPEG") }
    var imgQuality by remember { mutableIntStateOf(78) }
    var imgMaxDim by remember { mutableIntStateOf(1280) }

    val extractAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busyMessage = "Extracting audio track…"
            scope.launch {
                val res = withContext(Dispatchers.IO) { SmartMediaToolsEngine.extractAudioToM4a(context, uri) }
                busyMessage = null
                res.onSuccess { f ->
                    storage = SmartMediaToolsEngine.computeAppMediaStorage(context)
                    onShowToast("Extracted ${f.name} (${FormatUtils.formatBytes(f.length())})")
                    StatusMediaManager.shareMediaFile(context, f, "audio/mp4", "Share extracted audio")
                }.onFailure {
                    onShowToast("Extraction failed: ${it.message}")
                }
            }
        }
    }

    val inspectPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                metadataResult = withContext(Dispatchers.IO) {
                    SmartMediaToolsEngine.inspectMedia(context, uri.toString(), uri.lastPathSegment ?: "Selected media")
                }
            }
        }
    }

    val imageCompressPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busyMessage = "Processing image…"
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    SmartMediaToolsEngine.processImage(context, uri, imgFormat, imgQuality, imgMaxDim)
                }
                busyMessage = null
                res.onSuccess { out ->
                    compressionResult = out
                    storage = SmartMediaToolsEngine.computeAppMediaStorage(context)
                    onShowToast(out.message)
                }.onFailure {
                    onShowToast("Image tool failed: ${it.message}")
                }
            }
        }
    }

    val totalStorage = storage.values.sum().coerceAtLeast(1L)

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bgPanel),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Tools", color = colors.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text("Smart Media Utilities, Storage & Privacy", color = colors.textSecondary, fontSize = 12.5.sp)
        }

        // Shortcuts to Privacy Dashboard & Contacts Directory
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolShortcutCard(Icons.Filled.Shield, "Privacy", "Presence & Vault", colors.accent, Modifier.weight(1f), onOpenPrivacyDashboard)
                ToolShortcutCard(Icons.Filled.Contacts, "Contacts", "Names & Profiles", Color(0xFF3D9BF5), Modifier.weight(1f), onOpenContacts)
            }
        }

        busyMessage?.let { msg ->
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.chipActive).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    Text(msg, color = colors.textPrimary, fontSize = 13.sp)
                }
            }
        }

        // Real Media Tools grid
        item {
            Text("Media Processing Tools", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolShortcutCard(Icons.Filled.Audiotrack, "Audio Extract", "Video → .M4A", Color(0xFFA87EF0), Modifier.weight(1f)) {
                    extractAudioPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                }
                ToolShortcutCard(Icons.Filled.Info, "Inspector", "Codec & Bitrate", Color(0xFFF58C3D), Modifier.weight(1f)) {
                    inspectPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                }
            }
        }

        // Image Compressor / Resizer / Format Converter
        item {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Image Compressor, Resizer & Converter", color = colors.textPrimary, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("JPEG", "PNG", "WEBP").forEach { fmt -> WhatNextChip(fmt, imgFormat == fmt, { imgFormat = fmt }) }
                    listOf(720, 1280, 1920).forEach { dim -> WhatNextChip("${dim}px", imgMaxDim == dim, { imgMaxDim = dim }) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Quality", color = colors.textSecondary, fontSize = 12.sp)
                    Text("$imgQuality%", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Slider(value = imgQuality.toFloat(), onValueChange = { imgQuality = it.toInt() }, valueRange = 20f..100f)
                Button(
                    onClick = { imageCompressPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Pick Image & Convert / Compress") }

                compressionResult?.let { cr ->
                    Text(
                        "${FormatUtils.formatBytes(cr.beforeBytes)} → ${FormatUtils.formatBytes(cr.afterBytes)}  •  ${cr.message}",
                        color = colors.accent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    TextButton(onClick = {
                        StatusMediaManager.saveFileToGallery(context, cr.outputFile, StatusMediaManager.mimeForExtension(cr.outputFile.extension))
                        onShowToast("Saved to Gallery")
                    }) { Text("Save result to Gallery", color = colors.accent, fontSize = 12.sp) }
                }
            }
        }

        // Duplicate Finder + Storage Dashboard
        item {
            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(colors.bgTile).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Storage Dashboard", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(FormatUtils.formatBytes(storage.values.sum()), color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                storage.forEach { (label, bytes) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(label, color = colors.textSecondary, fontSize = 12.sp)
                            Text(FormatUtils.formatBytes(bytes), color = colors.textPrimary, fontSize = 12.sp)
                        }
                        LinearProgressIndicator(
                            progress = { (bytes.toFloat() / totalStorage.toFloat()).coerceIn(0.01f, 1f) },
                            color = colors.accent,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val freed = SmartMediaToolsEngine.clearTempCache(context)
                        storage = SmartMediaToolsEngine.computeAppMediaStorage(context)
                        onShowToast("Cleared ${FormatUtils.formatBytes(freed)} of temp cache")
                    }, modifier = Modifier.weight(1f)) {
                        Text("Clear Cache", fontSize = 12.sp)
                    }
                    OutlinedButton(onClick = {
                        scope.launch {
                            val found = withContext(Dispatchers.IO) { SmartMediaToolsEngine.findDuplicateLocalMedia(context) }
                            duplicates = found
                            onShowToast(if (found.isEmpty()) "No duplicate files found" else "Found ${found.size} duplicate group(s)")
                        }
                    }, modifier = Modifier.weight(1f)) {
                        Text("Find Duplicates", fontSize = 12.sp)
                    }
                }
                duplicates.forEach { grp ->
                    Text("${grp.files.size} identical copies (${FormatUtils.formatBytes(grp.fileSizeBytes)} each)", color = colors.warning, fontSize = 12.sp)
                }
            }
        }

        // Export History
        item {
            Text("Export History (${exports.size})", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
        if (exports.isEmpty()) {
            item {
                Text("Exports from Video Studio and Photo Studio appear here.", color = colors.textFaint, fontSize = 12.5.sp)
            }
        } else {
            items(exports.take(20), key = { it.id }) { rec ->
                Row(
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.bgTile).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(if (rec.isPhoto) Icons.Filled.Image else Icons.Filled.Movie, null, tint = colors.accent)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(rec.projectName, color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${rec.width}x${rec.height} • ${rec.codec} • ${FormatUtils.formatBytes(rec.sizeBytes)}", color = colors.textSecondary, fontSize = 11.5.sp)
                    }
                    IconButton(onClick = { onToggleExportFavorite(rec) }) {
                        Icon(if (rec.isFavorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, null, tint = if (rec.isFavorite) Color(0xFFFF4D6D) else colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val f = File(rec.outputPath)
                        if (f.exists()) onOpenMediaInStudio(f, !rec.isPhoto) else onShowToast("Exported file was moved or deleted")
                    }) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = "Re-edit", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = {
                        val f = File(rec.outputPath)
                        if (f.exists()) StatusMediaManager.shareMediaFile(context, f, if (rec.isPhoto) "image/jpeg" else "video/mp4")
                    }) {
                        Icon(Icons.Filled.Share, contentDescription = "Share", tint = colors.accent, modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = { onDeleteExport(rec) }) {
                        Icon(Icons.Filled.DeleteOutline, contentDescription = "Remove", tint = colors.danger, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }

    metadataResult?.let { info ->
        AlertDialog(
            onDismissRequest = { metadataResult = null },
            containerColor = colors.popup,
            title = { Text("Media Metadata", color = colors.textPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Name: ${info.fileName}", color = colors.textPrimary, fontSize = 13.sp)
                    Text("MIME: ${info.mimeType}", color = colors.textSecondary, fontSize = 12.5.sp)
                    Text("Size: ${FormatUtils.formatBytes(info.fileSizeBytes)}", color = colors.textSecondary, fontSize = 12.5.sp)
                    Text("Dimensions: ${info.width}x${info.height} (rot ${info.rotationDeg}°)", color = colors.textSecondary, fontSize = 12.5.sp)
                    Text("Duration: ${FormatUtils.formatDuration((info.durationMs / 1000L).toInt())}", color = colors.textSecondary, fontSize = 12.5.sp)
                    Text("Bitrate: ${info.bitrateBps / 1000L} kbps", color = colors.textSecondary, fontSize = 12.5.sp)
                    Text("Tracks: video=${info.hasVideo}, audio=${info.hasAudio}", color = colors.textSecondary, fontSize = 12.5.sp)
                }
            },
            confirmButton = { TextButton(onClick = { metadataResult = null }) { Text("Close", color = colors.accent) } },
        )
    }
}

@Composable
private fun ToolShortcutCard(icon: ImageVector, title: String, subtitle: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.bgTile)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.18f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(22.dp))
        }
        Column {
            Text(title, color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.textSecondary, fontSize = 11.sp)
        }
    }
}
