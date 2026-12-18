package com.example.ai

import android.content.Context
import android.util.Base64
import android.util.Log
import com.example.R
import com.example.media.SrtFormatter
import com.example.media.VideoToMp3Converter
import com.example.model.AudioInputInfo
import com.example.model.SrtCue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

private const val TAG = "BengaliSrtAiService"

const val DEFAULT_GOOGLE_GEMINI_URL =
    "https://generativelanguage.googleapis.com/v1beta/models/gemini-3.5-flash-lite:generateContent"

data class ResolvedGoogleApiConfig(
    val endpointUrl: String,
    val apiKey: String,
    val isConfigured: Boolean,
)

object GoogleApiLinkResolver {

    fun resolve(rawUrl: String, rawKey: String): ResolvedGoogleApiConfig {
        var trimmedUrl = rawUrl.trim()
        var trimmedKey = rawKey.trim()

        // If the user pasted an API key (AIza...) into the URL field, handle it gracefully.
        if (trimmedUrl.isNotBlank() &&
            !trimmedUrl.startsWith("http://", ignoreCase = true) &&
            !trimmedUrl.startsWith("https://", ignoreCase = true)
        ) {
            if (trimmedKey.isBlank()) {
                trimmedKey = trimmedUrl
            }
            trimmedUrl = DEFAULT_GOOGLE_GEMINI_URL
        }

        // If the user pasted a full URL into the API Key field by mistake, swap it cleanly.
        if (trimmedKey.startsWith("http://", ignoreCase = true) ||
            trimmedKey.startsWith("https://", ignoreCase = true)
        ) {
            if (trimmedUrl.isBlank() || trimmedUrl == DEFAULT_GOOGLE_GEMINI_URL) {
                trimmedUrl = trimmedKey
                trimmedKey = ""
            }
        }

        var workingUrl = trimmedUrl.ifBlank { DEFAULT_GOOGLE_GEMINI_URL }

        // Extract ?key=... or &key=... from the URL if provided inline
        val keyParamRegex = Regex("([?&])key=([^&]+)")
        val match = keyParamRegex.find(workingUrl)
        if (match != null) {
            val inlineKey = match.groupValues[2]
            if (trimmedKey.isBlank()) {
                trimmedKey = inlineKey
            }
            workingUrl = workingUrl.replace(keyParamRegex) { m ->
                if (m.groupValues[1] == "?") "?" else ""
            }.trimEnd('?', '&').replace("?&", "?")
        }

        val normalizedUrl = normalizeGenerateContentUrl(workingUrl)
        val isCustomHost = !normalizedUrl.startsWith("https://generativelanguage.googleapis.com")
        val isConfigured = trimmedKey.isNotBlank() || (isCustomHost && trimmedUrl.isNotBlank())

        return ResolvedGoogleApiConfig(
            endpointUrl = normalizedUrl,
            apiKey = trimmedKey,
            isConfigured = isConfigured,
        )
    }

    private fun normalizeGenerateContentUrl(url: String): String {
        val noTrailingSlash = url.trim().trimEnd('/')
        if (noTrailingSlash.contains(":generateContent")) {
            return noTrailingSlash
        }
        return when {
            noTrailingSlash.contains("/models/") -> "$noTrailingSlash:generateContent"
            noTrailingSlash.endsWith("/v1beta") || noTrailingSlash.endsWith("/v1") ->
                "$noTrailingSlash/models/gemini-3.5-flash-lite:generateContent"
            else -> "$noTrailingSlash/v1beta/models/gemini-3.5-flash-lite:generateContent"
        }
    }
}

data class SrtTranscriptionResult(
    val languageDetected: String?,
    val cues: List<SrtCue>,
    val srtText: String,
)

