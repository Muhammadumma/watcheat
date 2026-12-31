package com.whatnext.android.studio.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.studio.model.StudioProject
import com.whatnext.android.studio.model.StudioProjectType
import com.whatnext.android.ui.components.EmptyPlaceholder
import com.whatnext.android.ui.components.rememberFileBitmap
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils

/**
 * CapCut-inspired Studio Home screen with Create Status (9:16), New Video/Photo Project,
 * Blank Canvas, Quick Tools, crash-recovery draft banner, and persistent Recent/Draft projects.
 */
@Composable
fun StudioHomeScreen(
    projects: List<StudioProject>,
    crashRecoveryProject: StudioProject?,
    onCreateStatus: () -> Unit,
    onNewVideoProject: () -> Unit,
    onNewPhotoProject: () -> Unit,
    onNewBlankCanvas: () -> Unit,
    onOpenProject: (StudioProject) -> Unit,
    onDuplicateProject: (StudioProject) -> Unit,
    onRenameProject: (StudioProject, String) -> Unit,
    onDeleteProject: (StudioProject) -> Unit,
    onOpenTools: () -> Unit,
    onDismissRecovery: () -> Unit,
) {
    val colors = LocalWhatNextColors.current
    var filterTab by remember { mutableIntStateOf(0) } // 0=All, 1=Drafts, 2=Video, 3=Photo
    var renameTarget by remember { mutableStateOf<StudioProject?>(null) }
    var menuTarget by remember { mutableStateOf<StudioProject?>(null) }

    val filtered = remember(projects, filterTab) {
        when (filterTab) {
            1 -> projects.filter { it.isDraft }
            2 -> projects.filter { it.type == StudioProjectType.VIDEO || it.type == StudioProjectType.WHATSAPP_STATUS }
            3 -> projects.filter { it.type == StudioProjectType.PHOTO }
            else -> projects
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(colors.bgPanel),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 100.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth().height(46.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("Studio", color = colors.textPrimary, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Pro Video & Photo Production", color = colors.textSecondary, fontSize = 12.sp)
                }
                IconButton(onClick = onOpenTools) {
                    Icon(Icons.Filled.Build, contentDescription = "Smart Media Tools", tint = colors.accent)
                }
            }
        }

        // Crash recovery banner
        if (crashRecoveryProject != null) {
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.warning.copy(alpha = 0.16f))
                        .border(1.dp, colors.warning.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Filled.Restore, null, tint = colors.warning)
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Recover draft?", color = colors.textPrimary, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                        Text(crashRecoveryProject.name, color = colors.textSecondary, fontSize = 12.sp, maxLines = 1)
                    }
                    TextButton(onClick = onDismissRecovery) { Text("Ignore", color = colors.textSecondary, fontSize = 12.sp) }
                    Button(
                        onClick = { onOpenProject(crashRecoveryProject) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.warning, contentColor = Color.Black),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    ) { Text("Resume", fontSize = 12.sp) }
                }
            }
        }

        // Hero Create Status (9:16) card
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF0E7A45), Color(0xFF1A3429), Color(0xFF0B1014))))
                    .clickable(onClick = onCreateStatus)
                    .padding(18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("CREATE STATUS (9:16)", color = Color(0xFF7CF0A8), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                        Text("Edit & Post to WhatsApp", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Text("Full multitrack timeline, color grading, animated text, music & high-quality export.", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(
                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xFF21C063)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Create Status", tint = Color.Black, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }

        // Primary creation tiles
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StudioActionCard(Icons.Filled.MovieCreation, "New Video", "Multitrack", Color(0xFF3D9BF5), Modifier.weight(1f), onNewVideoProject)
                StudioActionCard(Icons.Filled.PhotoFilter, "Photo Studio", "Product & Pro", Color(0xFFA87EF0), Modifier.weight(1f), onNewPhotoProject)
                StudioActionCard(Icons.Filled.CropPortrait, "Blank Canvas", "Custom ratio", Color(0xFFF58C3D), Modifier.weight(1f), onNewBlankCanvas)
            }
        }

        // Quick tools strip
        item {
            Text("Quick editing tools", color = colors.textSecondary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuickToolChip(Icons.Filled.Speed, "Speed Curves", onNewVideoProject)
                QuickToolChip(Icons.Filled.Palette, "Color Grade", onNewPhotoProject)
                QuickToolChip(Icons.Filled.Subtitles, "SRT Captions", onNewVideoProject)
                QuickToolChip(Icons.Filled.Audiotrack, "Audio Extract", onOpenTools)
                QuickToolChip(Icons.Filled.Compress, "Compress", onOpenTools)
                QuickToolChip(Icons.Filled.AutoFixHigh, "Sofa / Product", onNewPhotoProject)
            }
        }

        // Filter bar + Projects heading
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Projects (${filtered.size})", color = colors.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "Drafts", "Video", "Photo").forEachIndexed { idx, label ->
                    FilterChip(
                        selected = filterTab == idx,
                        onClick = { filterTab = idx },
                        label = { Text(label, fontSize = 12.sp) },
                    )
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                EmptyPlaceholder(
                    Icons.Filled.VideoLibrary,
                    "No studio projects yet",
                    "Create a 9:16 WhatsApp Status, a multitrack Video project, or open the Photo Studio.",
                )
            }
        } else {
            items(filtered, key = { it.id }) { proj ->
                val bmp = rememberFileBitmap(proj.thumbnailPath)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.bgTile)
                        .clickable { onOpenProject(proj) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(10.dp)).background(colors.bgPanelAlt),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (bmp != null) {
                            Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                        } else {
                            Icon(
                                when (proj.type) {
                                    StudioProjectType.PHOTO -> Icons.Filled.Image
                                    StudioProjectType.WHATSAPP_STATUS -> Icons.Filled.TrackChanges
                                    else -> Icons.Filled.Movie
                                },
                                null,
                                tint = colors.accent,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(proj.name, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val dur = if (proj.type == StudioProjectType.PHOTO) "Photo" else FormatUtils.formatDuration((proj.totalDurationMs / 1000L).toInt())
                        Text(
                            "$dur • ${proj.aspectRatio.ratioW}:${proj.aspectRatio.ratioH} • ${proj.clips.size} clip(s)",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                        Text(
                            "Edited ${FormatUtils.formatChatListTime(proj.updatedAtMs / 1000L)}" + if (proj.isDraft) " • Draft" else "",
                            color = colors.textFaint,
                            fontSize = 11.sp,
                        )
                    }
                    Box {
                        IconButton(onClick = { menuTarget = proj }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Project menu", tint = colors.textSecondary)
                        }
                        DropdownMenu(expanded = menuTarget?.id == proj.id, onDismissRequest = { menuTarget = null }) {
                            DropdownMenuItem(text = { Text("Continue editing") }, onClick = { menuTarget = null; onOpenProject(proj) })
                            DropdownMenuItem(text = { Text("Duplicate") }, onClick = { menuTarget = null; onDuplicateProject(proj) })
                            DropdownMenuItem(text = { Text("Rename") }, onClick = { menuTarget = null; renameTarget = proj })
                            DropdownMenuItem(text = { Text("Delete", color = colors.danger) }, onClick = { menuTarget = null; onDeleteProject(proj) })
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { proj ->
        var text by remember(proj.id) { mutableStateOf(proj.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = colors.popup,
            title = { Text("Rename project", color = colors.textPrimary) },
            text = { OutlinedTextField(text, { text = it }, label = { Text("Project name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { onRenameProject(proj, text); renameTarget = null }) { Text("Save", color = colors.accent) }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StudioActionCard(icon: ImageVector, title: String, subtitle: String, tint: Color, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(colors.bgTile)
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(22.dp))
        }
        Text(title, color = colors.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text(subtitle, color = colors.textFaint, fontSize = 10.5.sp, maxLines = 1)
    }
}

@Composable
private fun QuickToolChip(icon: ImageVector, label: String, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Surface(
        color = colors.bgPanelAlt,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(icon, contentDescription = label, tint = colors.accent, modifier = Modifier.size(16.dp))
            Text(label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}
