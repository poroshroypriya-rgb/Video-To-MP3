package com.example.model

import android.graphics.Bitmap
import android.net.Uri
import java.io.File

enum class AudioBitrate(val kbps: Int, val labelResName: String) {
    LOW_128(128, "128 kbps"),
    STANDARD_192(192, "192 kbps"),
    HIGH_320(320, "320 kbps"),
}

data class VideoInfo(
    val uri: Uri,
    val displayName: String,
    val baseName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val thumbnail: Bitmap?,
    val hasAudioTrack: Boolean,
    val sampleRate: Int,
    val channelCount: Int,
)

data class AudioInputInfo(
    val uri: Uri,
    val displayName: String,
    val baseName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
)

data class SavedMp3(
    val id: Long,
    val uri: Uri,
    val file: File?,
    val name: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val locationLabel: String,
)

enum class ConversionStage {
    DECODING,
    ENCODING,
    SAVING,
}

sealed interface ConversionState {
    data object Idle : ConversionState
    data class Converting(
        val progress: Float,
        val stage: ConversionStage,
    ) : ConversionState

    data class Success(val savedMp3: SavedMp3) : ConversionState
    data class Error(val message: String) : ConversionState
}

data class SrtCue(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class SavedSrt(
    val uri: Uri,
    val file: File?,
    val name: String,
    val sizeBytes: Long,
    val locationLabel: String,
)

enum class SrtConversionStage {
    PREPARING_AUDIO,
    TRANSCRIBING,
    GENERATING_SRT,
}

sealed interface SrtConversionState {
    data object Idle : SrtConversionState
    data class Processing(val stage: SrtConversionStage) : SrtConversionState
    data class Success(
        val cues: List<SrtCue>,
        val srtText: String,
        val languageDetected: String?,
        val savedSrt: SavedSrt?,
    ) : SrtConversionState

    data class Error(val message: String) : SrtConversionState
}

data class PlayerState(
    val currentUri: Uri? = null,
    val trackName: String = "",
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
)
