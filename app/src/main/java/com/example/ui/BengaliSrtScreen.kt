package com.example.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.media.SrtFormatter
import com.example.model.AudioInputInfo
import com.example.model.SavedMp3
import com.example.model.SrtConversionStage
import com.example.model.SrtConversionState
import com.example.model.SrtCue

@Composable
fun BengaliSrtScreen(
    uiState: ConverterUiState,
    onApiUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleApiExpanded: () -> Unit,
    onSaveApiConfig: () -> Unit,
    onTestApiConnection: () -> Unit,
    onClearApiConfig: () -> Unit,
    onUploadAudio: () -> Unit,
    onSelectSavedMp3: (SavedMp3) -> Unit,
    onClearAudio: () -> Unit,
    onFilenameChange: (String) -> Unit,
    onDurationMinutesChange: (String) -> Unit,
    onDurationSecondsChange: (String) -> Unit,
    onResetDurationToAuto: () -> Unit,
    onGenerateSrt: () -> Unit,
    onCancelSrt: () -> Unit,
    onUpdateCueText: (Int, String) -> Unit,
    onDownloadSrt: (String) -> Unit,
    onCopySrt: (String) -> Unit,
    onShareSrt: (SrtConversionState.Success, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    var editCue by remember { mutableStateOf<SrtCue?>(null) }
    var editCueText by remember { mutableStateOf("") }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val isProcessing = uiState.srtConversionState is SrtConversionState.Processing
            val typedDurationMs = SrtFormatter.parseDurationFromMinSec(
                uiState.srtDurationMinutesInput,
                uiState.srtDurationSecondsInput,
            )
            val effectiveDurationMs = if (typedDurationMs > 0L) {
                typedDurationMs
            } else {
                uiState.srtAudioInput?.durationMs ?: 0L
            }

            SrtStudioHeroCard(
                savedMp3s = uiState.savedMp3s,
                onUploadAudio = onUploadAudio,
                onSelectSavedMp3 = onSelectSavedMp3,
            )

            AudioDurationInputCard(
                minutesInput = uiState.srtDurationMinutesInput,
                secondsInput = uiState.srtDurationSecondsInput,
                detectedDurationMs = uiState.srtAudioInput?.durationMs ?: 0L,
                effectiveDurationMs = effectiveDurationMs,
                hasUserEdited = uiState.hasUserEditedSrtDuration,
                enabled = !isProcessing,
                onMinutesChange = onDurationMinutesChange,
                onSecondsChange = onDurationSecondsChange,
                onResetToAuto = onResetDurationToAuto,
            )

            GoogleApiLinkCard(
                apiUrl = uiState.apiUrlInput,
                apiKey = uiState.apiKeyInput,
                isConfigured = uiState.isApiConfigured,
                isExpanded = uiState.isApiConfigExpanded,
                isTesting = uiState.isTestingApi,
                statusMessage = uiState.apiStatusMessage,
                statusIsError = uiState.apiStatusIsError,
                onApiUrlChange = onApiUrlChange,
                onApiKeyChange = onApiKeyChange,
                onToggleExpanded = onToggleApiExpanded,
                onSave = onSaveApiConfig,
                onTest = onTestApiConnection,
                onClear = onClearApiConfig,
            )

            if (uiState.isInspectingAudio) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                        Text(
                            text = "অডিও ফাইল পরীক্ষা করা হচ্ছে…",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                }
            }

            uiState.srtAudioInput?.let { audio ->
                AudioInputDetailsCard(
                    audio = audio,
                    effectiveDurationMs = effectiveDurationMs,
                    outputFilename = uiState.srtOutputFilename,
                    isProcessing = isProcessing,
                    onClearAudio = onClearAudio,
                    onFilenameChange = onFilenameChange,
                    onGenerateSrt = onGenerateSrt,
                )
            }

            AnimatedContent(
                targetState = uiState.srtConversionState,
                label = "srt_state_panel",
            ) { srtState ->
                when (srtState) {
                    is SrtConversionState.Idle -> Unit
                    is SrtConversionState.Processing -> {
                        SrtProcessingCard(
                            stage = srtState.stage,
                            onCancel = onCancelSrt,
                        )
                    }

                    is SrtConversionState.Success -> {
                        val suggestedName = uiState.srtOutputFilename
                            .ifBlank { uiState.srtAudioInput?.baseName ?: "subtitle" }
                        SrtSuccessAndEditorCard(
                            state = srtState,
                            baseName = suggestedName,
                            onEditCue = { cue ->
                                editCue = cue
                                editCueText = cue.text
                            },
                            onDownloadSrt = { onDownloadSrt(suggestedName) },
                            onCopySrt = { onCopySrt(srtState.srtText) },
                            onShareSrt = { onShareSrt(srtState, suggestedName) },
                        )
                    }

                    is SrtConversionState.Error -> {
                        SrtErrorCard(message = srtState.message)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    editCue?.let { cue ->
        AlertDialog(
            onDismissRequest = { editCue = null },
            title = { Text("${stringResource(R.string.srt_edit_cue_title)} (#${cue.index})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "${SrtFormatter.formatTimestamp(cue.startMs)} --> ${SrtFormatter.formatTimestamp(cue.endMs)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                    OutlinedTextField(
                        value = editCueText,
                        onValueChange = { editCueText = it },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onUpdateCueText(cue.index, editCueText)
                        editCue = null
                    },
                ) {
                    Text(stringResource(R.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editCue = null }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun AudioDurationInputCard(
    minutesInput: String,
    secondsInput: String,
    detectedDurationMs: Long,
    effectiveDurationMs: Long,
    hasUserEdited: Boolean,
    enabled: Boolean,
    onMinutesChange: (String) -> Unit,
    onSecondsChange: (String) -> Unit,
    onResetToAuto: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Schedule,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = stringResource(R.string.srt_duration_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                if (effectiveDurationMs > 0L) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = SrtFormatter.formatClockMinSec(effectiveDurationMs),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.srt_duration_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = minutesInput,
                    onValueChange = onMinutesChange,
                    enabled = enabled,
                    label = { Text(stringResource(R.string.srt_duration_minutes_label)) },
                    placeholder = { Text("2") },
                    suffix = { Text(stringResource(R.string.srt_duration_minutes_suffix)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("srt_duration_minutes_input"),
                )

                OutlinedTextField(
                    value = secondsInput,
                    onValueChange = onSecondsChange,
                    enabled = enabled,
                    label = { Text(stringResource(R.string.srt_duration_seconds_label)) },
                    placeholder = { Text("55") },
                    suffix = { Text(stringResource(R.string.srt_duration_seconds_suffix)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("srt_duration_seconds_input"),
                )
            }

            if (detectedDurationMs > 0L && hasUserEdited) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = onResetToAuto,
                        enabled = enabled,
                        modifier = Modifier.testTag("srt_duration_reset_button"),
                    ) {
                        Text(
                            text = stringResource(
                                R.string.srt_duration_use_detected,
                                SrtFormatter.formatClockMinSec(detectedDurationMs),
                            ),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GoogleApiLinkCard(
    apiUrl: String,
    apiKey: String,
    isConfigured: Boolean,
    isExpanded: Boolean,
    isTesting: Boolean,
    statusMessage: String?,
    statusIsError: Boolean,
    onApiUrlChange: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onToggleExpanded: () -> Unit,
    onSave: () -> Unit,
    onTest: () -> Unit,
    onClear: () -> Unit,
) {
    var keyVisible by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isConfigured) {
                MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Link,
                        contentDescription = null,
                        tint = if (isConfigured) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = stringResource(R.string.api_link_card_title),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (isConfigured) {
                                stringResource(R.string.api_link_connected)
                            } else {
                                stringResource(R.string.api_link_not_connected)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isConfigured) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }
                }

                TextButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier.testTag("toggle_api_link_button"),
                ) {
                    Text(
                        text = if (isExpanded) stringResource(R.string.cancel) else stringResource(R.string.api_edit_link),
                    )
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.api_link_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = apiUrl,
                        onValueChange = onApiUrlChange,
                        label = { Text(stringResource(R.string.api_url_label)) },
                        singleLine = true,
                        leadingIcon = {
                            Icon(Icons.Filled.Link, contentDescription = null)
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_api_url_input"),
                    )

                    OutlinedTextField(
                        value = apiKey,
                        onValueChange = onApiKeyChange,
                        label = { Text(stringResource(R.string.api_key_label)) },
                        singleLine = true,
                        visualTransformation = if (keyVisible) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        leadingIcon = {
                            Icon(Icons.Filled.Key, contentDescription = null)
                        },
                        trailingIcon = {
                            IconButton(onClick = { keyVisible = !keyVisible }) {
                                Icon(
                                    imageVector = if (keyVisible) {
                                        Icons.Filled.VisibilityOff
                                    } else {
                                        Icons.Filled.Visibility
                                    },
                                    contentDescription = "কী দেখুন",
                                )
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("google_api_key_input"),
                    )

                    statusMessage?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (statusIsError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onSave,
                            enabled = !isTesting,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_google_api_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.api_save_link),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        OutlinedButton(
                            onClick = onTest,
                            enabled = !isTesting,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("test_google_api_button"),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(stringResource(R.string.api_test_link), maxLines = 1)
                            }
                        }

                        if (isConfigured) {
                            IconButton(
                                onClick = onClear,
                                enabled = !isTesting,
                                modifier = Modifier.testTag("clear_google_api_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = stringResource(R.string.api_clear_link),
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SrtStudioHeroCard(
    savedMp3s: List<SavedMp3>,
    onUploadAudio: () -> Unit,
    onSelectSavedMp3: (SavedMp3) -> Unit,
) {
    var savedMenuExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                        ),
                    ),
                )
                .padding(20.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "BENGALI VOICE TO SRT",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.srt_hero_title),
                    style = MaterialTheme.typography.headlineSmall,
                )

                Text(
                    text = stringResource(R.string.srt_hero_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onUploadAudio,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("upload_mp3_for_srt_button"),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.UploadFile,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.srt_upload_mp3),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (savedMp3s.isNotEmpty()) {
                        Box {
                            OutlinedButton(
                                onClick = { savedMenuExpanded = true },
                                modifier = Modifier
                                    .height(50.dp)
                                    .testTag("pick_saved_mp3_for_srt_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.LibraryMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.srt_from_saved),
                                    maxLines = 1,
                                )
                            }

                            DropdownMenu(
                                expanded = savedMenuExpanded,
                                onDismissRequest = { savedMenuExpanded = false },
                            ) {
                                savedMp3s.take(8).forEach { mp3 ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = mp3.name,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(Icons.Filled.AudioFile, contentDescription = null)
                                        },
                                        onClick = {
                                            savedMenuExpanded = false
                                            onSelectSavedMp3(mp3)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AudioInputDetailsCard(
    audio: AudioInputInfo,
    effectiveDurationMs: Long,
    outputFilename: String,
    isProcessing: Boolean,
    onClearAudio: () -> Unit,
    onFilenameChange: (String) -> Unit,
    onGenerateSrt: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.AudioFile,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = audio.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            val displayDuration = if (effectiveDurationMs > 0L) {
                                effectiveDurationMs
                            } else {
                                audio.durationMs
                            }
                            if (displayDuration > 0L) {
                                append(formatDurationMs(displayDuration))
                                append(" · ")
                            }
                            if (audio.sizeBytes > 0L) {
                                append(formatFileSize(audio.sizeBytes))
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onClearAudio,
                    enabled = !isProcessing,
                    modifier = Modifier.testTag("clear_srt_audio_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cancel),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            OutlinedTextField(
                value = outputFilename,
                onValueChange = onFilenameChange,
                enabled = !isProcessing,
                label = { Text(stringResource(R.string.srt_output_filename_label)) },
                singleLine = true,
                suffix = {
                    Text(
                        text = "_bn.srt",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                    )
                },
                leadingIcon = {
                    Icon(Icons.Filled.Subtitles, contentDescription = null)
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("srt_filename_input"),
            )

            Button(
                onClick = onGenerateSrt,
                enabled = !isProcessing,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("generate_srt_button"),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                ),
            ) {
                Icon(
                    imageVector = Icons.Filled.Subtitles,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.srt_generate_now),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun SrtProcessingCard(
    stage: SrtConversionStage,
    onCancel: () -> Unit,
) {
    val label = when (stage) {
        SrtConversionStage.PREPARING_AUDIO -> stringResource(R.string.srt_stage_preparing)
        SrtConversionStage.TRANSCRIBING -> stringResource(R.string.srt_stage_transcribing)
        SrtConversionStage.GENERATING_SRT -> stringResource(R.string.srt_stage_formatting)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(26.dp),
                    strokeWidth = 3.dp,
                    color = MaterialTheme.colorScheme.secondary,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            LinearProgressIndicator(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(CircleShape),
                color = MaterialTheme.colorScheme.secondary,
            )

            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("cancel_srt_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(stringResource(R.string.cancel_conversion))
            }
        }
    }
}

@Composable
private fun SrtSuccessAndEditorCard(
    state: SrtConversionState.Success,
    baseName: String,
    onEditCue: (SrtCue) -> Unit,
    onDownloadSrt: () -> Unit,
    onCopySrt: () -> Unit,
    onShareSrt: () -> Unit,
) {
    var showRaw by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(28.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.srt_success_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "${state.cues.size}টি সাবটাইটেল লাইন · ${baseName}_bn.srt",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            state.savedSrt?.let { saved ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = saved.locationLabel,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = formatFileSize(saved.sizeBytes),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onDownloadSrt,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("download_srt_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondary,
                        contentColor = MaterialTheme.colorScheme.onSecondary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.srt_download_button), maxLines = 1)
                }

                OutlinedButton(
                    onClick = onCopySrt,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("copy_srt_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = stringResource(R.string.srt_copy_button),
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.srt_copy_button), maxLines = 1)
                }

                IconButton(
                    onClick = onShareSrt,
                    modifier = Modifier.testTag("share_srt_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = stringResource(R.string.share_mp3),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !showRaw,
                    onClick = { showRaw = false },
                    label = { Text(stringResource(R.string.srt_preview_cues)) },
                )
                FilterChip(
                    selected = showRaw,
                    onClick = { showRaw = true },
                    label = { Text(stringResource(R.string.srt_preview_raw)) },
                )
            }

            if (showRaw) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = state.srtText,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.cues.forEach { cue ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Text(
                                        text = "#${cue.index} · ${SrtFormatter.formatTimestamp(cue.startMs)} --> ${SrtFormatter.formatTimestamp(cue.endMs)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.secondary,
                                    )
                                    Text(
                                        text = cue.text,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                }
                                IconButton(
                                    onClick = { onEditCue(cue) },
                                    modifier = Modifier.testTag("edit_cue_${cue.index}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = stringResource(R.string.srt_edit_cue_title),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SrtErrorCard(message: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}
