package com.whatnext.android.status

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Size
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.whatnext.android.ui.theme.LocalWhatNextColors
import com.whatnext.android.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private data class GalleryMediaItem(
    val uri: Uri,
    val isVideo: Boolean,
    val durationMs: Long = 0L,
    val name: String = "",
    val dateAdded: Long = 0L,
    val localFile: File? = null,
)

private enum class PickerFilter(val label: String) {
    RECENTS("Recents"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    SAVED("Saved Media"),
}

/**
 * Minimal WhatsApp-style "Add status" bottom sheet matching the supplied screenshot:
 *   - Clean header: Close (X), "Add status"
 *   - Quick action tiles: Text, Camera, Saved
 *   - Album dropdown (Recents / Photos / Videos / Saved Media)
 *   - Clean 3-column media grid (MediaStore when permitted, Photo Picker fallback otherwise)
 * Selecting any photo or video opens the embedded 9:16 editor directly.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddStatusSheet(
    onDismiss: () -> Unit,
    onPickTextStatus: () -> Unit,
    onPickMedia: (Uri, Boolean, String) -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalWhatNextColors.current
    val context = LocalContext.current

    var filter by remember { mutableStateOf(PickerFilter.RECENTS) }
    var showFilterMenu by remember { mutableStateOf(false) }
    var items by remember { mutableStateOf<List<GalleryMediaItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }

    val requiredPerms = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    var hasMediaPerm by remember {
        mutableStateOf(
            requiredPerms.any {
                ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
            },
        )
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        hasMediaPerm = res.values.any { it }
    }

    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val mime = context.contentResolver.getType(uri).orEmpty()
            onPickMedia(uri, mime.startsWith("video/"), uri.lastPathSegment ?: "Status media")
        }
    }

    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) onPickMedia(uri, false, "Camera Photo")
    }

    val captureVideoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CaptureVideo()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) onPickMedia(uri, true, "Camera Video")
    }

    fun launchCamera(video: Boolean) {
        runCatching {
            val dir = File(context.cacheDir, "studio_cache").apply { mkdirs() }
            val ext = if (video) "mp4" else "jpg"
            val f = File(dir, "status_cam_${System.currentTimeMillis()}.$ext")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
            pendingCameraUri = uri
            if (video) captureVideoLauncher.launch(uri) else takePictureLauncher.launch(uri)
        }.onFailure {
            onShowToast("Camera could not be opened: ${it.message}")
        }
    }

    LaunchedEffect(filter, hasMediaPerm) {
        loading = true
        items = withContext(Dispatchers.IO) {
            if (filter == PickerFilter.SAVED) {
                StatusMediaManager.listSavedStatusMedia(context).map { saved ->
                    GalleryMediaItem(
                        uri = Uri.fromFile(saved.file),
                        isVideo = saved.isVideo,
                        name = saved.name,
                        dateAdded = saved.lastModifiedMs / 1000L,
                        localFile = saved.file,
                    )
                }
            } else if (hasMediaPerm) {
                loadMediaStoreRecents(context, filter)
            } else {
                emptyList()
            }
        }
        loading = false
    }

    BackHandler(onBack = onDismiss)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = colors.bgPanel,
        dragHandle = { BottomSheetDefaults.DragHandle(color = colors.textFaint.copy(alpha = 0.4f)) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .padding(horizontal = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top bar: X + Add status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close", tint = colors.textPrimary)
                }
                Text("Add status", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                IconButton(onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) }) {
                    Icon(Icons.Filled.PhotoLibrary, contentDescription = "Browse all media", tint = colors.textPrimary)
                }
            }

            // 3 compact action tiles: Text, Camera, Saved
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                QuickStatusTile(Icons.Filled.Edit, "Text", Modifier.weight(1f), onClick = onPickTextStatus)
                QuickStatusTile(Icons.Filled.CameraAlt, "Camera", Modifier.weight(1f), onClick = { launchCamera(video = false) })
                QuickStatusTile(Icons.Filled.BookmarkBorder, "Saved", Modifier.weight(1f), onClick = { filter = PickerFilter.SAVED })
            }

            // Album filter dropdown
            Box(modifier = Modifier.padding(horizontal = 4.dp)) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { showFilterMenu = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(filter.label, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(expanded = showFilterMenu, onDismissRequest = { showFilterMenu = false }, containerColor = colors.popup) {
                    PickerFilter.entries.forEach { f ->
                        DropdownMenuItem(
                            text = { Text(f.label, color = colors.textPrimary) },
                            onClick = { filter = f; showFilterMenu = false },
                        )
                    }
                }
            }

            if (loading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
                }
            } else if (!hasMediaPerm && filter != PickerFilter.SAVED) {
                Column(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Icon(Icons.Filled.PermMedia, null, tint = colors.textSecondary, modifier = Modifier.size(48.dp))
                    Text("Choose a photo or video", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Pick directly with the Android Photo Picker or allow media access to show recent thumbnails here.",
                        color = colors.textSecondary,
                        fontSize = 13.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) },
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.onAccent),
                        ) { Text("Pick media") }
                        OutlinedButton(onClick = { permLauncher.launch(requiredPerms) }) {
                            Text("Show recents", color = colors.accent)
                        }
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    contentPadding = PaddingValues(bottom = 24.dp),
                ) {
                    if (filter != PickerFilter.SAVED) {
                        item(key = "tile_camera_photo") {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(0.82f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.bgTile)
                                    .clickable { launchCamera(video = false) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Filled.CameraAlt, null, tint = colors.textPrimary, modifier = Modifier.size(26.dp))
                                    Text("Photo", color = colors.textSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                        item(key = "tile_camera_video") {
                            Box(
                                modifier = Modifier
                                    .aspectRatio(0.82f)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.bgTile)
                                    .clickable { launchCamera(video = true) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Icon(Icons.Filled.Videocam, null, tint = colors.textPrimary, modifier = Modifier.size(26.dp))
                                    Text("Video", color = colors.textSecondary, fontSize = 11.sp)
                                }
                            }
                        }
                    }
                    items(items, key = { it.uri.toString() }) { item ->
                        MediaGridTile(item = item, onClick = { onPickMedia(item.uri, item.isVideo, item.name) })
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickStatusTile(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = modifier
            .height(68.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.bgTile)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = label, tint = colors.textPrimary, modifier = Modifier.size(22.dp))
        Spacer(Modifier.height(4.dp))
        Text(label, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MediaGridTile(item: GalleryMediaItem, onClick: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalWhatNextColors.current
    var thumb by remember(item.uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(item.uri) {
        thumb = withContext(Dispatchers.IO) {
            runCatching {
                if (item.localFile != null && !item.isVideo) {
                    android.graphics.BitmapFactory.decodeFile(item.localFile.absolutePath)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    context.contentResolver.loadThumbnail(item.uri, Size(320, 320), null)
                } else null
            }.getOrNull()
        }
    }

    Box(
        modifier = Modifier
            .aspectRatio(0.82f)
            .clip(RoundedCornerShape(4.dp))
            .background(colors.bgTile)
            .clickable(onClick = onClick),
    ) {
        if (thumb != null) {
            Image(
                bitmap = thumb!!.asImageBitmap(),
                contentDescription = item.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                if (item.isVideo) Icons.Filled.Videocam else Icons.Filled.Image,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.align(Alignment.Center).size(26.dp),
            )
        }
        if (item.isVideo) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 5.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Filled.Videocam, null, tint = Color.White, modifier = Modifier.size(12.dp))
                if (item.durationMs > 0L) {
                    Text(FormatUtils.formatDuration((item.durationMs / 1000L).toInt()), color = Color.White, fontSize = 10.sp)
                }
            }
        }
    }
}

private fun loadMediaStoreRecents(context: Context, filter: PickerFilter): List<GalleryMediaItem> {
    val out = mutableListOf<GalleryMediaItem>()
    fun queryImages() {
        runCatching {
            val cols = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATE_ADDED)
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                cols,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { cur ->
                val idCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cur.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                var count = 0
                while (cur.moveToNext() && count < 60) {
                    val id = cur.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    out += GalleryMediaItem(uri, isVideo = false, name = cur.getString(nameCol) ?: "Photo", dateAdded = cur.getLong(dateCol))
                    count++
                }
            }
        }
    }
    fun queryVideos() {
        runCatching {
            val cols = arrayOf(MediaStore.Video.Media._ID, MediaStore.Video.Media.DISPLAY_NAME, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DURATION)
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                cols,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC",
            )?.use { cur ->
                val idCol = cur.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_ADDED)
                val durCol = cur.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                var count = 0
                while (cur.moveToNext() && count < 40) {
                    val id = cur.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    out += GalleryMediaItem(uri, isVideo = true, durationMs = cur.getLong(durCol), name = cur.getString(nameCol) ?: "Video", dateAdded = cur.getLong(dateCol))
                    count++
                }
            }
        }
    }
    when (filter) {
        PickerFilter.PHOTOS -> queryImages()
        PickerFilter.VIDEOS -> queryVideos()
        else -> { queryImages(); queryVideos() }
    }
    return out.sortedByDescending { it.dateAdded }.take(90)
}
