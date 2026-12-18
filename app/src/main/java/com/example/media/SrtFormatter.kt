package com.example.media

import com.example.model.SrtCue
import org.json.JSONObject
import java.util.Locale

object SrtFormatter {

    fun normalizeDigits(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            if (ch in '\u09E6'..'\u09EF') {
                sb.append(('0'.code + (ch.code - '\u09E6'.code)).toChar())
            } else {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun filterDurationDigits(input: String, maxLength: Int = 3): String {
        val normalized = normalizeDigits(input)
        return normalized.filter { it.isDigit() }.take(maxLength)
    }

    fun parseDurationFromMinSec(minutesText: String, secondsText: String): Long {
        val mins = normalizeDigits(minutesText).filter { it.isDigit() }.toLongOrNull() ?: 0L
        val secs = normalizeDigits(secondsText).filter { it.isDigit() }.toLongOrNull() ?: 0L
        if (mins == 0L && secs == 0L) return 0L
        val safeMins = mins.coerceIn(0L, 600L)
        val safeSecs = secs.coerceIn(0L, 3600L)
        return ((safeMins * 60L) + safeSecs) * 1_000L
    }

    fun splitDurationToMinSec(durationMs: Long): Pair<String, String> {
        if (durationMs <= 0L) return "" to ""
        val totalSeconds = (durationMs + 500L) / 1_000L
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        return mins.toString() to secs.toString()
    }

    fun formatClockMinSec(durationMs: Long): String {
        val totalSeconds = (durationMs.coerceAtLeast(0L) + 500L) / 1_000L
        val mins = totalSeconds / 60L
        val secs = totalSeconds % 60L
        return String.format(Locale.US, "%02d:%02d", mins, secs)
    }

    fun formatTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val hours = clamped / 3_600_000L
        val minutes = (clamped % 3_600_000L) / 60_000L
        val seconds = (clamped % 60_000L) / 1_000L
        val millis = clamped % 1_000L
        return String.format(Locale.US, "%02d:%02d:%02d,%03d", hours, minutes, seconds, millis)
    }

    fun normalizeCues(
        rawCues: List<SrtCue>,
        maxDurationMs: Long = 0L,
    ): List<SrtCue> {
        val cleaned = rawCues.mapNotNull { cue ->
            val trimmedText = cue.text
                .replace("\r\n", "\n")
                .lines()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
            if (trimmedText.isEmpty()) {
                null
            } else {
                val start = cue.startMs.coerceAtLeast(0L)
                val end = cue.endMs.coerceAtLeast(start + 300L)
                cue.copy(startMs = start, endMs = end, text = trimmedText)
            }
        }.sortedBy { it.startMs }

        val result = mutableListOf<SrtCue>()
        var previousEnd = 0L
        cleaned.forEachIndexed { _, cue ->
            var start = maxOf(cue.startMs, previousEnd)
            var end = maxOf(cue.endMs, start + 350L)
            if (maxDurationMs > 0L) {
                if (start >= maxDurationMs) {
                    start = (maxDurationMs - 500L).coerceAtLeast(0L)
                }
                end = end.coerceAtMost(maxDurationMs).coerceAtLeast(start + 250L)
            }
            result.add(
                SrtCue(
                    index = result.size + 1,
                    startMs = start,
                    endMs = end,
                    text = cue.text,
                ),
            )
            previousEnd = end
        }
        return result
    }

    fun buildSrtString(cues: List<SrtCue>): String {
        if (cues.isEmpty()) return ""
        return cues.joinToString(separator = "\n\n") { cue ->
            "${cue.index}\n${formatTimestamp(cue.startMs)} --> ${formatTimestamp(cue.endMs)}\n${cue.text}"
        } + "\n"
    }

    fun parseSrtJson(
        jsonString: String,
        audioDurationMs: Long,
    ): Pair<String?, List<SrtCue>> {
        val cleanedJson = jsonString.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val root = JSONObject(cleanedJson)
        val language = root.optString("languageDetected").takeIf { it.isNotBlank() }
        val segmentsArray = root.getJSONArray("segments")
        val rawCues = ArrayList<SrtCue>(segmentsArray.length())
        for (i in 0 until segmentsArray.length()) {
            val item = segmentsArray.getJSONObject(i)
            val startMs = item.optLong("startMs", 0L)
            val endMs = item.optLong("endMs", startMs + 1500L)
            val text = item.optString("text", "")
            rawCues.add(
                SrtCue(
                    index = i + 1,
                    startMs = startMs,
                    endMs = endMs,
                    text = text,
                ),
            )
        }
        return language to normalizeCues(rawCues, audioDurationMs)
    }
}
