package com.zentora.drop.media

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AudioPlaybackState(
    val activeUri: String? = null,
    val title: String = "",
    val isPlaying: Boolean = false
)

class AudioPreviewPlayer(private val context: Context) {

    private var mediaPlayer: MediaPlayer? = null
    private val _state = MutableStateFlow(AudioPlaybackState())
    val state: StateFlow<AudioPlaybackState> = _state.asStateFlow()

    fun togglePlay(uriString: String, title: String, onError: (String) -> Unit = {}) {
        val current = _state.value
        if (current.activeUri == uriString && mediaPlayer != null) {
            runCatching {
                if (mediaPlayer?.isPlaying == true) {
                    mediaPlayer?.pause()
                    _state.value = current.copy(isPlaying = false)
                } else {
                    mediaPlayer?.start()
                    _state.value = current.copy(isPlaying = true)
                }
            }.onFailure {
                stop()
                onError("Unable to control playback.")
            }
            return
        }

        stop()
        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(context, Uri.parse(uriString))
                setOnPreparedListener { player ->
                    player.start()
                    _state.value = AudioPlaybackState(
                        activeUri = uriString,
                        title = title,
                        isPlaying = true
                    )
                }
                setOnCompletionListener {
                    _state.value = _state.value.copy(isPlaying = false)
                }
                setOnErrorListener { _, _, _ ->
                    stop()
                    onError("Audio format not supported for preview.")
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
            _state.value = AudioPlaybackState(activeUri = uriString, title = title, isPlaying = false)
        } catch (e: Exception) {
            stop()
            onError("Could not play audio: ${e.message ?: "unsupported file"}")
        }
    }

    fun stop() {
        runCatching {
            mediaPlayer?.stop()
        }
        runCatching {
            mediaPlayer?.release()
        }
        mediaPlayer = null
        _state.value = AudioPlaybackState()
    }
}
