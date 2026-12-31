package com.whatnext.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Which color scheme is active (mirrors core::theme::ThemeId). */
enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    AUTO("System / Auto");

    companion object {
        fun fromString(s: String?): ThemeMode = when (s?.lowercase()) {
            "light" -> LIGHT
            "auto", "system" -> AUTO
            else -> DARK
        }
    }
}

/** Five directed accent choices (mirrors core::theme::custom::AccentChoice). */
enum class AccentChoice(val label: String) {
    GREEN("Green"),
    BLUE("Blue"),
    PURPLE("Purple"),
    ORANGE("Orange"),
    PINK("Pink");

    fun resolve(dark: Boolean, baseAccent: Color): Color = when (this) {
        GREEN -> baseAccent
        BLUE -> if (dark) Color(0xFF3D9BF5) else Color(0xFF0B6EC9)
        PURPLE -> if (dark) Color(0xFFA87EF0) else Color(0xFF6D3FC9)
        ORANGE -> if (dark) Color(0xFFF58C3D) else Color(0xFFC95A0B)
        PINK -> if (dark) Color(0xFFF05E9E) else Color(0xFFC2185B)
    }
}

/** Chat wallpaper preset. */
enum class WallpaperPreset(val label: String) {
    DEFAULT("Default"),
    DOODLE("WhatsApp Doodle"),
    DEEP_TEAL("Deep Teal"),
    MIDNIGHT("Midnight"),
    WARM_SAND("Warm Sand"),
    FOREST("Forest"),
    SLATE("Slate"),
    ROSE("Muted Rose"),
}

data class CustomGradient(val from: Color, val to: Color) {
    val midpoint: Color get() = mixColor(from, to, 0.5f)
}

/** Runtime corner-radius ladder (mirrors core::theme::custom::RadiusTokens). */
data class WhatNextRadius(
    val panel: Float = 16f,
    val dialog: Float = 32f,
    val sheet: Float = 24f,
    val button: Float = 22f,
    val buttonMedium: Float = 18f,
    val small: Float = 12f,
    val micro: Float = 8f,
    val bubble: Float = 12f,
    val tiny: Float = 4f,
    val hairline: Float = 2f,
) {
    companion object {
        val NATIVE = WhatNextRadius()

        fun scaled(scale: Float): WhatNextRadius {
            val s = scale.coerceIn(0f, 2f)
            fun step(base: Float): Float = (base * s).roundToInt().coerceIn(0, 64).toFloat()
            val p = step(16f)
            return WhatNextRadius(
                panel = p,
                dialog = max(step(32f), p),
                sheet = step(24f),
                button = step(22f),
                buttonMedium = step(18f),
                small = step(12f),
                micro = step(8f),
                bubble = step(12f),
                tiny = 4f,
                hairline = 2f,
            )
        }
    }
}

data class ContrastWarning(val pair: String, val ratioX100: Int)

/** Opt-in Custom Theme (mirrors core::theme::custom::CustomTheme). */
data class CustomThemeConfig(
    val enabled: Boolean = false,
    val accent: AccentChoice = AccentChoice.GREEN,
    val gradientEnabled: Boolean = false,
    val gradientFrom: String = "#21C063",
    val gradientTo: String = "#06CF9C",
    val radiusScaleX100: Int = 100,
    val surfaceHex: String? = null,
    val bubbleInHex: String? = null,
    val bubbleOutHex: String? = null,
    val textPrimaryHex: String? = null,
    val saturation: Float = 1.0f,
    val contrast: Float = 1.0f,
    val wallpaper: WallpaperPreset = WallpaperPreset.DEFAULT,
) {
    val radiusScale: Float
        get() = if (radiusScaleX100 == 0) 1f else radiusScaleX100.coerceIn(25, 200) / 100f

    val gradient: CustomGradient?
        get() {
            if (!gradientEnabled) return null
            val f = parseHexColor(gradientFrom) ?: return null
            val t = parseHexColor(gradientTo) ?: return null
            return CustomGradient(f, t)
        }
}

data class AvatarPair(val disc: Color, val glyph: Color)

