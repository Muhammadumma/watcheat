package com.whatnext.android.studio.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.engine.PhotoRenderEngine
import com.whatnext.android.studio.model.*
import com.whatnext.android.ui.components.WhatNextChip
import com.whatnext.android.ui.theme.LocalWhatNextColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Professional Photo Editing Studio with live Bitmap rendering, crop/rotate/flip/perspective,
 * full color grading, product photography presets (furniture, sofas, electronics, fashion, ads),
 * blur/vignette/grain, text overlays, backgrounds, resizing, and JPEG/PNG/WebP quality export.
 */
@Composable
fun PhotoEditorScreen(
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
    var activeTab by remember { mutableIntStateOf(0) } // 0=Presets, 1=Color, 2=Crop/Transform, 3=Text, 4=Background, 5=Export
    var exporting by remember { mutableStateOf(false) }

    val primaryClip = project.clips.firstOrNull { it.isImage }
    var transform by remember(initialProject.id) { mutableStateOf(primaryClip?.transform ?: ClipTransform()) }
    var grade by remember(initialProject.id) { mutableStateOf(primaryClip?.colorGrade ?: ColorGrade()) }
    var bg by remember(initialProject.id) { mutableStateOf(project.background) }
    var overlayText by remember(initialProject.id) { mutableStateOf(project.clips.firstOrNull { it.textSpec != null }?.textSpec?.text.orEmpty()) }
    var selectedTextPreset by remember { mutableStateOf(TypographyPreset.PRODUCT_SHOWCASE) }
    var exportFormat by remember { mutableStateOf(project.exportConfig.imageFormat) }
    var exportQuality by remember { mutableIntStateOf(project.exportConfig.imageQuality) }
    var exportMaxDim by remember { mutableIntStateOf(1440) }
    var showLeaveConfirm by remember { mutableStateOf(false) }

    BackHandler {
        if (exporting) showLeaveConfirm = true
        else {
            onSaveProject(project.copy(crashDirty = false))
            onBack()
        }
    }

    val sourceBitmap = remember(primaryClip?.mediaUri) {
        primaryClip?.mediaUri?.let { PhotoRenderEngine.decodeSampled(context, it, maxDim = 1080) }
    }

    val previewBitmap = remember(sourceBitmap, transform, grade, bg, overlayText, selectedTextPreset) {
        sourceBitmap?.let { src ->
            val layers = if (overlayText.isNotBlank()) {
                listOf(
                    TextLayerSpec(
                        text = overlayText,
                        fontFamily = selectedTextPreset.fontFamily,
                        fontSizeSp = selectedTextPreset.defaultSizeSp,
                        bold = selectedTextPreset.bold,
                        colorHex = selectedTextPreset.colorHex,
                        backgroundHex = selectedTextPreset.bgHex,
                        shadowEnabled = selectedTextPreset.shadow,
                    ),
                )
            } else emptyList()
            PhotoRenderEngine.render(src, transform, grade, bg, layers, outputWidth = 720, outputHeight = (720 * (project.canvasHeight.toFloat() / project.canvasWidth.toFloat())).toInt().coerceIn(480, 1280))
        }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val imgTrackId = project.tracks.firstOrNull { it.type == StudioTrackType.IMAGE }?.id ?: project.tracks.first().id
            val newClip = TimelineClip(
                trackId = imgTrackId,
                mediaUri = uri.toString(),
                label = "Photo",
                isImage = true,
                transform = transform,
                colorGrade = grade,
            )
            val updated = project.copy(clips = listOf(newClip), updatedAtMs = System.currentTimeMillis())
            project = updated
            onSaveProject(updated)
        }
    }

    fun persistEdits() {
        val updatedClips = project.clips.map { c ->
            if (c.isImage) c.copy(transform = transform, colorGrade = grade) else c
        }
        val updated = project.copy(clips = updatedClips, background = bg, exportConfig = project.exportConfig.copy(imageFormat = exportFormat, imageQuality = exportQuality))
        project = updated
        onSaveProject(updated)
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFF0A0C0E))) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            IconButton(onClick = { persistEdits(); onBack() }) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }
            Text("Photo Studio", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
                    Icon(Icons.Filled.AddPhotoAlternate, contentDescription = "Pick photo", tint = Color.White)
                }
                Button(
                    enabled = sourceBitmap != null && !exporting,
                    onClick = {
                        persistEdits()
                        exporting = true
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                val full = PhotoRenderEngine.decodeSampled(context, primaryClip!!.mediaUri!!, maxDim = exportMaxDim)
                                    ?: return@withContext Result.failure<Pair<java.io.File, String?>>(IllegalStateException("Could not decode full-res image"))
                                val layers = if (overlayText.isNotBlank()) {
                                    listOf(
                                        TextLayerSpec(
                                            text = overlayText,
                                            fontFamily = selectedTextPreset.fontFamily,
                                            fontSizeSp = selectedTextPreset.defaultSizeSp,
                                            bold = selectedTextPreset.bold,
                                            colorHex = selectedTextPreset.colorHex,
                                            backgroundHex = selectedTextPreset.bgHex,
                                            shadowEnabled = selectedTextPreset.shadow,
                                        ),
                                    )
                                } else emptyList()
                                val rendered = PhotoRenderEngine.render(full, transform, grade, bg, layers)
                                PhotoRenderEngine.exportBitmap(context, rendered, project.name, exportFormat, exportQuality, saveToGallery = true)
                            }
                            exporting = false
                            res.onSuccess { (file, galleryUri) ->
                                onExportRecorded(
                                    ExportRecord(
                                        projectId = project.id,
                                        projectName = project.name,
                                        outputPath = file.absolutePath,
                                        galleryUri = galleryUri,
                                        width = previewBitmap?.width ?: 1080,
                                        height = previewBitmap?.height ?: 1080,
                                        fps = 0,
                                        codec = exportFormat,
                                        durationMs = 0L,
                                        sizeBytes = file.length(),
                                        isPhoto = true,
                                    ),
                                )
                                onShowToast("Saved $exportFormat to Gallery!")
                                StatusMediaManager.shareMediaFile(context, file, StatusMediaManager.mimeForExtension(file.extension), "Share photo")
                            }.onFailure {
                                onShowToast("Export failed: ${it.message}")
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                    modifier = Modifier.padding(end = 8.dp),
                ) {
                    Text(if (exporting) "…" else "Export", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Live preview canvas
        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(12.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (previewBitmap != null) {
                Image(
                    bitmap = previewBitmap.asImageBitmap(),
                    contentDescription = "Photo preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Filled.AddPhotoAlternate, null, tint = Color.Gray, modifier = Modifier.size(56.dp))
                    Text("Import a photo to start editing", color = Color.LightGray, fontSize = 15.sp)
                    Button(
                        onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                    ) { Text("Select Photo") }
                }
            }
        }

        // Tool tabs
        Row(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF14181B)).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            listOf("Presets", "Adjust", "Crop", "Text", "Background", "Output").forEachIndexed { idx, label ->
                WhatNextChip(label, activeTab == idx, { activeTab = idx })
            }
        }

        // Active panel
        Box(modifier = Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF111417)).padding(14.dp)) {
            when (activeTab) {
                0 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Color & Product Photography Presets", color = Color.LightGray, fontSize = 12.sp)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ColorPreset.entries.forEach { p ->
                            WhatNextChip(p.label, grade.preset == p, { grade = ColorGrade.forPreset(p) })
                        }
                    }
                    Text("Includes Furniture Warm, Sofa Studio, Electronics Crisp, Fashion Editorial, Business Ad, Luxury, and B&W.", color = Color.Gray, fontSize = 11.5.sp)
                }
                1 -> Column(modifier = Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp)) {
                    // Two compact scrollable slider rows
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Column(modifier = Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactSlider("Brightness", grade.brightness, -1f..1f) { grade = grade.copy(brightness = it) }
                            CompactSlider("Contrast", grade.contrast, -1f..1f) { grade = grade.copy(contrast = it) }
                            CompactSlider("Exposure", grade.exposure, -1f..1f) { grade = grade.copy(exposure = it) }
                        }
                        Column(modifier = Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactSlider("Saturation", grade.saturation, -1f..1f) { grade = grade.copy(saturation = it) }
                            CompactSlider("Temperature", grade.temperature, -1f..1f) { grade = grade.copy(temperature = it) }
                            CompactSlider("Tint", grade.tint, -1f..1f) { grade = grade.copy(tint = it) }
                        }
                        Column(modifier = Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactSlider("Highlights", grade.highlights, -1f..1f) { grade = grade.copy(highlights = it) }
                            CompactSlider("Shadows", grade.shadows, -1f..1f) { grade = grade.copy(shadows = it) }
                            CompactSlider("Sharpness", grade.sharpness, 0f..1f) { grade = grade.copy(sharpness = it) }
                        }
                        Column(modifier = Modifier.width(200.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CompactSlider("Vignette", grade.vignette, 0f..1f) { grade = grade.copy(vignette = it) }
                            CompactSlider("Grain", grade.grain, 0f..1f) { grade = grade.copy(grain = it) }
                            CompactSlider("Blur", grade.blur, 0f..1f) { grade = grade.copy(blur = it) }
                        }
                    }
                }
                2 -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { transform = transform.copy(rotationDeg = (transform.rotationDeg - 90f) % 360f) }) { Text("↺ 90°") }
                        FilledTonalButton(onClick = { transform = transform.copy(rotationDeg = (transform.rotationDeg + 90f) % 360f) }) { Text("↻ 90°") }
                        FilledTonalButton(onClick = { transform = transform.copy(flipH = !transform.flipH) }) { Text("Flip H") }
                        FilledTonalButton(onClick = { transform = transform.copy(flipV = !transform.flipV) }) { Text("Flip V") }
                    }
                    CompactSlider("Crop inset", transform.cropLeft, 0f..0.4f) {
                        transform = transform.copy(cropLeft = it, cropRight = it, cropTop = it, cropBottom = it)
                    }
                    CompactSlider("Perspective X", grade.perspectiveSkewX, -0.25f..0.25f) { grade = grade.copy(perspectiveSkewX = it) }
                }
                3 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = overlayText,
                        onValueChange = { overlayText = it },
                        label = { Text("Overlay text (EN / Hausa / العربية / 中文)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TypographyPreset.entries.forEach { tp ->
                            WhatNextChip(tp.label, selectedTextPreset == tp, { selectedTextPreset = tp })
                        }
                    }
                }
                4 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BackgroundType.entries.filter { it != BackgroundType.IMAGE }.forEach { bt ->
                            WhatNextChip(bt.label, bg.type == bt, { bg = bg.copy(type = bt) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(0xFF000000L, 0xFFFFFFFFL, 0xFF103529L, 0xFF1E293BL, 0xFF3E2723L, 0xFFF5F1EBL).forEach { col ->
                            Box(
                                Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(Color(col.toInt()))
                                    .clickable { bg = bg.copy(colorHex = col) },
                            )
                        }
                    }
                    CompactSlider("Canvas padding", bg.paddingPx.toFloat(), 0f..120f) { bg = bg.copy(paddingPx = it.toInt()) }
                }
                5 -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("JPEG", "PNG", "WEBP").forEach { fmt ->
                            WhatNextChip(fmt, exportFormat == fmt, { exportFormat = fmt })
                        }
                    }
                    CompactSlider("Quality ($exportQuality%)", exportQuality.toFloat(), 30f..100f) { exportQuality = it.toInt() }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(720, 1080, 1440, 2048).forEach { dim ->
                            WhatNextChip("${dim}px", exportMaxDim == dim, { exportMaxDim = dim })
                        }
                    }
                }
            }
        }
    }

    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            containerColor = colors.popup,
            title = { Text("Export in progress", color = colors.textPrimary) },
            text = { Text("Your photo is still exporting. Continue editing or leave now?", color = colors.textSecondary) },
            confirmButton = {
                TextButton(onClick = { showLeaveConfirm = false }) { Text("Stay", color = colors.accent) }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLeaveConfirm = false
                    onSaveProject(project.copy(crashDirty = false))
                    onBack()
                }) { Text("Leave", color = colors.danger) }
            },
        )
    }
}

@Composable
private fun CompactSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.LightGray, fontSize = 11.sp)
            Text("%.2f".format(value), color = Color(0xFF21C063), fontSize = 11.sp)
        }
        Slider(value = value.coerceIn(range.start, range.endInclusive), onValueChange = onChange, valueRange = range, modifier = Modifier.height(28.dp))
    }
}
