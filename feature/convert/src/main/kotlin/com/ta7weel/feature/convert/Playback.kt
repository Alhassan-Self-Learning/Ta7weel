package com.ta7weel.feature.convert

import android.content.Context
import android.net.Uri
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.SeekParameters
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Plays the chosen file, so that the user can find where to cut it. */
@Stable
internal interface Playback {
    val positionMs: Long
    val isPlaying: Boolean

    /** The phone cannot play this file. Cutting it can still work. */
    val failed: Boolean

    /** Starts at the current position, and stops at [untilMs]. */
    fun play(untilMs: Long)

    fun pause()

    /** Shows the picture at this moment. */
    fun seek(positionMs: Long)

    /** The moving picture. Nothing for a sound. */
    @Composable
    fun Picture(modifier: Modifier)
}

/** The player exists only while the screen is visible, because phones have few decoders to share. */
@Composable
internal fun rememberPlayback(uri: Uri): Playback {
    val context = LocalContext.current
    val playback = remember(uri) { FilePlayback(context.applicationContext, uri) }
    LifecycleStartEffect(playback) {
        playback.open()
        onStopOrDispose { playback.close() }
    }
    LaunchedEffect(playback.isPlaying) {
        while (isActive && playback.isPlaying) {
            playback.update()
            delay(TICK_MS)
        }
    }
    return playback
}

private const val TICK_MS = 50L

@OptIn(UnstableApi::class)
private class FilePlayback(private val context: Context, private val uri: Uri) :
    Playback,
    Player.Listener {
    override var positionMs by mutableLongStateOf(0L)
        private set
    override var isPlaying by mutableStateOf(false)
        private set
    override var failed by mutableStateOf(false)
        private set

    private var player by mutableStateOf<ExoPlayer?>(null)
    private var untilMs = Long.MAX_VALUE

    fun open() {
        player = ExoPlayer.Builder(context)
            .setSeekParameters(SeekParameters.EXACT)
            // Stops the music of another app, and stops itself when the headphones are pulled out.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
            .build()
            .apply {
                addListener(this@FilePlayback)
                setMediaItem(MediaItem.fromUri(uri), positionMs)
                prepare()
            }
    }

    fun close() {
        player?.release()
        player = null
        isPlaying = false
    }

    fun update() {
        val player = player ?: return
        positionMs = player.currentPosition
        if (positionMs >= untilMs) player.pause()
    }

    override fun play(untilMs: Long) {
        this.untilMs = untilMs
        player?.play()
    }

    override fun pause() {
        player?.pause()
    }

    override fun seek(positionMs: Long) {
        this.positionMs = positionMs
        player?.seekTo(positionMs)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        this.isPlaying = isPlaying
        if (!isPlaying) player?.let { positionMs = it.currentPosition }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        // Otherwise it would count as playing, and start again with the next move of a handle.
        if (playbackState == Player.STATE_ENDED) player?.pause()
    }

    override fun onPlayerError(error: PlaybackException) {
        failed = true
    }

    @Composable
    override fun Picture(modifier: Modifier) {
        val player = player
        AndroidView(
            factory = ::TextureView,
            modifier = modifier.fillMaxSize(),
            update = { player?.setVideoTextureView(it) },
            onRelease = { player?.clearVideoTextureView(it) }
        )
    }
}