/** Exact WhatNext semantic colors ported 1:1 from crates/gpui/src/theme.rs and crates/core/src/theme.rs. */
data class WhatNextColors(
    val isDark: Boolean,
    val bgApp: Color,
    val bgPanel: Color,
    val bgPanelAlt: Color,
    val bgSearch: Color,
    val bgTile: Color,
    val bgTileAlt: Color,
    val chipActive: Color,
    val bgNavBar: Color,
    val bgMobileGround: Color,
    val navSelectedGlyph: Color,
    val navInactiveInk: Color,
    val navDivider: Color,
    val navBadgeBg: Color,
    val bgChat: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textFaint: Color,
    val accent: Color,
    val onAccent: Color,
    val bubbleIn: Color,
    val bubbleOut: Color,
    val badgeBg: Color,
    val badgeText: Color,
    val border: Color,
    val systemChip: Color,
    val systemText: Color,
    val noticeBusiness: Color,
    val noticeBusinessText: Color,
    val noticeSystem: Color,
    val noticeSystemText: Color,
    val danger: Color,
    val onDanger: Color,
    val warning: Color,
    val tickRead: Color,
    val focusRing: Color,
    val selection: Color,
    val popup: Color,
    val contextMenu: Color,
    val contextMenuDanger: Color,
    val hairline: Color,
    val modalBackdrop: Color,
    val shadowTint: Color,
    val radius: WhatNextRadius = WhatNextRadius.NATIVE,
    val gradient: CustomGradient? = null,
    val wallpaper: WallpaperPreset = WallpaperPreset.DEFAULT,
    val contrastWarnings: List<ContrastWarning> = emptyList(),
) {
    fun avatarPair(seed: Int): AvatarPair {
        val list = if (isDark) AVATAR_PAIRS_DARK else AVATAR_PAIRS_LIGHT
        return list[((seed % list.size) + list.size) % list.size]
    }

    val ownAvatarPair: AvatarPair get() = OWN_AVATAR_PAIR

    fun mutedBadge(): Pair<Color, Color> {
        val fill = mixColor(badgeBg, textFaint, 0.58f)
        return fill to onColor(fill)
    }

    fun chipRing(): Color = mixColor(bgPanel, textPrimary, if (isDark) 0.10f else 0.20f)
    fun switchOffTrack(): Color = mixColor(bgPanelAlt, textFaint, 0.30f)
    fun switchOffThumb(): Color = if (isDark) mixColor(textPrimary, bgPanel, 0.12f) else bgPanel

    /** Connect / Link screen palette (ported from crates/gpui/src/connect.rs). */
    val connectWash: Color get() = if (isDark) bgPanel else Color(0xFFFCF5EB)
    val connectCard: Color get() = if (isDark) bgPanelAlt else Color(0xFFFFFFFF)
    val connectInk: Color get() = if (isDark) textPrimary else Color(0xFF1C1E21)
    val connectInkSecondary: Color get() = if (isDark) textSecondary else Color(0xFF54656F)
    val connectInkFaint: Color get() = if (isDark) textFaint else Color(0xFF63737D)
    val connectHairline: Color get() = if (isDark) bgTileAlt else Color(0xFFD1D7DB)
    val connectButtonGreen: Color get() = if (isDark) accent else Color(0xFF22A861)
    val connectLinkGreen: Color get() = if (isDark) accent else Color(0xFF25D366)
    val connectQrInk: Color get() = Color(0xFF193234)

    companion object {
        val AVATAR_PAIRS_DARK = listOf(
            AvatarPair(Color(0xFF321B28), Color(0xFFEB7C9F)),
            AvatarPair(Color(0xFF32231E), Color(0xFFF09C7C)),
            AvatarPair(Color(0xFF1A3428), Color(0xFFD9F6E3)),
            AvatarPair(Color(0xFF2B2135), Color(0xFFC4A6E8)),
            AvatarPair(Color(0xFF1E2A38), Color(0xFF8FB8E8)),
            AvatarPair(Color(0xFF22331C), Color(0xFFA8D68F)),
            AvatarPair(Color(0xFF33301C), Color(0xFFE8D88F)),
            AvatarPair(Color(0xFF1C3038), Color(0xFF8FD4E8)),
        )

        val AVATAR_PAIRS_LIGHT = listOf(
            AvatarPair(Color(0xFFFFDAE7), Color(0xFFD42A66)),
            AvatarPair(Color(0xFFFEE2D8), Color(0xFFC4532D)),
            AvatarPair(Color(0xFFD8F3E5), Color(0xFF0E7A52)),
            AvatarPair(Color(0xFFE8E0FF), Color(0xFF5E47DE)),
            AvatarPair(Color(0xFFD2E8FE), Color(0xFF0063CB)),
            AvatarPair(Color(0xFFDFF2CC), Color(0xFF558B0F)),
            AvatarPair(Color(0xFFFCEFC7), Color(0xFF9C7A08)),
            AvatarPair(Color(0xFFD0F0F4), Color(0xFF0E7C96)),
        )

        val OWN_AVATAR_PAIR = AvatarPair(Color(0xFF667683), Color(0xFFD0D7DD))

        /** WhatsApp Android native label palette (20 swatches, 5 per row). */
        val LABEL_PALETTE = listOf(
            Color(0xFF00A884), Color(0xFF25D366), Color(0xFF53BDEB), Color(0xFF7F66FF), Color(0xFFFF6D8A),
            Color(0xFFFFA726), Color(0xFFFFD54F), Color(0xFF8D6E63), Color(0xFF78909C), Color(0xFFEC407A),
            Color(0xFF26A69A), Color(0xFF42A5F5), Color(0xFFAB47BC), Color(0xFFEF5350), Color(0xFF66BB6A),
            Color(0xFFD4E157), Color(0xFFFF7043), Color(0xFF29B6F6), Color(0xFF9CCC65), Color(0xFFBDBDBD),
        )

        /** Status text composer background palette. */
        val STATUS_BACKGROUNDS = listOf(
            0xFF1F2C34L, 0xFF005C4BL, 0xFF16814AL, 0xFF0B6EC9L,
            0xFF6D3FC9L, 0xFFC2185BL, 0xFFC95A0BL, 0xFF54656FL,
            0xFF3E2723L, 0xFF1A237EL,
        )

        /** Exact dark palette from crates/gpui/src/theme.rs + crates/core/src/theme.rs. */
        fun nativeDark(): WhatNextColors = WhatNextColors(
            isDark = true,
            bgApp = Color(0xFF1D1F1F),
            bgPanel = Color(0xFF161717),
            bgPanelAlt = Color(0xFF242626),
            bgSearch = Color(0xFF2E2F2F),
            bgTile = Color(0xFF262828),
            bgTileAlt = Color(0xFF343636),
            chipActive = Color(0xFF103529),
            bgNavBar = Color(0xFF0B1014),
            bgMobileGround = Color(0xFF0B1014),
            navSelectedGlyph = Color(0xFFD9FDD3),
            navInactiveInk = Color(0xFFF0F3F6),
            navDivider = Color(0xFF12151B),
            navBadgeBg = Color(0xFF5EBC6E),
            bgChat = Color(0xFF161717),
            textPrimary = Color(0xFFEDEDED),
            textSecondary = Color(0xFFB0B0B0),
            textFaint = Color(0xFF8F8F8F),
            accent = Color(0xFF21C063),
            onAccent = Color(0xFF0A1014),
            bubbleIn = Color(0xFF242626),
            bubbleOut = Color(0xFF144D37),
            badgeBg = Color(0xFF21C063),
            badgeText = Color(0xFF0A1014),
            border = Color(0xFF262828),
            systemChip = Color(0xFF1D1F1F),
            systemText = Color(0xFFFFD279),
            noticeBusiness = Color(0xFF1D1F1F),
            noticeBusinessText = Color(0xFF06CF9C),
            noticeSystem = Color(0xFF1D1F1F),
            noticeSystemText = Color(0xFFA5A5A5),
            danger = Color(0xFFF15C6D),
            onDanger = Color(0xFF000000),
            warning = Color(0xFFFFC531),
            tickRead = Color(0xFF53BDEB),
            focusRing = Color(0xFF21C063),
            selection = Color(0x6E21C063),
            popup = Color(0xFF1D1F1F),
            contextMenu = Color(0xFF303B41),
            contextMenuDanger = Color(0xFFEA5A5A),
            hairline = Color(0xFF464846),
            modalBackdrop = Color(0xD9111B21),
            shadowTint = Color(0xFF0B141A),
        )

        /** Exact light palette from crates/gpui/src/theme.rs + crates/core/src/theme.rs. */
        fun nativeLight(): WhatNextColors = WhatNextColors(
            isDark = false,
            bgApp = Color(0xFFF7F5F3),
            bgPanel = Color(0xFFFFFFFF),
            bgPanelAlt = Color(0xFFFFFFFF),
            bgSearch = Color(0xFFF0F2F5),
            bgTile = Color(0xFFF0F2F5),
            bgTileAlt = Color(0xFFF0F2F5),
            chipActive = Color(0xFFD9FDD3),
            bgNavBar = Color(0xFFFFFFFF),
            bgMobileGround = Color(0xFFFFFFFF),
            navSelectedGlyph = Color(0xFF057E66),
            navInactiveInk = Color(0xFF666666),
            navDivider = Color(0xFFE6E6E6),
            navBadgeBg = Color(0xFF25D366),
            bgChat = Color(0xFFF5F1EB),
            textPrimary = Color(0xFF0A0A0A),
            textSecondary = Color(0xFF666666),
            textFaint = Color(0xFF667781),
            accent = Color(0xFF16814A),
            onAccent = Color(0xFFFFFFFF),
            bubbleIn = Color(0xFFFFFFFF),
            bubbleOut = Color(0xFFD9FDD3),
            badgeBg = Color(0xFF25D366),
            badgeText = Color(0xFF000000),
            border = Color(0xFFE6E6E6),
            systemChip = Color(0xFFFFF0D4),
            systemText = Color(0xFF111B21),
            noticeBusiness = Color(0xFFD5FDED),
            noticeBusinessText = Color(0xFF111B21),
            noticeSystem = Color(0xFFFFFFFF),
            noticeSystemText = Color(0xFF111B21),
            danger = Color(0xFFEA0038),
            onDanger = Color(0xFFFFFFFF),
            warning = Color(0xFFF0B429),
            tickRead = Color(0xFF007BFC),
            focusRing = Color(0xFF16814A),
            selection = Color(0x6E16814A),
            popup = Color(0xFFFFFFFF),
            contextMenu = Color(0xFFFFFFFF),
            contextMenuDanger = Color(0xFFEA0038),
            hairline = Color(0xFFC3C3C3),
            modalBackdrop = Color(0x80111B21),
            shadowTint = Color(0xFF0B141A),
        )

        /** Applies portrait mobile ground derivation matching Theme::portrait_ground() in crates/gpui/src/theme.rs. */
        fun portrait(dark: Boolean, custom: CustomThemeConfig = CustomThemeConfig()): WhatNextColors {
            val base = if (dark) nativeDark() else nativeLight()
            var c = if (dark) {
                val mobileGround = base.bgMobileGround // #0B1014
                val panelStep = mixColor(mobileGround, hoverStep(mobileGround), 0.5f)
                val searchStep = mixColor(mobileGround, base.textPrimary, 0.11f)
                base.copy(
                    bgPanel = mobileGround,
                    bgChat = mobileGround,
                    bgPanelAlt = panelStep,
                    bgSearch = searchStep,
                    bubbleIn = panelStep,
                    chipActive = Color(0xFF1A3429),
                    textPrimary = Color(0xFFFCFEFF),
                    textSecondary = Color(0xFF989CA0),
                    textFaint = Color(0xFF989CA0),
                )
            } else {
                base
            }

            if (custom.enabled) {
                val grad = custom.gradient
                val accent = grad?.midpoint ?: custom.accent.resolve(dark, base.accent)
                val isNativeAccent = accent == base.accent && grad == null
                c = c.copy(
                    accent = accent,
                    onAccent = onColor(accent),
                    focusRing = accent,
                    gradient = grad,
                    wallpaper = custom.wallpaper,
                    radius = WhatNextRadius.scaled(custom.radiusScale),
                )
                if (!isNativeAccent) {
                    val chipMix = if (dark) 0.30f else 0.22f
                    val bubbleMix = if (dark) 0.42f else 0.24f
                    c = c.copy(
                        badgeBg = accent,
                        badgeText = onColor(accent),
                        chipActive = mixColor(c.bgPanel, accent, chipMix),
                        bubbleOut = mixColor(c.bgPanel, accent, bubbleMix),
                        navSelectedGlyph = mixColor(accent, c.textPrimary, 0.35f),
                    )
                }
                parseHexColor(custom.surfaceHex)?.let { surf ->
                    c = c.copy(
                        bgPanel = surf,
                        bgMobileGround = surf,
                        bgChat = surf,
                        bgApp = mixColor(surf, c.textPrimary, 0.04f),
                        bgPanelAlt = mixColor(surf, c.textPrimary, 0.07f),
                        bgSearch = mixColor(surf, c.textPrimary, 0.11f),
                        border = mixColor(surf, c.textPrimary, 0.14f),
                    )
                }
                parseHexColor(custom.bubbleInHex)?.let { c = c.copy(bubbleIn = it) }
                parseHexColor(custom.bubbleOutHex)?.let { c = c.copy(bubbleOut = it) }
                parseHexColor(custom.textPrimaryHex)?.let { tp ->
                    c = c.copy(
                        textPrimary = tp,
                        textSecondary = mixColor(tp, c.bgPanel, 0.38f),
                        textFaint = mixColor(tp, c.bgPanel, 0.58f),
                    )
                }
                c = adjustSatContrast(c, custom.saturation, custom.contrast)
                c = c.copy(contrastWarnings = computeContrastWarnings(c))
            } else if (custom.wallpaper != WallpaperPreset.DEFAULT) {
                c = c.copy(wallpaper = custom.wallpaper)
            }
            return c
        }
    }
}

