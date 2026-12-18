package com.example

import com.example.ai.DEFAULT_GOOGLE_GEMINI_URL
import com.example.ai.GoogleApiLinkResolver
import com.example.media.SrtFormatter
import com.example.model.SrtCue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SrtAndApiConfigTest {

    @Test
    fun durationParsingSupportsEnglishAndBengaliDigits() {
        assertEquals(175_000L, SrtFormatter.parseDurationFromMinSec("2", "55"))
        assertEquals(175_000L, SrtFormatter.parseDurationFromMinSec("২", "৫৫"))
        assertEquals(0L, SrtFormatter.parseDurationFromMinSec("", ""))
        assertEquals("02:55", SrtFormatter.formatClockMinSec(175_000L))
        assertEquals("2" to "55", SrtFormatter.splitDurationToMinSec(175_000L))
        assertEquals("2" to "55", SrtFormatter.splitDurationToMinSec(174_900L))
        assertEquals("255", SrtFormatter.filterDurationDigits("২a৫৫b9", maxLength = 3))
    }

    @Test
    fun srtFormatterNormalizesOverlapsAndClampsToTypedDuration() {
        val json = """
            {
              "languageDetected": "Bengali",
              "segments": [
                {"startMs": 3000, "endMs": 6000, "text": "দ্বিতীয় লাইন"},
                {"startMs": 500, "endMs": 3500, "text": "প্রথম লাইন"},
                {"startMs": 173000, "endMs": 190000, "text": "শেষ লাইন"}
              ]
            }
        """.trimIndent()

        val (lang, cues) = SrtFormatter.parseSrtJson(json, audioDurationMs = 175_000L)
        assertEquals("Bengali", lang)
        assertEquals(3, cues.size)

        assertEquals(1, cues[0].index)
        assertEquals(500L, cues[0].startMs)
        assertEquals(3500L, cues[0].endMs)

        // Second cue overlap eliminated: starts at >= previous end (3500)
        assertEquals(2, cues[1].index)
        assertEquals(3500L, cues[1].startMs)
        assertEquals(6000L, cues[1].endMs)

        // Last cue clamped to 175_000L (2m 55s)
        assertEquals(3, cues[2].index)
        assertEquals(173_000L, cues[2].startMs)
        assertEquals(175_000L, cues[2].endMs)

        val srt = SrtFormatter.buildSrtString(cues)
        assertTrue(srt.contains("00:00:00,500 --> 00:00:03,500"))
        assertTrue(srt.contains("00:02:53,000 --> 00:02:55,000"))

        val fenced = "```json\n{\"segments\":[{\"startMs\":0,\"endMs\":1200,\"text\":\"হ্যালো\"}]}\n```"
        val (_, fencedCues) = SrtFormatter.parseSrtJson(fenced, audioDurationMs = 175_000L)
        assertEquals(1, fencedCues.size)
        assertEquals("হ্যালো", fencedCues[0].text)
    }

    @Test
    fun googleApiLinkResolverHandlesAllInputFormats() {
        val blank = GoogleApiLinkResolver.resolve("", "")
        assertFalse(blank.isConfigured)

        val plainKeyInUrl = GoogleApiLinkResolver.resolve("AIzaTestKey123", "")
        assertTrue(plainKeyInUrl.isConfigured)
        assertEquals(DEFAULT_GOOGLE_GEMINI_URL, plainKeyInUrl.endpointUrl)
        assertEquals("AIzaTestKey123", plainKeyInUrl.apiKey)

        val inlineKeyUrl = GoogleApiLinkResolver.resolve(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent?key=AIzaInline99",
            "",
        )
        assertTrue(inlineKeyUrl.isConfigured)
        assertEquals(DEFAULT_GOOGLE_GEMINI_URL, inlineKeyUrl.endpointUrl)
        assertEquals("AIzaInline99", inlineKeyUrl.apiKey)

        val baseUrl = GoogleApiLinkResolver.resolve("https://generativelanguage.googleapis.com/v1beta/", "AIzaBase")
        assertTrue(baseUrl.isConfigured)
        assertEquals(DEFAULT_GOOGLE_GEMINI_URL, baseUrl.endpointUrl)
        assertEquals("AIzaBase", baseUrl.apiKey)

        val modelOnlyUrl = GoogleApiLinkResolver.resolve(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro",
            "AIzaPro",
        )
        assertTrue(modelOnlyUrl.isConfigured)
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-pro:generateContent",
            modelOnlyUrl.endpointUrl,
        )

        val customProxy = GoogleApiLinkResolver.resolve("https://my-proxy.example.com/v1beta", "")
        assertTrue(customProxy.isConfigured)
        assertEquals(
            "https://my-proxy.example.com/v1beta/models/gemini-3.5-flash-lite:generateContent",
            customProxy.endpointUrl,
        )
    }
}
