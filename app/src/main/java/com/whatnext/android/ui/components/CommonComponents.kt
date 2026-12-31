package com.whatnext.android.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.whatnext.android.model.DeliveryState
import com.whatnext.android.ui.theme.LocalWhatNextColors
import java.io.File

@Composable
fun rememberBase64Bitmap(b64: String?): Bitmap? = remember(b64) {
    if (b64.isNullOrBlank()) null
    else runCatching {
        val bytes = Base64.decode(b64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()
}

@Composable
fun rememberAssetBitmap(assetName: String?): Bitmap? {
    val ctx = LocalContext.current
    return remember(assetName) {
        if (assetName.isNullOrBlank()) null
        else runCatching { ctx.assets.open(assetName).use { BitmapFactory.decodeStream(it) } }.getOrNull()
    }
}

@Composable
fun rememberFileBitmap(path: String?): Bitmap? = remember(path) {
    if (path.isNullOrBlank() || !File(path).exists()) null
    else runCatching { BitmapFactory.decodeFile(path) }.getOrNull()
}

@Composable
fun WhatNextAvatar(
    name: String,
    seed: Int,
    size: Dp = 49.dp,
    photoB64: String? = null,
    isGroup: Boolean = false,
    isChannel: Boolean = false,
    isMetaAi: Boolean = false,
    isOwn: Boolean = false,
    online: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWhatNextColors.current
    val bmp = rememberBase64Bitmap(photoB64)
    val pair = if (isOwn || isChannel) colors.ownAvatarPair else colors.avatarPair(seed)

    Box(modifier = modifier.size(size)) {
        when {
            isMetaAi -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(
                            Brush.sweepGradient(
                                listOf(Color(0xFF0091FF), Color(0xFF8B5CF6), Color(0xFFEC4899), Color(0xFF06CF9C), Color(0xFF0091FF)),
                            ),
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Canvas(modifier = Modifier.size(size * 0.72f)) {
                        drawCircle(color = colors.bgPanel, radius = this.size.minDimension * 0.42f)
                        drawCircle(
                            brush = Brush.linearGradient(listOf(Color(0xFF3B82F6), Color(0xFF06CF9C))),
                            radius = this.size.minDimension * 0.46f,
                            style = Stroke(width = this.size.minDimension * 0.14f),
                        )
                    }
                }
            }
            bmp != null -> {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                )
            }
            else -> {
                Box(
                    modifier = Modifier.fillMaxSize().clip(CircleShape).background(pair.disc),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isGroup) {
                        Icon(Icons.Filled.Groups, contentDescription = null, tint = pair.glyph, modifier = Modifier.size(size * 0.56f))
                    } else if (isChannel) {
                        Icon(Icons.Filled.Campaign, contentDescription = null, tint = pair.glyph, modifier = Modifier.size(size * 0.56f))
                    } else {
                        val initials = name.trim().split(Regex("\\s+")).take(2).mapNotNull { it.firstOrNull()?.uppercaseChar() }.joinToString("")
                        if (initials.isNotEmpty() && !isOwn) {
                            Text(
                                text = initials,
                                color = pair.glyph,
                                fontSize = (size.value * 0.36f).sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        } else {
                            Icon(Icons.Filled.Person, contentDescription = null, tint = pair.glyph, modifier = Modifier.size(size * 0.62f))
                        }
                    }
                }
            }
        }
        if (online && !isGroup && !isChannel && !isMetaAi) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(size * 0.27f)
                    .clip(CircleShape)
                    .background(colors.bgPanel)
                    .padding(2.dp)
                    .clip(CircleShape)
                    .background(colors.accent),
            )
        }
    }
}

@Composable
fun VerifiedBadge(size: Dp = 16.dp, isMetaAi: Boolean = false) {
    val tint = if (isMetaAi) Color(0xFF0091FF) else LocalWhatNextColors.current.accent
    Icon(
        imageVector = Icons.Filled.Verified,
        contentDescription = "Verified",
        tint = tint,
        modifier = Modifier.size(size),
    )
}