fun parseHexColor(text: String?): Color? {
    if (text.isNullOrBlank()) return null
    val digits = text.trim().removePrefix("#")
    return try {
        when (digits.length) {
            3 -> {
                val r = digits[0].digitToInt(16) * 17
                val g = digits[1].digitToInt(16) * 17
                val b = digits[2].digitToInt(16) * 17
                Color(r, g, b)
            }
            6 -> {
                val v = digits.toLong(16)
                Color((0xFF000000L or v).toInt())
            }
            else -> null
        }
    } catch (_: Exception) {
        null
    }
}

fun mixColor(a: Color, b: Color, tRaw: Float): Color {
    val t = if (tRaw.isNaN()) 0f else tRaw.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * t,
        green = a.green + (b.green - a.green) * t,
        blue = a.blue + (b.blue - a.blue) * t,
        alpha = a.alpha + (b.alpha - a.alpha) * t,
    )
}

fun relativeLuminance(c: Color): Float {
    fun lin(ch: Float): Float = if (ch <= 0.03928f) ch / 12.92f else ((ch + 0.055f) / 1.055f).pow(2.4f)
    return 0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)
}

fun contrastRatio(fg: Color, bg: Color): Float {
    val l1 = relativeLuminance(fg)
    val l2 = relativeLuminance(bg)
    val hi = max(l1, l2)
    val lo = min(l1, l2)
    return (hi + 0.05f) / (lo + 0.05f)
}

