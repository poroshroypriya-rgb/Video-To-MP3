package com.example.media

import android.content.Context
import android.media.MediaPlayer
import android.net.Uri
import com.example.model.PlayerState
import com.example.model.SavedMp3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class Mp3PlayerController(
    private val scope: CoroutineScope,
) {
    private val _playerState = MutableStateFlow(PlayerState())
    val playerState: StateFlow<PlayerState> = _playerState.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var progressJob: Job? = null

    fun playOrToggle(context: Context, mp3: SavedMp3) {
        val current = _playerState.value
        if (current.currentUri == mp3.uri && mediaPlayer != null) {
            val player = mediaPlayer!!
            if (player.isPlaying) {
                player.pause()
                _playerState.value = current.copy(isPlaying = false)
                progressJob?.cancel()
            } else {
                player.start()
                _playerState.value = current.copy(isPlaying = true)
                startTicker()
            }
            return
        }

        stop()
        try {
            val player = MediaPlayer().apply {
                setDataSource(context, mp3.uri)
                prepare()
                setOnCompletionListener {
                    progressJob?.cancel()
                    _playerState.value = _playerState.value.copy(
                        isPlaying = false,
                        positionMs = 0L,
                    )
                    try {
                        seekTo(0)
                    } catch (_: Exception) {
                    }
                }
                start()
            }
            mediaPlayer = player
            val realDuration = player.duration.toLong().takeIf { it > 0L } ?: mp3.durationMs
            _playerState.value = PlayerState(
                currentUri = mp3.uri,
                trackName = mp3.name,
                isPlaying = true,
                positionMs = 0L,
                durationMs = realDuration,
            )
            startTicker()
        } catch (_: Exception) {
            stop()
        }
    }

    fun toggleCurrentPlayPause() {
        val player = mediaPlayer ?: return
        val current = _playerState.value
        if (player.isPlaying) {
            player.pause()
            progressJob?.cancel()
            _playerState.value = current.copy(isPlaying = false)
        } else {
            player.start()
            _playerState.value = current.copy(isPlaying = true)
            startTicker()
        }
    }

    fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _playerState.value.durationMs.coerceAtLeast(0L))
        try {
            player.seekTo(clamped.toInt())
            _playerState.value = _playerState.value.copy(positionMs = clamped)
        } catch (_: Exception) {
        }
    }

    fun stopIfPlayingUri(uri: Uri) {
        if (_playerState.value.currentUri == uri) {
            stop()
        }
    }

    fun stop() {
        progressJob?.cancel()
        progressJob = null
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        _playerState.value = PlayerState()
    }

    private fun startTicker() {
        progressJob?.cancel()
        progressJob = scope.launch {
            while (isActive) {
                val player = mediaPlayer
                if (player != null && player.isPlaying) {
                    _playerState.value = _playerState.value.copy(
                        positionMs = player.currentPosition.toLong(),
                        isPlaying = true,
                    )
                }
                delay(200L)
            }
        }
    }
}
