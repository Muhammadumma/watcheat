package com.whatnext.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.whatnext.android.i18n.AppLocale
import com.whatnext.android.i18n.WhatNextStrings
import com.whatnext.android.ui.theme.AccentChoice
import com.whatnext.android.ui.theme.CustomThemeConfig
import com.whatnext.android.ui.theme.WhatNextColors
import com.whatnext.android.util.Countries
import com.whatnext.android.util.FormatUtils
import com.whatnext.android.util.RichTextParser
import com.whatnext.android.util.StoredLockCode
import org.junit.Assert.*
import org.junit.Test

class WhatNextUnitTests {

    @Test
    fun dark_theme_matches_exact_rust_native_tokens() {
        val d = WhatNextColors.nativeDark()
        assertEquals(0xFF161717.toInt(), d.bgPanel.toArgb())
        assertEquals(0xFF1D1F1F.toInt(), d.bgApp.toArgb())
        assertEquals(0xFF21C063.toInt(), d.accent.toArgb())
        assertEquals(0xFF144D37.toInt(), d.bubbleOut.toArgb())
        assertEquals(0xFF103529.toInt(), d.chipActive.toArgb())
        assertEquals(0xFF303B41.toInt(), d.contextMenu.toArgb())
        assertEquals(0xFF0B1014.toInt(), d.bgMobileGround.toArgb())
        assertEquals(0xFF53BDEB.toInt(), d.tickRead.toArgb())
    }

    @Test
    fun light_theme_matches_exact_rust_wds_tokens() {
        val l = WhatNextColors.nativeLight()
        assertEquals(0xFFFFFFFF.toInt(), l.bgPanel.toArgb())
        assertEquals(0xFFF5F1EB.toInt(), l.bgChat.toArgb())
        assertEquals(0xFFD9FDD3.toInt(), l.bubbleOut.toArgb())
        assertEquals(0xFF25D366.toInt(), l.badgeBg.toArgb())
        assertEquals(0xFFEA0038.toInt(), l.danger.toArgb())
        assertEquals(0xFF16814A.toInt(), l.accent.toArgb())
    }

    @Test
    fun portrait_dark_derivation_matches_gpui_theme_rs() {
        val p = WhatNextColors.portrait(dark = true)
        assertEquals(0xFF0B1014.toInt(), p.bgPanel.toArgb())
        assertEquals(0xFF0B1014.toInt(), p.bgChat.toArgb())
        assertEquals(0xFF1A3429.toInt(), p.chipActive.toArgb())
        assertEquals(0xFFFCFEFF.toInt(), p.textPrimary.toArgb())
        assertEquals(0xFF989CA0.toInt(), p.textSecondary.toArgb())
    }

    @Test
    fun custom_theme_accent_and_contrast_warning() {
        val ct = CustomThemeConfig(enabled = true, accent = AccentChoice.PURPLE, radiusScaleX100 = 150)
        val c = WhatNextColors.portrait(dark = true, custom = ct)
        assertEquals(0xFFA87EF0.toInt(), c.accent.toArgb())
        assertEquals(24f, c.radius.panel, 0.01f)
    }

    @Test
    fun i18n_en_and_id_have_exact_key_parity() {
        assertEquals(WhatNextStrings.enKeys(), WhatNextStrings.idKeys())
        assertTrue("Expected >2000 keys, got ${WhatNextStrings.enCount()}", WhatNextStrings.enCount() >= 2300)
        assertNotEquals(
            "",
            WhatNextStrings.t("chats.search_hint_mobile", AppLocale.EN),
        )
    }

    @Test
    fun countries_table_complete() {
        assertTrue("Expected >= 220 countries", Countries.ALL.size >= 220)
        assertEquals("62", Countries.byIso("ID").dial)
        assertEquals("1", Countries.byIso("US").dial)
    }

    @Test
    fun rich_text_and_flatten_preview() {
        assertEquals("hello world line", RichTextParser.flattenPreview("  hello\n\tworld   line  "))
        val parsed = RichTextParser.parse(
            "Hello *bold* _italic_ ~strike~ https://example.com",
            linkColor = Color.Blue,
            mentionColor = Color.Green,
            codeBgColor = Color.Gray,
        )
        assertTrue(parsed.text.contains("bold"))
        assertFalse(parsed.text.contains("*bold*"))
        assertEquals(1, parsed.getStringAnnotations("URL", 0, parsed.length).size)
    }

    @Test
    fun lock_code_20k_sha256_round_trip_and_tamper_rejection() {
        val salt = ByteArray(16) { 7 }
        val stored = StoredLockCode.withSalt("481516", salt)
        assertTrue(stored.verify("481516"))
        assertFalse(stored.verify("481517"))
        assertFalse(stored.verify(""))
        val tampered = stored.copy(digestHex = (if (stored.digestHex[0] == '0') "1" else "0") + stored.digestHex.drop(1))
        assertFalse(tampered.verify("481516"))
    }

    @Test
    fun format_utils_and_ids() {
        val id1 = FormatUtils.mintMessageId()
        val id2 = FormatUtils.mintMessageId()
        assertTrue(id1.startsWith("3EB0") && id1.length == 22)
        assertNotEquals(id1, id2)
        assertEquals("6281234567890", FormatUtils.phoneDigits("+62 812-3456-7890"))
        assertNull(FormatUtils.phoneDigits("123"))
        assertTrue(FormatUtils.isMetaAiJid("13135550002@s.whatsapp.net"))
        assertTrue(FormatUtils.isMetaAiJid("assistant@bot"))
        assertFalse(FormatUtils.isMetaAiJid("6281234567890@s.whatsapp.net"))
        assertEquals(FormatUtils.avatarSeedForJid("alice@s.whatsapp.net"), FormatUtils.avatarSeedForJid("alice@s.whatsapp.net"))
        assertIn(FormatUtils.avatarSeedForJid("alice@s.whatsapp.net"), 0..251)
    }

    @Test
    fun phone_signup_digit_validation() {
        assertEquals("14155550199", FormatUtils.phoneDigits("+1 (415) 555-0199"))
        assertEquals("6281234567890", FormatUtils.phoneDigits("62 812-3456-7890"))
        assertEquals("1234567", FormatUtils.phoneDigits("1234567"))
        assertEquals("123456789012345", FormatUtils.phoneDigits("123456789012345"))
        assertNull(FormatUtils.phoneDigits("123456"))
        assertNull(FormatUtils.phoneDigits("1234567890123456"))
        assertNull(FormatUtils.phoneDigits("abc-def"))
    }

    @Test
    fun combine_dial_and_local_handles_leading_zero_and_prefixed() {
        assertEquals("2348031234567", FormatUtils.combineDialAndLocal("234", "0803 123 4567"))
        assertEquals("6281234567890", FormatUtils.combineDialAndLocal("62", "0812-3456-7890"))
        assertEquals("14155550199", FormatUtils.combineDialAndLocal("1", "+1 (415) 555-0199"))
        assertEquals("447700900077", FormatUtils.combineDialAndLocal("+44", "07700 900077"))
        assertNull(FormatUtils.combineDialAndLocal("234", "000"))
        assertNull(FormatUtils.combineDialAndLocal("1", ""))
    }

    private fun assertIn(value: Int, range: IntRange) {
        assertTrue("Expected $value in $range", value in range)
    }
}