fun onColor(bg: Color): Color {
    val l = relativeLuminance(bg)
    val onBlack = (l + 0.05f) / 0.05f
    val onWhite = 1.05f / (l + 0.05f)
    return if (onBlack >= onWhite) Color.Black else Color.White
}

fun hoverStep(fill: Color): Color =
    if (relativeLuminance(fill) < 0.35f) mixColor(fill, Color.White, 0.12f)
    else mixColor(fill, Color.Black, 0.12f)

private fun adjustColor(c: Color, sat: Float, contrast: Float, anchor: Color): Color {
    val hsl = FloatArray(3)
    rgbToHsl(c.red, c.green, c.blue, hsl)
    hsl[1] = (hsl[1] * sat).coerceIn(0f, 1f)
    val rgb = hslToRgb(hsl[0], hsl[1], hsl[2])
    fun sc(ch: Float, anc: Float): Float = (anc + (ch - anc) * contrast).coerceIn(0f, 1f)
    return Color(sc(rgb[0], anchor.red), sc(rgb[1], anchor.green), sc(rgb[2], anchor.blue), c.alpha)
}

private fun adjustSatContrast(c: WhatNextColors, satRaw: Float, conRaw: Float): WhatNextColors {
    val sat = if (satRaw.isNaN()) 1f else satRaw.coerceIn(0f, 1.5f)
    val con = if (conRaw.isNaN()) 1f else conRaw.coerceIn(0.8f, 1.2f)
    if (abs(sat - 1f) < 1e-4f && abs(con - 1f) < 1e-4f) return c
    val a = c.bgApp
    fun m(col: Color) = adjustColor(col, sat, con, a)
    return c.copy(
        bgApp = m(c.bgApp), bgPanel = m(c.bgPanel), bgPanelAlt = m(c.bgPanelAlt),
        bgSearch = m(c.bgSearch), bgTile = m(c.bgTile), bgTileAlt = m(c.bgTileAlt),
        chipActive = m(c.chipActive), bgChat = m(c.bgChat),
        textPrimary = m(c.textPrimary), textSecondary = m(c.textSecondary), textFaint = m(c.textFaint),
        accent = m(c.accent), bubbleIn = m(c.bubbleIn), bubbleOut = m(c.bubbleOut),
        badgeBg = m(c.badgeBg), badgeText = m(c.badgeText), border = m(c.border),
        danger = m(c.danger), warning = m(c.warning), tickRead = m(c.tickRead),
    )
}

