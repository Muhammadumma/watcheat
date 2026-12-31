package com.whatnext.android.studio.engine

import com.whatnext.android.studio.model.SubtitleEntry

/** Real SRT subtitle file parser and exporter. */
object SrtCodec {
    private val TIME_REGEX = Regex("""(\d{2}):(\d{2}):(\d{2})[,.](\d{3})\s*-->\s*(\d{2}):(\d{2}):(\d{2})[,.](\d{3})""")

    fun parse(raw: String): List<SubtitleEntry> {
        val normalized = raw.replace("\r\n", "\n").replace("\r", "\n").trim()
        if (normalized.isEmpty()) return emptyList()
        val blocks = normalized.split(Regex("\n\\s*\n"))
        val out = mutableListOf<SubtitleEntry>()
        for (block in blocks) {
            val lines = block.lines().map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.size < 2) continue
            val timeIdx = lines.indexOfFirst { TIME_REGEX.containsMatchIn(it) }
            if (timeIdx < 0) continue
            val match = TIME_REGEX.find(lines[timeIdx]) ?: continue
            val startMs = toMs(
                match.groupValues[1].toLong(),
                match.groupValues[2].toLong(),
                match.groupValues[3].toLong(),
                match.groupValues[4].toLong(),
            )
            val endMs = toMs(
                match.groupValues[5].toLong(),
                match.groupValues[6].toLong(),
                match.groupValues[7].toLong(),
                match.groupValues[8].toLong(),
            )
            val text = lines.drop(timeIdx + 1).joinToString("\n").trim()
            if (text.isNotEmpty() && endMs > startMs) {
                out += SubtitleEntry(startMs = startMs, endMs = endMs, text = text)
            }
        }
        return out.sortedBy { it.startMs }
    }

    fun export(entries: List<SubtitleEntry>): String {
        val sorted = entries.sortedBy { it.startMs }
        return buildString {
            sorted.forEachIndexed { idx, entry ->
                append(idx + 1).append('\n')
                append(formatMs(entry.startMs)).append(" --> ").append(formatMs(entry.endMs)).append('\n')
                append(entry.text.trim()).append("\n\n")
            }
        }.trimEnd() + "\n"
    }

    private fun toMs(h: Long, m: Long, s: Long, ms: Long): Long =
        ((h * 3600L) + (m * 60L) + s) * 1000L + ms

    fun formatMs(totalMs: Long): String {
        val clamped = totalMs.coerceAtLeast(0L)
        val ms = clamped % 1000L
        val totalSec = clamped / 1000L
        val s = totalSec % 60L
        val m = (totalSec / 60L) % 60L
        val h = totalSec / 3600L
        return "%02d:%02d:%02d,%03d".format(h, m, s, ms)
    }
}