@Composable
fun DeliveryTicks(state: DeliveryState?, size: Dp = 16.dp, onAccentBg: Boolean = false) {
    val colors = LocalWhatNextColors.current
    if (state == null) return
    val baseTint = if (onAccentBg) colors.onAccent.copy(alpha = 0.7f) else colors.textSecondary
    val icon: ImageVector
    val tint: Color
    when (state) {
        DeliveryState.SENDING -> { icon = Icons.Filled.Schedule; tint = baseTint }
        DeliveryState.FAILED -> { icon = Icons.Filled.ErrorOutline; tint = colors.danger }
        DeliveryState.SENT -> { icon = Icons.Filled.Done; tint = baseTint }
        DeliveryState.DELIVERED -> { icon = Icons.Filled.DoneAll; tint = baseTint }
        DeliveryState.READ -> { icon = Icons.Filled.DoneAll; tint = colors.tickRead }
    }
    Icon(imageVector = icon, contentDescription = state.name, tint = tint, modifier = Modifier.size(size))
}

@Composable
fun WhatNextChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    leadingDotColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    val colors = LocalWhatNextColors.current
    val bg = if (selected) colors.chipActive else colors.bgPanel
    val fg = if (selected) (if (colors.isDark) colors.navSelectedGlyph else colors.accent) else colors.textSecondary
    val ring = if (selected) Color.Transparent else colors.chipRing()

    Row(
        modifier = modifier
            .height(32.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .border(1.dp, ring, RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (leadingDotColor != null) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(leadingDotColor))
        }
        Text(
            text = label,
            color = fg,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
fun WhatNextSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = LocalWhatNextColors.current
    val track = if (checked) colors.accent else colors.switchOffTrack()
    val thumb = if (checked) colors.onAccent else colors.switchOffThumb()
    Box(
        modifier = Modifier
            .width(46.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(track)
            .clickable { onCheckedChange(!checked) }
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .align(if (checked) Alignment.CenterEnd else Alignment.CenterStart)
                .clip(CircleShape)
                .background(thumb),
        )
    }
}

@Composable
fun EmptyPlaceholder(icon: ImageVector, title: String, subtitle: String = "") {
    val colors = LocalWhatNextColors.current
    Column(
        modifier = Modifier.fillMaxWidth().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier.size(64.dp).clip(CircleShape).background(colors.bgTile),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(14.dp))
        Text(title, color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (subtitle.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(subtitle, color = colors.textSecondary, fontSize = 13.sp, textAlign = TextAlign.Center)
        }
    }
}

/** Subtle repeating WhatsApp doodle pattern drawn purely on Canvas. */
@Composable
fun DoodleBandBackground(modifier: Modifier = Modifier, tint: Color? = null) {
    val colors = LocalWhatNextColors.current
    val lineColor = tint ?: colors.textPrimary.copy(alpha = if (colors.isDark) 0.05f else 0.06f)
    Canvas(modifier = modifier) {
        val step = 48.dp.toPx()
        var y = 16f
        var row = 0
        while (y < size.height + step) {
            var x = if (row % 2 == 0) 16f else 40f
            while (x < size.width + step) {
                when ((row + (x / step).toInt()) % 4) {
                    0 -> drawCircle(lineColor, radius = 8f, center = Offset(x, y), style = Stroke(2f))
                    1 -> drawLine(lineColor, Offset(x - 8f, y - 6f), Offset(x + 8f, y + 6f), strokeWidth = 2f)
                    2 -> drawCircle(lineColor, radius = 4f, center = Offset(x, y))
                    else -> {
                        drawLine(lineColor, Offset(x - 6f, y), Offset(x + 6f, y), strokeWidth = 2f)
                        drawLine(lineColor, Offset(x, y - 6f), Offset(x, y + 6f), strokeWidth = 2f)
                    }
                }
                x += step
            }
            y += step
            row++
        }
    }
}