private fun computeContrastWarnings(c: WhatNextColors): List<ContrastWarning> {
    val pairs = mutableListOf(
        Triple("text_on_surface", c.textPrimary, c.bgPanel),
        Triple("secondary_on_surface", c.textSecondary, c.bgPanel),
        Triple("text_on_chip", c.textPrimary, c.chipActive),
        Triple("text_on_bubble_in", c.textPrimary, c.bubbleIn),
        Triple("text_on_bubble_out", c.textPrimary, c.bubbleOut),
        Triple("badge", c.badgeText, c.badgeBg),
        Triple("on_accent", c.onAccent, c.accent),
    )
    c.gradient?.let { g ->
        pairs += Triple("text_on_gradient_from", c.textPrimary, g.from)
        pairs += Triple("text_on_gradient_to", c.textPrimary, g.to)
    }
    return pairs.mapNotNull { (id, fg, bg) ->
        val r = contrastRatio(fg, bg)
        if (r < 4.5f) ContrastWarning(id, (r * 100f).roundToInt()) else null
    }
}

private fun rgbToHsl(r: Float, g: Float, b: Float, out: FloatArray) {
    val mx = max(r, max(g, b))
    val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    if (mx == mn) {
        out[0] = 0f; out[1] = 0f; out[2] = l; return
    }
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        r -> ((g - b) / d + if (g < b) 6f else 0f) / 6f
        g -> ((b - r) / d + 2f) / 6f
        else -> ((r - g) / d + 4f) / 6f
    }
    out[0] = h; out[1] = s; out[2] = l
}

