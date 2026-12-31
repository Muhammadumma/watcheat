package com.whatnext.android.util

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration

/** WhatsApp rich text formatter: *bold*, _italic_, ~strike~, `mono`, ```code```, URLs, @mentions. */
object RichTextParser {
    private val URL_REGEX = Regex("""https?://[^\s<>]+""")
    private val MENTION_REGEX = Regex("""@[A-Za-z0-9_.\-]{2,32}""")

    fun parse(
        raw: String,
        linkColor: Color,
        mentionColor: Color,
        codeBgColor: Color,
        mentionNames: Map<String, String> = emptyMap(),
    ): AnnotatedString = buildAnnotatedString {
        var text = raw
        // Resolve known @jid numeric mentions to display names
        for ((jid, name) in mentionNames) {
            val user = jid.substringBefore('@')
            if (user.isNotEmpty() && text.contains("@$user")) {
                text = text.replace("@$user", "@$name")
            }
        }
        val len = text.length
        var i = 0
        while (i < len) {
            // ```monospace block```
            if (i + 2 < len && text.startsWith("```", i)) {
                val end = text.indexOf("```", i + 3)
                if (end > i + 3) {
                    val start = length
                    append(text.substring(i + 3, end))
                    addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBgColor), start, length)
                    i = end + 3
                    continue
                }
            }
            val ch = text[i]
            val prevOk = i == 0 || !text[i - 1].isLetterOrDigit()
            if (prevOk && (ch == '*' || ch == '_' || ch == '~' || ch == '`')) {
                val end = text.indexOf(ch, i + 1)
                if (end > i + 1 && !text[i + 1].isWhitespace() && !text[end - 1].isWhitespace()) {
                    val nextOk = end + 1 >= len || !text[end + 1].isLetterOrDigit()
                    if (nextOk) {
                        val content = text.substring(i + 1, end)
                        val start = length
                        append(content)
                        val style = when (ch) {
                            '*' -> SpanStyle(fontWeight = FontWeight.Bold)
                            '_' -> SpanStyle(fontStyle = FontStyle.Italic)
                            '~' -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                            '`' -> SpanStyle(fontFamily = FontFamily.Monospace, background = codeBgColor)
                            else -> SpanStyle()
                        }
                        addStyle(style, start, length)
                        i = end + 1
                        continue
                    }
                }
            }
            append(ch)
            i++
        }
        val built = toAnnotatedString().text
        for (m in URL_REGEX.findAll(built)) {
            val url = m.value.trimEnd('.', ',', ';', ')', '!')
            val end = m.range.first + url.length
            addStyle(
                SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                m.range.first,
                end,
            )
            addStringAnnotation(tag = "URL", annotation = url, start = m.range.first, end = end)
        }
        for (m in MENTION_REGEX.findAll(built)) {
            addStyle(
                SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold),
                m.range.first,
                m.range.last + 1,
            )
        }
    }

    /** Flatten preview text onto one line (matches core::flatten_preview). */
    fun flattenPreview(body: String): String =
        body.replace(Regex("""\s+"""), " ").trim()
}