class BengaliSrtAiService {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .build()
    }

    suspend fun testConnection(
        rawUrl: String,
        rawKey: String,
    ): String = withContext(Dispatchers.IO) {
        val config = GoogleApiLinkResolver.resolve(rawUrl, rawKey)
        if (!config.isConfigured) {
            throw IllegalStateException("অনুগ্রহ করে Google API লিংক বা API Key দিন।")
        }

        val bodyJson = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(
                    JSONObject().put(
                        "parts",
                        JSONArray().put(JSONObject().put("text", "Reply with OK")),
                    ),
                ),
            )
            put(
                "generationConfig",
                JSONObject().put("maxOutputTokens", 16),
            )
        }

        val responseBody = executePost(config, bodyJson.toString())
        val parsed = JSONObject(responseBody)
        val candidates = parsed.optJSONArray("candidates")
        if (candidates == null || candidates.length() == 0) {
            throw IllegalStateException("API থেকে সঠিক উত্তর পাওয়া যায়নি।")
        }
        "OK"
    }

    suspend fun generateBengaliSrt(
        context: Context,
        audioInfo: AudioInputInfo,
        rawApiUrl: String,
        rawApiKey: String,
        targetDurationMs: Long = audioInfo.durationMs,
        onStagePreparingDone: () -> Unit,
    ): SrtTranscriptionResult = withContext(Dispatchers.IO) {
        val config = GoogleApiLinkResolver.resolve(rawApiUrl, rawApiKey)
        if (!config.isConfigured) {
            throw IllegalStateException(context.getString(R.string.api_missing_error))
        }

        val (audioBytes, mimeType) = VideoToMp3Converter.prepareAudioBytesForAi(context, audioInfo)
        coroutineContext.ensureActive()
        onStagePreparingDone()

        val effectiveDurationMs = if (targetDurationMs > 0L) targetDurationMs else audioInfo.durationMs
        val audioBase64 = Base64.encodeToString(audioBytes, Base64.NO_WRAP)
        val durationHint = if (effectiveDurationMs > 0L) {
            val totalSeconds = (effectiveDurationMs + 500L) / 1_000L
            val mins = totalSeconds / 60L
            val secs = totalSeconds % 60L
            val clock = SrtFormatter.formatClockMinSec(effectiveDurationMs)
            "The exact audio length is $mins minutes $secs seconds ($clock, total $effectiveDurationMs ms). " +
                "Align every spoken subtitle timestamp accurately across the full 0 ms to $effectiveDurationMs ms timeline up to $clock, " +
                "keeping timestamps strictly increasing without overlaps and never exceeding $effectiveDurationMs ms."
        } else {
            "Ensure all timestamps start at 0 ms or later and stay strictly increasing without overlaps."
        }

        val requestJson = buildSrtRequestJson(
            audioBase64 = audioBase64,
            mimeType = mimeType,
            durationHint = durationHint,
        )

        val responseBody = try {
            executePost(config, requestJson.toString())
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "Google API request timed out", e)
            throw IllegalStateException(context.getString(R.string.srt_error_timeout), e)
        }

        val jsonText = extractCandidateText(responseBody)
        if (jsonText.isBlank()) {
            throw IllegalStateException(context.getString(R.string.srt_error_no_speech))
        }

        val (languageDetected, cues) = SrtFormatter.parseSrtJson(
            jsonString = jsonText,
            audioDurationMs = effectiveDurationMs,
        )
        if (cues.isEmpty()) {
            throw IllegalStateException(context.getString(R.string.srt_error_no_speech))
        }

        val srtText = SrtFormatter.buildSrtString(cues)
        SrtTranscriptionResult(
            languageDetected = languageDetected,
            cues = cues,
            srtText = srtText,
        )
    }

    private fun executePost(
        config: ResolvedGoogleApiConfig,
        jsonPayload: String,
        allowDeprecatedModelFallback: Boolean = true,
    ): String {
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val requestBuilder = Request.Builder()
            .url(config.endpointUrl)
            .post(jsonPayload.toRequestBody(mediaType))
            .header("Content-Type", "application/json")

        if (config.apiKey.isNotBlank()) {
            requestBuilder.header("x-goog-api-key", config.apiKey)
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val apiErrorMessage = extractApiError(bodyString)
                val finalMessage = apiErrorMessage ?: "HTTP ${response.code}: ${response.message}"
                if (allowDeprecatedModelFallback &&
                    config.endpointUrl.startsWith("https://generativelanguage.googleapis.com") &&
                    config.endpointUrl != DEFAULT_GOOGLE_GEMINI_URL &&
                    (finalMessage.contains("no longer available", ignoreCase = true) ||
                        finalMessage.contains("gemini-2.5-flash", ignoreCase = true))
                ) {
                    Log.w(TAG, "Deprecated model rejected; retrying with gemini-3.5-flash-lite")
                    return executePost(
                        config = config.copy(endpointUrl = DEFAULT_GOOGLE_GEMINI_URL),
                        jsonPayload = jsonPayload,
                        allowDeprecatedModelFallback = false,
                    )
                }
                Log.e(TAG, "Google API HTTP ${response.code}: $finalMessage")
                throw IOException(finalMessage)
            }
            return bodyString
        }
    }

    private fun extractApiError(bodyString: String): String? {
        return try {
            val obj = JSONObject(bodyString)
            obj.optJSONObject("error")?.optString("message")?.takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractCandidateText(responseBody: String): String {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates") ?: return ""
        if (candidates.length() == 0) return ""
        val firstCandidate = candidates.getJSONObject(0)
        val content = firstCandidate.optJSONObject("content") ?: return ""
        val parts = content.optJSONArray("parts") ?: return ""
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val part = parts.optJSONObject(i) ?: continue
            if (part.optBoolean("thought", false)) continue
            val text = part.optString("text", "")
            if (text.isNotEmpty()) sb.append(text)
        }
        return sb.toString()
    }

    private fun buildSrtRequestJson(
        audioBase64: String,
        mimeType: String,
        durationHint: String,
    ): JSONObject {
        val systemInstructionText = """
            You are an expert Bengali audio transcription and SubRip (SRT) subtitle timing engineer.
            Your job is to listen carefully to the entire audio recording and produce accurate, perfectly timed Bengali subtitle segments.
            Rules:
            1. Always output subtitle text in clean, natural, grammatically accurate Bengali script (বাংলা) with proper punctuation (।, ?, !, ,).
            2. If the audio is in Bengali, transcribe every spoken phrase accurately without skipping or inventing words. If the audio is in English, Hindi, or another language, translate each spoken phrase accurately into natural Bengali subtitles.
            3. Provide precise millisecond timestamps (startMs and endMs) synchronized with the actual voice onset and offset.
            4. Keep each segment concise and readable (typically 1.5 to 6 seconds, 1 to 2 short lines, never overlapping).
            5. Skip purely silent pauses or instrumental music sections without speech.
            6. Never fabricate speech if the audio has no spoken words; return an empty segments array if there is no speech.
        """.trimIndent()

        val segmentProperties = JSONObject().apply {
            put(
                "startMs",
                JSONObject().put("type", "INTEGER")
                    .put("description", "Start timestamp of the spoken segment in milliseconds from 0"),
            )
            put(
                "endMs",
                JSONObject().put("type", "INTEGER")
                    .put("description", "End timestamp of the spoken segment in milliseconds; must be greater than startMs"),
            )
            put(
                "text",
                JSONObject().put("type", "STRING")
                    .put("description", "Accurate natural Bengali subtitle line(s) in Bengali script"),
            )
        }

        val segmentSchema = JSONObject().apply {
            put("type", "OBJECT")
            put("properties", segmentProperties)
            put("required", JSONArray().put("startMs").put("endMs").put("text"))
        }

        val responseSchema = JSONObject().apply {
            put("type", "OBJECT")
            put(
                "properties",
                JSONObject().apply {
                    put(
                        "languageDetected",
                        JSONObject().put("type", "STRING")
                            .put("description", "Primary language spoken in the audio"),
                    )
                    put(
                        "segments",
                        JSONObject().put("type", "ARRAY")
                            .put("items", segmentSchema)
                            .put("description", "Chronologically ordered spoken subtitle segments"),
                    )
                },
            )
            put("required", JSONArray().put("segments"))
        }

        val parts = JSONArray().apply {
            put(
                JSONObject().put(
                    "inlineData",
                    JSONObject()
                        .put("mimeType", mimeType)
                        .put("data", audioBase64),
                ),
            )
            put(
                JSONObject().put(
                    "text",
                    "Listen carefully to this audio and convert all spoken voice into accurate Bengali (বাংলা) subtitle segments with exact startMs and endMs timestamps. $durationHint",
                ),
            )
        }

        return JSONObject().apply {
            put(
                "systemInstruction",
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", systemInstructionText)),
                ),
            )
            put(
                "contents",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("parts", parts),
                ),
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("responseSchema", responseSchema)
                    .put("maxOutputTokens", 8192),
            )
        }
    }
}