private fun hslToRgb(h: Float, s: Float, l: Float): FloatArray {
    if (s == 0f) return floatArrayOf(l, l, l)
    val q = if (l < 0.5f) l * (1f + s) else l + s - l * s
    val p = 2f * l - q
    fun hue(tRaw: Float): Float {
        var t = tRaw
        if (t < 0f) t += 1f
        if (t > 1f) t -= 1f
        return when {
            t < 1f / 6f -> p + (q - p) * 6f * t
            t < 1f / 2f -> q
            t < 2f / 3f -> p + (q - p) * (2f / 3f - t) * 6f
            else -> p
        }
    }
    return floatArrayOf(hue(h + 1f / 3f), hue(h), hue(h - 1f / 3f))
}

fun wallpaperBackground(colors: WhatNextColors): Color = when (colors.wallpaper) {
    WallpaperPreset.DEFAULT, WallpaperPreset.DOODLE -> colors.bgChat
    WallpaperPreset.DEEP_TEAL -> if (colors.isDark) Color(0xFF0A2426) else Color(0xFFD6ECEB)
    WallpaperPreset.MIDNIGHT -> if (colors.isDark) Color(0xFF0B1120) else Color(0xFFDFE7F5)
    WallpaperPreset.WARM_SAND -> if (colors.isDark) Color(0xFF231D16) else Color(0xFFF5ECE0)
    WallpaperPreset.FOREST -> if (colors.isDark) Color(0xFF0F2117) else Color(0xFFDDEDE2)
    WallpaperPreset.SLATE -> if (colors.isDark) Color(0xFF1A1F24) else Color(0xFFE6EAEE)
    WallpaperPreset.ROSE -> if (colors.isDark) Color(0xFF25171D) else Color(0xFFF5E3EA)
}

fun Color.toHexRgb(): String = String.format("#%06X", 0xFFFFFF and this.toArgb())

val LocalWhatNextColors = staticCompositionLocalOf { WhatNextColors.portrait(dark = true) }

@Composable
fun WhatNextTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    customTheme: CustomThemeConfig = CustomThemeConfig(),
    content: @Composable () -> Unit,
) {
    val osDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.AUTO -> osDark
    }
    val colors = WhatNextColors.portrait(useDark, customTheme)
    val m3 = if (useDark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.bgPanel,
            onBackground = colors.textPrimary,
            surface = colors.bgPanel,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.bgPanelAlt,
            onSurfaceVariant = colors.textSecondary,
            error = colors.danger,
            onError = colors.onDanger,
            outline = colors.border,
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.bgPanel,
            onBackground = colors.textPrimary,
            surface = colors.bgPanel,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.bgPanelAlt,
            onSurfaceVariant = colors.textSecondary,
            error = colors.danger,
            onError = colors.onDanger,
            outline = colors.border,
        )
    }
    CompositionLocalProvider(LocalWhatNextColors provides colors) {
        MaterialTheme(colorScheme = m3, content = content)
    }
}
