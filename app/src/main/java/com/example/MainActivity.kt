package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.media.Mp3StorageManager
import com.example.media.SrtStorageManager
import com.example.model.SavedMp3
import com.example.model.SrtConversionState
import com.example.ui.BengaliSrtScreen
import com.example.ui.ConverterScreen
import com.example.ui.MainViewModel
import com.example.ui.MiniPlayerBar
import com.example.ui.SavedMp3sScreen
import com.example.ui.theme.Mp3ConverterTheme

enum class AppTab {
    CONVERT,
    SRT,
    SAVED,
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContent {
            Mp3ConverterTheme {
                Mp3ConverterApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Mp3ConverterApp(
    viewModel: MainViewModel = viewModel(),
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playerState by viewModel.playerState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(AppTab.CONVERT) }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.snackbarEvents.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    if (currentTab != AppTab.CONVERT) {
        BackHandler {
            currentTab = AppTab.CONVERT
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            viewModel.onVideoSelected(uri)
        }
    }

    val openVideoDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onVideoSelected(uri)
        }
    }

    val openAudioForSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.onAudioSelectedForSrt(uri)
        }
    }

    val createMp3Launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/mpeg"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportPendingMp3ToUri(uri)
        }
    }

    val createSrtLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/x-subrip"),
    ) { uri ->
        if (uri != null) {
            viewModel.exportSrtToCustomUri(uri)
        }
    }

    val launchSaveAs: (SavedMp3) -> Unit = { mp3 ->
        viewModel.setPendingExportMp3(mp3)
        val suggested = if (mp3.name.endsWith(".mp3", ignoreCase = true)) {
            mp3.name
        } else {
            "${mp3.name}.mp3"
        }
        createMp3Launcher.launch(suggested)
    }

    val launchShareMp3: (SavedMp3) -> Unit = { mp3 ->
        val shareIntent = Mp3StorageManager.createShareIntent(context, mp3)
        context.startActivity(
            Intent.createChooser(shareIntent, context.getString(R.string.share_mp3)),
        )
    }

    val launchDownloadSrt: (String) -> Unit = { baseName ->
        val clean = SrtStorageManager.sanitizeSrtBaseName(baseName)
        createSrtLauncher.launch("${clean}_bn.srt")
    }

    val launchCopySrt: (String) -> Unit = { srtText ->
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Bengali SRT", srtText))
        viewModel.emitSnackbar(context.getString(R.string.srt_copied_message))
    }

    val launchShareSrt: (SrtConversionState.Success, String) -> Unit = { state, baseName ->
        val shareIntent = SrtStorageManager.createShareIntent(
            context = context,
            savedSrt = state.savedSrt,
            srtContent = state.srtText,
            baseName = baseName,
        )
        context.startActivity(
            Intent.createChooser(shareIntent, context.getString(R.string.share_mp3)),
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
            },
            bottomBar = {
                Column {
                    MiniPlayerBar(
                        playerState = playerState,
                        onTogglePlayPause = viewModel::toggleCurrentPlayPause,
                        onSeekTo = viewModel::seekTo,
                        onClose = viewModel::stopPlayer,
                    )
                    if (!useRail) {
                        NavigationBar {
                            NavigationBarItem(
                                selected = currentTab == AppTab.CONVERT,
                                onClick = { currentTab = AppTab.CONVERT },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == AppTab.CONVERT) {
                                            Icons.Filled.AudioFile
                                        } else {
                                            Icons.Outlined.AudioFile
                                        },
                                        contentDescription = stringResource(R.string.tab_convert),
                                    )
                                },
                                label = { Text(stringResource(R.string.tab_convert)) },
                                modifier = Modifier.testTag("nav_tab_convert"),
                            )
                            NavigationBarItem(
                                selected = currentTab == AppTab.SRT,
                                onClick = { currentTab = AppTab.SRT },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == AppTab.SRT) {
                                            Icons.Filled.Subtitles
                                        } else {
                                            Icons.Outlined.Subtitles
                                        },
                                        contentDescription = stringResource(R.string.tab_srt),
                                    )
                                },
                                label = { Text(stringResource(R.string.tab_srt)) },
                                modifier = Modifier.testTag("nav_tab_srt"),
                            )
                            NavigationBarItem(
                                selected = currentTab == AppTab.SAVED,
                                onClick = {
                                    currentTab = AppTab.SAVED
                                    viewModel.refreshSavedMp3s()
                                },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (uiState.savedMp3s.isNotEmpty()) {
                                                Badge {
                                                    Text("${uiState.savedMp3s.size}")
                                                }
                                            }
                                        },
                                    ) {
                                        Icon(
                                            imageVector = if (currentTab == AppTab.SAVED) {
                                                Icons.Filled.LibraryMusic
                                            } else {
                                                Icons.Outlined.LibraryMusic
                                            },
                                            contentDescription = stringResource(R.string.tab_saved),
                                        )
                                    }
                                },
                                label = { Text(stringResource(R.string.tab_saved)) },
                                modifier = Modifier.testTag("nav_tab_saved"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(modifier = Modifier.fillMaxHeight()) {
                        NavigationRailItem(
                            selected = currentTab == AppTab.CONVERT,
                            onClick = { currentTab = AppTab.CONVERT },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.CONVERT) {
                                        Icons.Filled.AudioFile
                                    } else {
                                        Icons.Outlined.AudioFile
                                    },
                                    contentDescription = stringResource(R.string.tab_convert),
                                )
                            },
                            label = { Text(stringResource(R.string.tab_convert)) },
                            modifier = Modifier.testTag("rail_tab_convert"),
                        )
                        NavigationRailItem(
                            selected = currentTab == AppTab.SRT,
                            onClick = { currentTab = AppTab.SRT },
                            icon = {
                                Icon(
                                    imageVector = if (currentTab == AppTab.SRT) {
                                        Icons.Filled.Subtitles
                                    } else {
                                        Icons.Outlined.Subtitles
                                    },
                                    contentDescription = stringResource(R.string.tab_srt),
                                )
                            },
                            label = { Text(stringResource(R.string.tab_srt)) },
                            modifier = Modifier.testTag("rail_tab_srt"),
                        )
                        NavigationRailItem(
                            selected = currentTab == AppTab.SAVED,
                            onClick = {
                                currentTab = AppTab.SAVED
                                viewModel.refreshSavedMp3s()
                            },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (uiState.savedMp3s.isNotEmpty()) {
                                            Badge {
                                                Text("${uiState.savedMp3s.size}")
                                            }
                                        }
                                    },
                                ) {
                                    Icon(
                                        imageVector = if (currentTab == AppTab.SAVED) {
                                            Icons.Filled.LibraryMusic
                                        } else {
                                            Icons.Outlined.LibraryMusic
                                        },
                                        contentDescription = stringResource(R.string.tab_saved),
                                    )
                                }
                            },
                            label = { Text(stringResource(R.string.tab_saved)) },
                            modifier = Modifier.testTag("rail_tab_saved"),
                        )
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (currentTab) {
                        AppTab.CONVERT -> {
                            ConverterScreen(
                                uiState = uiState,
                                playerState = playerState,
                                onPickVideoGallery = {
                                    photoPickerLauncher.launch(
                                        PickVisualMediaRequest(
                                            ActivityResultContracts.PickVisualMedia.VideoOnly,
                                        ),
                                    )
                                },
                                onPickVideoFiles = {
                                    openVideoDocumentLauncher.launch(arrayOf("video/*"))
                                },
                                onClearVideo = viewModel::clearVideoSelection,
                                onFilenameChange = viewModel::updateOutputFilename,
                                onBitrateSelect = viewModel::selectBitrate,
                                onToggleTrim = viewModel::toggleTrim,
                                onTrimRangeChange = viewModel::updateTrimRange,
                                onConvertClick = viewModel::startConversion,
                                onCancelConversion = viewModel::cancelConversion,
                                onPlayMp3 = viewModel::playOrToggle,
                                onSaveAsMp3 = launchSaveAs,
                                onShareMp3 = launchShareMp3,
                            )
                        }

                        AppTab.SRT -> {
                            BengaliSrtScreen(
                                uiState = uiState,
                                onApiUrlChange = viewModel::updateApiUrlInput,
                                onApiKeyChange = viewModel::updateApiKeyInput,
                                onToggleApiExpanded = viewModel::toggleApiConfigExpanded,
                                onSaveApiConfig = viewModel::saveGoogleApiConfig,
                                onTestApiConnection = viewModel::testGoogleApiConnection,
                                onClearApiConfig = viewModel::clearGoogleApiConfig,
                                onUploadAudio = {
                                    openAudioForSrtLauncher.launch(
                                        arrayOf("audio/mpeg", "audio/mp3", "audio/*"),
                                    )
                                },
                                onSelectSavedMp3 = viewModel::onSavedMp3SelectedForSrt,
                                onClearAudio = viewModel::clearSrtAudio,
                                onFilenameChange = viewModel::updateSrtFilename,
                                onDurationMinutesChange = viewModel::updateSrtDurationMinutes,
                                onDurationSecondsChange = viewModel::updateSrtDurationSeconds,
                                onResetDurationToAuto = viewModel::resetSrtDurationToAuto,
                                onGenerateSrt = viewModel::generateBengaliSrt,
                                onCancelSrt = viewModel::cancelSrtGeneration,
                                onUpdateCueText = viewModel::updateSrtCueText,
                                onDownloadSrt = launchDownloadSrt,
                                onCopySrt = launchCopySrt,
                                onShareSrt = launchShareSrt,
                            )
                        }

                        AppTab.SAVED -> {
                            SavedMp3sScreen(
                                savedMp3s = uiState.savedMp3s,
                                isLoading = uiState.isLoadingSaved,
                                playerState = playerState,
                                onRefresh = viewModel::refreshSavedMp3s,
                                onPlayToggle = viewModel::playOrToggle,
                                onSaveAs = launchSaveAs,
                                onShare = launchShareMp3,
                                onConvertToSrt = { mp3 ->
                                    viewModel.onSavedMp3SelectedForSrt(mp3)
                                    currentTab = AppTab.SRT
                                },
                                onRename = viewModel::renameMp3,
                                onDelete = viewModel::deleteMp3,
                                onGoToConverter = { currentTab = AppTab.CONVERT },
                            )
                        }
                    }
                }
            }
        }
    }
}
