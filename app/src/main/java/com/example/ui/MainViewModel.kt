package com.example.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.ai.BengaliSrtAiService
import com.example.ai.DEFAULT_GOOGLE_GEMINI_URL
import com.example.ai.GoogleApiLinkResolver
import com.example.media.Mp3PlayerController
import com.example.media.Mp3StorageManager
import com.example.media.SrtFormatter
import com.example.media.SrtStorageManager
import com.example.media.VideoToMp3Converter
import com.example.model.AudioBitrate
import com.example.model.AudioInputInfo
import com.example.model.ConversionStage
import com.example.model.ConversionState
import com.example.model.PlayerState
import com.example.model.SavedMp3
import com.example.model.SrtConversionStage
import com.example.model.SrtConversionState
import com.example.model.VideoInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val TAG = "MainViewModel"
private val Context.settingsDataStore by preferencesDataStore(name = "mp3_converter_prefs")

data class ConverterUiState(
    val selectedVideo: VideoInfo? = null,
    val isInspectingVideo: Boolean = false,
    val outputFilename: String = "",
    val selectedBitrate: AudioBitrate = AudioBitrate.STANDARD_192,
    val trimEnabled: Boolean = false,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = 0L,
    val conversionState: ConversionState = ConversionState.Idle,
    val savedMp3s: List<SavedMp3> = emptyList(),
    val isLoadingSaved: Boolean = false,
    // Google API Link & Key state
    val apiUrlInput: String = DEFAULT_GOOGLE_GEMINI_URL,
    val apiKeyInput: String = "",
    val isApiConfigured: Boolean = false,
    val isApiConfigExpanded: Boolean = true,
    val isTestingApi: Boolean = false,
    val apiStatusMessage: String? = null,
    val apiStatusIsError: Boolean = false,
    // Bengali SRT state
    val srtAudioInput: AudioInputInfo? = null,
    val isInspectingAudio: Boolean = false,
    val srtOutputFilename: String = "",
    val srtDurationMinutesInput: String = "",
    val srtDurationSecondsInput: String = "",
    val hasUserEditedSrtDuration: Boolean = false,
    val srtConversionState: SrtConversionState = SrtConversionState.Idle,
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val bitrateKey = intPreferencesKey("preferred_bitrate_kbps")
    private val googleApiUrlKey = stringPreferencesKey("google_api_url")
    private val googleApiKeyPref = stringPreferencesKey("google_api_key")

    private val playerController = Mp3PlayerController(viewModelScope)
    private val srtAiService by lazy { BengaliSrtAiService() }

    private val _uiState = MutableStateFlow(ConverterUiState())
    val uiState: StateFlow<ConverterUiState> = _uiState.asStateFlow()

    val playerState: StateFlow<PlayerState> = playerController.playerState

    private val _snackbarEvents = MutableSharedFlow<String>()
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var conversionJob: Job? = null
    private var srtJob: Job? = null
    private var pendingExportMp3: SavedMp3? = null

    init {
        viewModelScope.launch {
            val prefs = getApplication<Application>().settingsDataStore.data.first()
            val savedKbps = prefs[bitrateKey]
            val bitrate = AudioBitrate.entries.find { it.kbps == savedKbps } ?: AudioBitrate.STANDARD_192

            val rawSavedUrl = prefs[googleApiUrlKey].orEmpty()
            val savedUrl = if (rawSavedUrl.isBlank() ||
                rawSavedUrl == "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent"
            ) {
                if (rawSavedUrl.isNotBlank()) {
                    getApplication<Application>().settingsDataStore.edit { editable ->
                        editable[googleApiUrlKey] = DEFAULT_GOOGLE_GEMINI_URL
                    }
                }
                DEFAULT_GOOGLE_GEMINI_URL
            } else {
                rawSavedUrl
            }
            val savedKey = prefs[googleApiKeyPref].orEmpty()
            val resolved = GoogleApiLinkResolver.resolve(savedUrl, savedKey)

            _uiState.update {
                it.copy(
                    selectedBitrate = bitrate,
                    apiUrlInput = savedUrl,
                    apiKeyInput = savedKey,
                    isApiConfigured = resolved.isConfigured,
                    isApiConfigExpanded = !resolved.isConfigured,
                )
            }
        }
        refreshSavedMp3s()
    }

    fun onVideoSelected(uri: Uri) {
        conversionJob?.cancel()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingVideo = true,
                    conversionState = ConversionState.Idle,
                )
            }
            try {
                val info = VideoToMp3Converter.inspectVideo(getApplication(), uri)
                _uiState.update {
                    it.copy(
                        selectedVideo = info,
                        isInspectingVideo = false,
                        outputFilename = info.baseName,
                        trimEnabled = false,
                        trimStartMs = 0L,
                        trimEndMs = info.durationMs,
                        conversionState = if (info.hasAudioTrack) {
                            ConversionState.Idle
                        } else {
                            ConversionState.Error(
                                getApplication<Application>().getString(R.string.error_no_audio_track),
                            )
                        },
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isInspectingVideo = false,
                        conversionState = ConversionState.Error(
                            e.localizedMessage
                                ?: getApplication<Application>().getString(R.string.error_conversion_failed),
                        ),
                    )
                }
            }
        }
    }

    fun updateOutputFilename(name: String) {
        _uiState.update { it.copy(outputFilename = name) }
    }

    fun selectBitrate(bitrate: AudioBitrate) {
        _uiState.update { it.copy(selectedBitrate = bitrate) }
        viewModelScope.launch {
            getApplication<Application>().settingsDataStore.edit { prefs ->
                prefs[bitrateKey] = bitrate.kbps
            }
        }
    }

    fun toggleTrim(enabled: Boolean) {
        val duration = _uiState.value.selectedVideo?.durationMs ?: 0L
        _uiState.update {
            it.copy(
                trimEnabled = enabled,
                trimStartMs = 0L,
                trimEndMs = duration,
            )
        }
    }

    fun updateTrimRange(startMs: Long, endMs: Long) {
        val duration = _uiState.value.selectedVideo?.durationMs ?: 0L
        val safeStart = startMs.coerceIn(0L, duration)
        val safeEnd = endMs.coerceIn(safeStart, duration)
        _uiState.update {
            it.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
        }
    }

    fun startConversion() {
        val state = _uiState.value
        val video = state.selectedVideo ?: return
        if (!video.hasAudioTrack) {
            _uiState.update {
                it.copy(
                    conversionState = ConversionState.Error(
                        getApplication<Application>().getString(R.string.error_no_audio_track),
                    ),
                )
            }
            return
        }

        conversionJob?.cancel()
        conversionJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    conversionState = ConversionState.Converting(0.02f, ConversionStage.DECODING),
                )
            }
            try {
                val startMs = if (state.trimEnabled) state.trimStartMs else 0L
                val endMs = if (state.trimEnabled && state.trimEndMs > startMs + 500L) {
                    state.trimEndMs
                } else {
                    0L
                }
                val savedMp3 = VideoToMp3Converter.convertToMp3(
                    context = getApplication(),
                    videoUri = video.uri,
                    outputBaseName = state.outputFilename.ifBlank { video.baseName },
                    bitrateKbps = state.selectedBitrate.kbps,
                    startMs = startMs,
                    endMs = endMs,
                    totalVideoDurationMs = video.durationMs,
                    onProgress = { progress, stage ->
                        _uiState.update {
                            it.copy(conversionState = ConversionState.Converting(progress, stage))
                        }
                    },
                )
                _uiState.update {
                    it.copy(conversionState = ConversionState.Success(savedMp3))
                }
                refreshSavedMp3s()
            } catch (_: CancellationException) {
                _uiState.update { it.copy(conversionState = ConversionState.Idle) }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        conversionState = ConversionState.Error(
                            e.localizedMessage
                                ?: getApplication<Application>().getString(R.string.error_conversion_failed),
                        ),
                    )
                }
            }
        }
    }

    fun cancelConversion() {
        conversionJob?.cancel()
        conversionJob = null
        _uiState.update { it.copy(conversionState = ConversionState.Idle) }
    }

    fun clearVideoSelection() {
        conversionJob?.cancel()
        _uiState.update {
            it.copy(
                selectedVideo = null,
                outputFilename = "",
                trimEnabled = false,
                conversionState = ConversionState.Idle,
            )
        }
    }

    // --- Google API Link Configuration ---

    fun updateApiUrlInput(url: String) {
        _uiState.update { it.copy(apiUrlInput = url, apiStatusMessage = null) }
    }

    fun updateApiKeyInput(key: String) {
        _uiState.update { it.copy(apiKeyInput = key, apiStatusMessage = null) }
    }

    fun toggleApiConfigExpanded() {
        _uiState.update { it.copy(isApiConfigExpanded = !it.isApiConfigExpanded) }
    }

    fun saveGoogleApiConfig() {
        val state = _uiState.value
        val resolved = GoogleApiLinkResolver.resolve(state.apiUrlInput, state.apiKeyInput)
        if (!resolved.isConfigured) {
            _uiState.update {
                it.copy(
                    isApiConfigured = false,
                    apiStatusMessage = getApplication<Application>().getString(R.string.api_missing_error),
                    apiStatusIsError = true,
                )
            }
            return
        }

        viewModelScope.launch {
            getApplication<Application>().settingsDataStore.edit { prefs ->
                prefs[googleApiUrlKey] = resolved.endpointUrl
                prefs[googleApiKeyPref] = resolved.apiKey
            }
            val msg = getApplication<Application>().getString(R.string.api_saved_message)
            _uiState.update {
                it.copy(
                    apiUrlInput = resolved.endpointUrl,
                    apiKeyInput = resolved.apiKey,
                    isApiConfigured = true,
                    isApiConfigExpanded = false,
                    apiStatusMessage = msg,
                    apiStatusIsError = false,
                )
            }
            _snackbarEvents.emit(msg)
        }
    }

    fun testGoogleApiConnection() {
        val state = _uiState.value
        val resolved = GoogleApiLinkResolver.resolve(state.apiUrlInput, state.apiKeyInput)
        if (!resolved.isConfigured) {
            _uiState.update {
                it.copy(
                    apiStatusMessage = getApplication<Application>().getString(R.string.api_missing_error),
                    apiStatusIsError = true,
                )
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isTestingApi = true, apiStatusMessage = null) }
            try {
                srtAiService.testConnection(resolved.endpointUrl, resolved.apiKey)
                getApplication<Application>().settingsDataStore.edit { prefs ->
                    prefs[googleApiUrlKey] = resolved.endpointUrl
                    prefs[googleApiKeyPref] = resolved.apiKey
                }
                _uiState.update {
                    it.copy(
                        apiUrlInput = resolved.endpointUrl,
                        apiKeyInput = resolved.apiKey,
                        isApiConfigured = true,
                        isTestingApi = false,
                        apiStatusMessage = getApplication<Application>().getString(R.string.api_test_success),
                        apiStatusIsError = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isTestingApi = false,
                        apiStatusMessage = e.localizedMessage ?: "API সংযোগ যাচাই ব্যর্থ হয়েছে।",
                        apiStatusIsError = true,
                    )
                }
            }
        }
    }

    fun clearGoogleApiConfig() {
        viewModelScope.launch {
            getApplication<Application>().settingsDataStore.edit { prefs ->
                prefs[googleApiUrlKey] = DEFAULT_GOOGLE_GEMINI_URL
                prefs[googleApiKeyPref] = ""
            }
            _uiState.update {
                it.copy(
                    apiUrlInput = DEFAULT_GOOGLE_GEMINI_URL,
                    apiKeyInput = "",
                    isApiConfigured = false,
                    isApiConfigExpanded = true,
                    apiStatusMessage = null,
                    apiStatusIsError = false,
                )
            }
        }
    }

    // --- Bengali SRT actions ---

    fun onAudioSelectedForSrt(uri: Uri) {
        srtJob?.cancel()
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isInspectingAudio = true,
                    srtConversionState = SrtConversionState.Idle,
                )
            }
            try {
                val info = VideoToMp3Converter.inspectAudio(getApplication(), uri)
                _uiState.update { state ->
                    val shouldAutoFill = !state.hasUserEditedSrtDuration ||
                        (state.srtDurationMinutesInput.isBlank() && state.srtDurationSecondsInput.isBlank())
                    val (autoMin, autoSec) = SrtFormatter.splitDurationToMinSec(info.durationMs)
                    state.copy(
                        srtAudioInput = info,
                        isInspectingAudio = false,
                        srtOutputFilename = info.baseName,
                        srtDurationMinutesInput = if (shouldAutoFill) autoMin else state.srtDurationMinutesInput,
                        srtDurationSecondsInput = if (shouldAutoFill) autoSec else state.srtDurationSecondsInput,
                        srtConversionState = SrtConversionState.Idle,
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to inspect selected audio for SRT", e)
                _uiState.update {
                    it.copy(
                        isInspectingAudio = false,
                        srtConversionState = SrtConversionState.Error(
                            e.localizedMessage ?: "অডিও ফাইল পড়া যায়নি।",
                        ),
                    )
                }
            }
        }
    }

    fun onSavedMp3SelectedForSrt(mp3: SavedMp3) {
        srtJob?.cancel()
        val base = mp3.name.substringBeforeLast('.').ifBlank { "audio" }
        _uiState.update { state ->
            val shouldAutoFill = !state.hasUserEditedSrtDuration ||
                (state.srtDurationMinutesInput.isBlank() && state.srtDurationSecondsInput.isBlank())
            val (autoMin, autoSec) = SrtFormatter.splitDurationToMinSec(mp3.durationMs)
            state.copy(
                srtAudioInput = AudioInputInfo(
                    uri = mp3.uri,
                    displayName = mp3.name,
                    baseName = base,
                    durationMs = mp3.durationMs,
                    sizeBytes = mp3.sizeBytes,
                    mimeType = "audio/mpeg",
                ),
                isInspectingAudio = false,
                srtOutputFilename = base,
                srtDurationMinutesInput = if (shouldAutoFill) autoMin else state.srtDurationMinutesInput,
                srtDurationSecondsInput = if (shouldAutoFill) autoSec else state.srtDurationSecondsInput,
                srtConversionState = SrtConversionState.Idle,
            )
        }
    }

    fun updateSrtFilename(name: String) {
        _uiState.update { it.copy(srtOutputFilename = name) }
    }

    fun updateSrtDurationMinutes(input: String) {
        val cleaned = SrtFormatter.filterDurationDigits(input, maxLength = 3)
        _uiState.update {
            it.copy(
                srtDurationMinutesInput = cleaned,
                hasUserEditedSrtDuration = true,
            )
        }
    }

    fun updateSrtDurationSeconds(input: String) {
        val cleaned = SrtFormatter.filterDurationDigits(input, maxLength = 3)
        _uiState.update {
            it.copy(
                srtDurationSecondsInput = cleaned,
                hasUserEditedSrtDuration = true,
            )
        }
    }

    fun resetSrtDurationToAuto() {
        val detectedMs = _uiState.value.srtAudioInput?.durationMs ?: 0L
        val (autoMin, autoSec) = SrtFormatter.splitDurationToMinSec(detectedMs)
        _uiState.update {
            it.copy(
                srtDurationMinutesInput = autoMin,
                srtDurationSecondsInput = autoSec,
                hasUserEditedSrtDuration = false,
            )
        }
    }

    fun clearSrtAudio() {
        srtJob?.cancel()
        _uiState.update {
            it.copy(
                srtAudioInput = null,
                srtOutputFilename = "",
                srtDurationMinutesInput = "",
                srtDurationSecondsInput = "",
                hasUserEditedSrtDuration = false,
                srtConversionState = SrtConversionState.Idle,
            )
        }
    }

    private fun resolveEffectiveSrtDurationMs(state: ConverterUiState): Long {
        val typedMs = SrtFormatter.parseDurationFromMinSec(
            state.srtDurationMinutesInput,
            state.srtDurationSecondsInput,
        )
        return if (typedMs > 0L) typedMs else (state.srtAudioInput?.durationMs ?: 0L)
    }

    fun generateBengaliSrt() {
        val state = _uiState.value
        val audio = state.srtAudioInput ?: return
        val resolved = GoogleApiLinkResolver.resolve(state.apiUrlInput, state.apiKeyInput)
        if (!resolved.isConfigured) {
            _uiState.update {
                it.copy(
                    isApiConfigExpanded = true,
                    srtConversionState = SrtConversionState.Error(
                        getApplication<Application>().getString(R.string.api_missing_error),
                    ),
                )
            }
            return
        }

        val effectiveDurationMs = resolveEffectiveSrtDurationMs(state)

        srtJob?.cancel()
        srtJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    srtConversionState = SrtConversionState.Processing(SrtConversionStage.PREPARING_AUDIO),
                )
            }
            try {
                val result = srtAiService.generateBengaliSrt(
                    context = getApplication(),
                    audioInfo = audio,
                    rawApiUrl = resolved.endpointUrl,
                    rawApiKey = resolved.apiKey,
                    targetDurationMs = effectiveDurationMs,
                    onStagePreparingDone = {
                        _uiState.update {
                            it.copy(
                                srtConversionState = SrtConversionState.Processing(
                                    SrtConversionStage.TRANSCRIBING,
                                ),
                            )
                        }
                    },
                )

                _uiState.update {
                    it.copy(
                        srtConversionState = SrtConversionState.Processing(
                            SrtConversionStage.GENERATING_SRT,
                        ),
                    )
                }

                val savedSrt = try {
                    SrtStorageManager.saveSrtToDownloads(
                        context = getApplication(),
                        desiredBaseName = state.srtOutputFilename.ifBlank { audio.baseName },
                        srtContent = result.srtText,
                    )
                } catch (e: Exception) {
                    Log.w(TAG, "Auto-save to Downloads failed; user can still use Save As", e)
                    null
                }

                _uiState.update {
                    it.copy(
                        srtConversionState = SrtConversionState.Success(
                            cues = result.cues,
                            srtText = result.srtText,
                            languageDetected = result.languageDetected,
                            savedSrt = savedSrt,
                        ),
                    )
                }
            } catch (e: CancellationException) {
                _uiState.update { it.copy(srtConversionState = SrtConversionState.Idle) }
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Bengali SRT generation failed", e)
                _uiState.update {
                    it.copy(
                        srtConversionState = SrtConversionState.Error(
                            e.localizedMessage
                                ?: getApplication<Application>().getString(R.string.error_conversion_failed),
                        ),
                    )
                }
            }
        }
    }

    fun cancelSrtGeneration() {
        srtJob?.cancel()
        srtJob = null
        _uiState.update { it.copy(srtConversionState = SrtConversionState.Idle) }
    }

    fun updateSrtCueText(cueIndex: Int, newText: String) {
        val current = _uiState.value.srtConversionState as? SrtConversionState.Success ?: return
        val maxDurationMs = resolveEffectiveSrtDurationMs(_uiState.value)
        val updatedCues = SrtFormatter.normalizeCues(
            rawCues = current.cues.map { cue ->
                if (cue.index == cueIndex) cue.copy(text = newText) else cue
            },
            maxDurationMs = maxDurationMs,
        )
        val updatedText = SrtFormatter.buildSrtString(updatedCues)
        _uiState.update {
            it.copy(
                srtConversionState = current.copy(
                    cues = updatedCues,
                    srtText = updatedText,
                ),
            )
        }
        current.savedSrt?.let { existingSaved ->
            viewModelScope.launch {
                try {
                    val refreshed = SrtStorageManager.updateSavedSrt(
                        context = getApplication(),
                        savedSrt = existingSaved,
                        srtContent = updatedText,
                    )
                    _uiState.update { state ->
                        val s = state.srtConversionState
                        if (s is SrtConversionState.Success) {
                            state.copy(srtConversionState = s.copy(savedSrt = refreshed))
                        } else {
                            state
                        }
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to update saved SRT after cue edit", e)
                }
            }
        }
    }

    fun exportSrtToCustomUri(destinationUri: Uri) {
        val current = _uiState.value.srtConversionState as? SrtConversionState.Success ?: return
        viewModelScope.launch {
            try {
                SrtStorageManager.writeSrtToCustomUri(
                    context = getApplication(),
                    destinationUri = destinationUri,
                    srtContent = current.srtText,
                )
                _snackbarEvents.emit(
                    getApplication<Application>().getString(R.string.srt_downloaded_message),
                )
            } catch (e: Exception) {
                Log.e(TAG, "Failed to write SRT to custom URI", e)
                _snackbarEvents.emit(
                    e.localizedMessage
                        ?: getApplication<Application>().getString(R.string.error_conversion_failed),
                )
            }
        }
    }

    fun emitSnackbar(message: String) {
        viewModelScope.launch {
            _snackbarEvents.emit(message)
        }
    }

    // --- Saved MP3s & Playback ---

    fun refreshSavedMp3s() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingSaved = true) }
            val list = Mp3StorageManager.loadSavedMp3s(getApplication())
            _uiState.update { it.copy(savedMp3s = list, isLoadingSaved = false) }
        }
    }

    fun playOrToggle(mp3: SavedMp3) {
        playerController.playOrToggle(getApplication(), mp3)
    }

    fun toggleCurrentPlayPause() {
        playerController.toggleCurrentPlayPause()
    }

    fun seekTo(positionMs: Long) {
        playerController.seekTo(positionMs)
    }

    fun stopPlayer() {
        playerController.stop()
    }

    fun setPendingExportMp3(mp3: SavedMp3) {
        pendingExportMp3 = mp3
    }

    fun exportPendingMp3ToUri(destinationUri: Uri) {
        val targetMp3 = pendingExportMp3 ?: return
        pendingExportMp3 = null
        viewModelScope.launch {
            try {
                Mp3StorageManager.copyToCustomUri(
                    context = getApplication(),
                    sourceUri = targetMp3.uri,
                    destinationUri = destinationUri,
                )
                _snackbarEvents.emit(
                    getApplication<Application>().getString(R.string.saved_to_custom_success),
                )
            } catch (e: Exception) {
                _snackbarEvents.emit(
                    e.localizedMessage
                        ?: getApplication<Application>().getString(R.string.error_conversion_failed),
                )
            }
        }
    }

    fun renameMp3(mp3: SavedMp3, newName: String) {
        viewModelScope.launch {
            val ok = Mp3StorageManager.renameMp3(getApplication(), mp3, newName)
            if (ok) {
                refreshSavedMp3s()
            }
        }
    }

    fun deleteMp3(mp3: SavedMp3) {
        viewModelScope.launch {
            playerController.stopIfPlayingUri(mp3.uri)
            val ok = Mp3StorageManager.deleteMp3(getApplication(), mp3)
            if (ok) {
                val currentState = _uiState.value.conversionState
                if (currentState is ConversionState.Success && currentState.savedMp3.uri == mp3.uri) {
                    _uiState.update { it.copy(conversionState = ConversionState.Idle) }
                }
                refreshSavedMp3s()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        conversionJob?.cancel()
        srtJob?.cancel()
        playerController.stop()
    }
}
