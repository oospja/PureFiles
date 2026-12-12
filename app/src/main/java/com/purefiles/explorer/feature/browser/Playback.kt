package com.purefiles.explorer.feature.browser

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.model.FileEntry
import com.purefiles.explorer.core.storage.FolderStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.util.Locale

internal val playableTypes = setOf(
    "audio/mpeg", "audio/mp4", "audio/aac", "audio/ogg", "audio/opus", "audio/flac",
    "audio/wav", "audio/x-wav", "audio/x-m4a", "video/mp4", "video/webm", "video/x-matroska"
)

data class PlaybackState(
    val name: String, val video: Boolean, val duration: Int = 0, val position: Int = 0,
    val playing: Boolean = false, val aspect: Float = 16f / 9f, val message: Int? = null
)

class Playback(
    private val app: Application, private val scope: CoroutineScope,
    private val store: FolderStore, private val onReady: (FileEntry) -> Unit
) {
    private val mutable = MutableStateFlow<PlaybackState?>(null)
    val state = mutable.asStateFlow()
    private var player: MediaPlayer? = null
    private var job: Job? = null
    private var display: SurfaceHolder? = null
    private val audio by lazy { app.getSystemService(AudioManager::class.java) }
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setOnAudioFocusChangeListener { if (it < 0) pause() }.build()

    fun open(file: FileEntry) {
        close()
        mutable.value = PlaybackState(file.name, file.mime?.startsWith("video/") == true)
        job = scope.launch {
            val engine = MediaPlayer()
            try {
                engine.setAudioAttributes(attributes)
                withContext(Dispatchers.IO) {
                    store.readMedia(file.ref) { fd, offset, length ->
                        if (length >= 0) engine.setDataSource(fd, offset, length)
                        else engine.setDataSource(fd)
                    }
                    engine.prepare()
                }
                ensureActive()
                val duration = engine.duration
                require(duration > 0)
                val video = engine.videoWidth > 0 && engine.videoHeight > 0
                val initial = requireNotNull(mutable.value)
                require(video || engine.trackInfo.any { it.trackType == MediaPlayer.TrackInfo.MEDIA_TRACK_TYPE_AUDIO })
                engine.setOnErrorListener { _, _, _ ->
                    if (player === engine) fail()
                    true
                }
                engine.setOnCompletionListener {
                    if (player === engine) {
                        mutable.update { it?.copy(playing = false, position = duration) }
                        audio.abandonAudioFocusRequest(focus)
                    }
                }
                engine.setDisplay(display)
                player = engine
                mutable.value = initial.copy(duration = duration, video = video,
                    aspect = if (video) engine.videoWidth.toFloat() / engine.videoHeight else initial.aspect)
                onReady(file)
                while (isActive) {
                    if (mutable.value?.playing == true) {
                        val position = engine.currentPosition.coerceIn(0, duration)
                        mutable.update { it?.copy(position = position) }
                    }
                    delay(300)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (isActive) fail()
            } finally {
                if (player === engine) {
                    player = null
                    audio.abandonAudioFocusRequest(focus)
                }
                withContext(NonCancellable + Dispatchers.IO) { engine.release() }
            }
        }
    }

    private fun fail() {
        mutable.update { it?.copy(playing = false, duration = 0, message = R.string.media_error) }
        job?.cancel()
    }

    fun surface(holder: SurfaceHolder?) {
        display = holder
        player?.setDisplay(holder)
    }

    fun toggle() {
        val engine = player ?: return
        val current = mutable.value ?: return
        if (current.playing) return pause()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            mutable.value = current.copy(message = R.string.media_focus)
            return
        }
        try {
            if (current.position == current.duration) seek(0)
            engine.start()
            mutable.update { it?.copy(playing = true, message = null) }
        } catch (_: IllegalStateException) { fail() }
    }

    fun pause() {
        if (mutable.value?.playing != true) return
        try {
            player?.pause()
            mutable.update { it?.copy(playing = false) }
            audio.abandonAudioFocusRequest(focus)
        } catch (_: IllegalStateException) { fail() }
    }

    fun seek(position: Int) {
        val current = mutable.value ?: return
        val target = position.coerceIn(0, current.duration)
        try {
            player?.seekTo(target.toLong(), MediaPlayer.SEEK_CLOSEST)
            mutable.value = current.copy(position = target)
        } catch (_: IllegalStateException) { fail() }
    }

    fun close() {
        pause()
        player = null
        job?.cancel()
        job = null
        mutable.value = null
        display = null
    }
}

internal fun playbackTime(ms: Int): String =
    String.format(Locale.ROOT, "%d:%02d", ms / 60000, ms / 1000 % 60)

@Composable
fun PlaybackDialog(playback: Playback, dismiss: () -> Unit = playback::close) {
    val state by playback.state.collectAsStateWithLifecycle()
    val item = state ?: return
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { playback.pause() }
    DisposableEffect(playback) { onDispose { playback.close() } }
    Dialog(dismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(dismiss) { Text(stringResource(R.string.close)) }
                }
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    if (item.duration == 0 && item.message == null) CircularProgressIndicator()
                    if (item.video && item.duration > 0) {
                        AndroidView(factory = { context ->
                            SurfaceView(context).apply {
                                holder.addCallback(object : SurfaceHolder.Callback {
                                    override fun surfaceCreated(holder: SurfaceHolder) = playback.surface(holder)
                                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = Unit
                                    override fun surfaceDestroyed(holder: SurfaceHolder) = playback.surface(null)
                                })
                            }
                        }, modifier = Modifier.aspectRatio(item.aspect))
                    } else if (item.duration > 0) {
                        Text(playbackTime(item.position), style = MaterialTheme.typography.displayMedium)
                    }
                }
                item.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                if (item.duration > 0) {
                    var drag by remember { mutableStateOf<Float?>(null) }
                    val label = stringResource(R.string.media_position)
                    val value = drag ?: item.position.toFloat()
                    Slider(value, { drag = it }, Modifier.semantics { contentDescription = label },
                        valueRange = 0f..item.duration.toFloat(),
                        onValueChangeFinished = { drag?.let { playback.seek(it.toInt()) }; drag = null })
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(playbackTime(value.toInt()))
                        Button(playback::toggle) {
                            Text(stringResource(if (item.playing) R.string.media_pause else R.string.media_play))
                        }
                        Text(playbackTime(item.duration))
                    }
                }
            }
        }
    }
}
