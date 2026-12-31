package com.whatnext.android.studio.engine

import android.content.Context
import android.graphics.*
import android.net.Uri
import android.os.Build
import com.whatnext.android.status.StatusMediaManager
import com.whatnext.android.studio.model.*
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs
import kotlin.random.Random

/**
 * Real bitmap rendering engine for the Professional Photo Editing Studio.
 * Supports crop, rotate, flip, perspective skew, full color grading, product photography
 * presets, blur, vignette, film grain, text overlays, backgrounds, resizing, and
 * JPEG/PNG/WebP quality-controlled export.
 */
object PhotoRenderEngine {
    fun decodeSampled(context: Context, uriOrPath: String, maxDim: Int = 2048): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openStream(context, uriOrPath)?.use { BitmapFactory.decodeStream(it, null, opts) }
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > maxDim * 2) sample *= 2
        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        openStream(context, uriOrPath)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
    }.getOrNull()

    private fun openStream(context: Context, uriOrPath: String) =
        if (uriOrPath.startsWith("content://") || uriOrPath.startsWith("file://")) {
            context.contentResolver.openInputStream(Uri.parse(uriOrPath))
        } else {
            File(uriOrPath).takeIf { it.exists() }?.inputStream()
        }

    /** Renders [source] with full transform, color grade, background, and text overlays. */
    fun render(
        source: Bitmap,
        transform: ClipTransform,
        grade: ColorGrade,
        background: CanvasBackground = CanvasBackground(),
        textLayers: List<TextLayerSpec> = emptyList(),
        outputWidth: Int? = null,
        outputHeight: Int? = null,
    ): Bitmap {
        // 1. Crop
        val cropL = (source.width * transform.cropLeft.coerceIn(0f, 0.45f)).toInt()
        val cropT = (source.height * transform.cropTop.coerceIn(0f, 0.45f)).toInt()
        val cropR = (source.width * (1f - transform.cropRight.coerceIn(0f, 0.45f))).toInt().coerceAtLeast(cropL + 10)
        val cropB = (source.height * (1f - transform.cropBottom.coerceIn(0f, 0.45f))).toInt().coerceAtLeast(cropT + 10)
        val cropped = Bitmap.createBitmap(source, cropL, cropT, cropR - cropL, cropB - cropT)

        // 2. Rotate, flip & perspective skew
        val matrix = Matrix()
        if (transform.flipH || transform.flipV) {
            matrix.postScale(if (transform.flipH) -1f else 1f, if (transform.flipV) -1f else 1f, cropped.width / 2f, cropped.height / 2f)
        }
        if (abs(transform.rotationDeg) > 0.1f) {
            matrix.postRotate(transform.rotationDeg)
        }
        if (abs(grade.perspectiveSkewX) > 0.01f || abs(grade.perspectiveSkewY) > 0.01f) {
            val w = cropped.width.toFloat()
            val h = cropped.height.toFloat()
            val sx = grade.perspectiveSkewX * w * 0.4f
            val sy = grade.perspectiveSkewY * h * 0.4f
            val poly = Matrix()
            poly.setPolyToPoly(
                floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h), 0,
                floatArrayOf(sx, sy, w - sx, sy, w, h, 0f, h), 0,
                4,
            )
            matrix.postConcat(poly)
        }
        val transformed = Bitmap.createBitmap(cropped, 0, 0, cropped.width, cropped.height, matrix, true)

        // 3. Target canvas
        val outW = (outputWidth ?: transformed.width).coerceAtLeast(64)
        val outH = (outputHeight ?: transformed.height).coerceAtLeast(64)
        val result = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)

        // Background
        when (background.type) {
            BackgroundType.GRADIENT -> {
                val bgPaint = Paint().apply {
                    shader = LinearGradient(0f, 0f, outW.toFloat(), outH.toFloat(), background.colorHex.toInt(), background.gradientEndHex.toInt(), Shader.TileMode.CLAMP)
                }
                canvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), bgPaint)
            }
            BackgroundType.BLUR -> {
                val blurredBg = fastBoxBlur(Bitmap.createScaledBitmap(transformed, (outW / 8).coerceAtLeast(16), (outH / 8).coerceAtLeast(16), true), 6)
                canvas.drawBitmap(blurredBg, null, Rect(0, 0, outW, outH), null)
                canvas.drawColor(android.graphics.Color.argb(60, 0, 0, 0))
            }
            else -> canvas.drawColor(background.colorHex.toInt())
        }

        // ColorMatrix composition
        val cm = buildColorMatrix(grade)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
            alpha = (transform.opacity * 255).toInt().coerceIn(0, 255)
        }

        val pad = background.paddingPx.coerceIn(0, minOf(outW, outH) / 4)
        val boxW = (outW - pad * 2).toFloat()
        val boxH = (outH - pad * 2).toFloat()
        val srcRatio = transformed.width.toFloat() / transformed.height.toFloat().coerceAtLeast(1f)
        val dstRatio = boxW / boxH.coerceAtLeast(1f)
        val drawW: Float
        val drawH: Float
        when (transform.fitMode) {
            FitMode.FILL -> if (srcRatio > dstRatio) {
                drawH = boxH; drawW = drawH * srcRatio
            } else {
                drawW = boxW; drawH = drawW / srcRatio
            }
            FitMode.STRETCH -> { drawW = boxW; drawH = boxH }
            FitMode.FIT -> if (srcRatio > dstRatio) {
                drawW = boxW; drawH = drawW / srcRatio
            } else {
                drawH = boxH; drawW = drawH * srcRatio
            }
        }
        val scaledW = drawW * transform.scale
        val scaledH = drawH * transform.scale
        val left = (outW - scaledW) / 2f + transform.posX * (outW / 2f)
        val top = (outH - scaledH) / 2f + transform.posY * (outH / 2f)
        canvas.drawBitmap(transformed, null, RectF(left, top, left + scaledW, top + scaledH), paint)

        // Optional blur overlay pass
        val finalBitmap = if (grade.blur > 0.05f) {
            fastBoxBlur(result, (grade.blur * 10f).toInt().coerceIn(1, 10))
        } else result

        val outCanvas = Canvas(finalBitmap)

        // Fade lift
        if (grade.fade > 0.02f) {
            outCanvas.drawColor(Color.argb((grade.fade * 65).toInt().coerceIn(0, 110), 230, 226, 220))
        }

        // Vignette
        if (grade.vignette > 0.02f) {
            val radius = maxOf(outW, outH) * 0.72f
            val vPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    outW / 2f, outH / 2f, radius,
                    intArrayOf(Color.TRANSPARENT, Color.argb((grade.vignette * 210).toInt().coerceIn(0, 230), 0, 0, 0)),
                    floatArrayOf(0.42f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            outCanvas.drawRect(0f, 0f, outW.toFloat(), outH.toFloat(), vPaint)
        }

        // Film grain
        if (grade.grain > 0.02f) {
            val gPaint = Paint().apply { strokeWidth = 1.5f }
            val count = (outW * outH * grade.grain * 0.008f).toInt().coerceIn(400, 18000)
            val rng = Random(42)
            for (i in 0 until count) {
                val x = rng.nextInt(outW).toFloat()
                val y = rng.nextInt(outH).toFloat()
                val alpha = (grade.grain * rng.nextInt(25, 95)).toInt().coerceIn(5, 110)
                gPaint.color = if (rng.nextBoolean()) Color.argb(alpha, 255, 255, 255) else Color.argb(alpha, 0, 0, 0)
                outCanvas.drawPoint(x, y, gPaint)
            }
        }

        // Text overlays
        val scaleRatio = outW / 1080f
        textLayers.forEach { spec ->
            if (spec.text.isNotBlank()) {
                val tPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = spec.colorHex.toInt()
                    textSize = spec.fontSizeSp * 2.4f * scaleRatio
                    typeface = when (spec.fontFamily) {
                        "serif" -> Typeface.create(Typeface.SERIF, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                        "mono" -> Typeface.create(Typeface.MONOSPACE, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                        else -> Typeface.create(Typeface.SANS_SERIF, if (spec.bold) Typeface.BOLD else Typeface.NORMAL)
                    }
                    textAlign = Paint.Align.CENTER
                    if (spec.shadowEnabled) setShadowLayer(8f * scaleRatio, 2f * scaleRatio, 3f * scaleRatio, Color.argb(180, 0, 0, 0))
                }
                val lines = spec.text.lines()
                val yBase = outH * 0.82f - ((lines.size - 1) * tPaint.textSize * 1.15f)
                lines.forEachIndexed { idx, line ->
                    val y = yBase + idx * tPaint.textSize * 1.15f
                    spec.backgroundHex?.let { bg ->
                        val w = tPaint.measureText(line)
                        val padX = 24f * scaleRatio
                        val bgP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg.toInt() }
                        outCanvas.drawRoundRect(outW / 2f - w / 2f - padX, y - tPaint.textSize, outW / 2f + w / 2f + padX, y + 16f * scaleRatio, 14f * scaleRatio, 14f * scaleRatio, bgP)
                    }
                    outCanvas.drawText(line, outW / 2f, y, tPaint)
                }
            }
        }
        return finalBitmap
    }

    /** Builds a combined Android [ColorMatrix] from [ColorGrade]. */
    fun buildColorMatrix(g: ColorGrade): ColorMatrix {
        val result = ColorMatrix()

        // Saturation
        val sat = ColorMatrix().apply { setSaturation((1f + g.saturation).coerceIn(0f, 2.5f)) }
        result.postConcat(sat)

        // Contrast + Brightness + Exposure + Highlights/Shadows + Warmth/Tint + RGB gains
        val c = (1f + g.contrast + g.sharpness * 0.12f).coerceIn(0.2f, 2.5f)
        val t = (1f - c) * 128f + (g.brightness * 90f) + (g.exposure * 110f) + (g.highlights * 18f) + (g.shadows * 22f)
        val r = (g.redGain + g.temperature * 0.25f).coerceIn(0.2f, 2.0f) * c
        val gr = (g.greenGain - g.tint * 0.18f).coerceIn(0.2f, 2.0f) * c
        val b = (g.blueGain - g.temperature * 0.25f).coerceIn(0.2f, 2.0f) * c

        val adj = ColorMatrix(
            floatArrayOf(
                r, 0f, 0f, 0f, t,
                0f, gr, 0f, 0f, t,
                0f, 0f, b, 0f, t,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
        result.postConcat(adj)

        // Hue rotation approximation
        if (abs(g.hueDeg) > 0.5f) {
            val rad = Math.toRadians(g.hueDeg.toDouble())
            val cos = Math.cos(rad).toFloat()
            val sin = Math.sin(rad).toFloat()
            val hue = ColorMatrix(
                floatArrayOf(
                    0.213f + cos * 0.787f - sin * 0.213f, 0.715f - cos * 0.715f - sin * 0.715f, 0.072f - cos * 0.072f + sin * 0.928f, 0f, 0f,
                    0.213f - cos * 0.213f + sin * 0.143f, 0.715f + cos * 0.285f + sin * 0.140f, 0.072f - cos * 0.072f - sin * 0.283f, 0f, 0f,
                    0.213f - cos * 0.213f - sin * 0.787f, 0.715f - cos * 0.715f + sin * 0.715f, 0.072f + cos * 0.928f + sin * 0.072f, 0f, 0f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            result.postConcat(hue)
        }
        return result
    }

    /** Fast lightweight blur suitable for preview & background bokeh without RenderScript. */
    fun fastBoxBlur(src: Bitmap, radius: Int): Bitmap {
        val factor = (radius / 2).coerceIn(2, 12)
        val sw = (src.width / factor).coerceAtLeast(16)
        val sh = (src.height / factor).coerceAtLeast(16)
        val down = Bitmap.createScaledBitmap(src, sw, sh, true)
        return Bitmap.createScaledBitmap(down, src.width, src.height, true)
    }

    /** Saves a rendered [Bitmap] to app exports and optionally to MediaStore Gallery. */
    fun exportBitmap(
        context: Context,
        bitmap: Bitmap,
        name: String,
        format: String = "JPEG",
        quality: Int = 92,
        saveToGallery: Boolean = true,
    ): Result<Pair<File, String?>> = runCatching {
        val ext: String
        val mime: String
        val compressFmt: Bitmap.CompressFormat
        when (format.uppercase()) {
            "PNG" -> { ext = "png"; mime = "image/png"; compressFmt = Bitmap.CompressFormat.PNG }
            "WEBP" -> {
                ext = "webp"; mime = "image/webp"
                compressFmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            }
            else -> { ext = "jpg"; mime = "image/jpeg"; compressFmt = Bitmap.CompressFormat.JPEG }
        }
        val dir = File(context.filesDir, "studio_exports").apply { mkdirs() }
        val safe = name.replace(Regex("[^A-Za-z0-9_-]"), "_").take(32).ifBlank { "PLife_Photo" }
        val outFile = File(dir, "${safe}_${System.currentTimeMillis()}.$ext")
        FileOutputStream(outFile).use { out ->
            bitmap.compress(compressFmt, quality.coerceIn(10, 100), out)
        }
        val galleryUri = if (saveToGallery) {
            StatusMediaManager.saveFileToGallery(context, outFile, mime, "P Life Studio").pathOrUri
        } else null
        outFile to galleryUri
    }
}
