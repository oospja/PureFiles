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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import com.purefiles.explorer.core.designsystem.ViewerHeader
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.rememberViewerControls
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
        // The surface is attached after prepare(), so request the paused frame explicitly.
        val current = mutable.value
        if (holder != null && current != null && !current.playing && current.position < current.duration) {
            seek(current.position)
        }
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
        val controls = rememberViewerControls(item.duration > 0 && item.message == null, item.name)
        Surface(Modifier.fillMaxSize().then(controls.input), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.Center) {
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
                    RecordArtwork(item)
                }
                if (controls.visible) {
                    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                        Surface(shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.background.copy(alpha = .92f)) {
                            Box(Modifier.padding(end = 8.dp)) { ViewerHeader(item.name, dismiss) }
                        }
                        Spacer(Modifier.weight(1f))
                        item.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error) }
                        if (item.duration > 0) Transport(item, playback, controls::interact)
                    }
                }
            }
        }
    }
}

@Composable
private fun RecordArtwork(item: PlaybackState) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val diameter = minOf(maxWidth * .78f, maxHeight * .42f, 340.dp)
        Box(Modifier.offset(y = -(maxHeight * .055f)).size(diameter), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(colors.surface)
                repeat(16) {
                    drawCircle(colors.onSurface.copy(alpha = if (it % 4 == 0) .13f else .055f),
                        r * (.97f - it * .03f), style = Stroke(1.dp.toPx()))
                }
                drawCircle(colors.primary.copy(alpha = .13f), r * .48f)
                drawArc(colors.primary, -90f, 360f * item.position / item.duration, false,
                    style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
            }
            Text(playbackTime(item.position), color = colors.primary,
                style = if (diameter > 210.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun Transport(item: PlaybackState, playback: Playback, interact: () -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val label = stringResource(R.string.media_position)
    val value = drag ?: item.position.toFloat()
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
            Slider(value, { drag = it; interact() }, Modifier.semantics { contentDescription = label },
                valueRange = 0f..item.duration.toFloat(),
                onValueChangeFinished = { drag?.let { playback.seek(it.toInt()) }; drag = null })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(playbackTime(value.toInt()), style = MaterialTheme.typography.labelLarge)
                Text(playbackTime(item.duration), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally)) {
                SeekButton(false) { playback.seek(item.position - 10000) }
                FilledIconButton({ interact(); playback.toggle() }, Modifier.size(64.dp)) {
                    if (item.playing) {
                        val color = LocalContentColor.current
                        val pause = stringResource(R.string.media_pause)
                        Canvas(Modifier.size(28.dp).semantics { contentDescription = pause }) {
                            for (x in listOf(.34f, .66f)) drawLine(color, Offset(size.width*x, size.height*.2f),
                                Offset(size.width*x, size.height*.8f), 5.dp.toPx(), StrokeCap.Round)
                        }
                    } else Icon(Icons.Default.PlayArrow, stringResource(R.string.media_play), Modifier.size(36.dp))
                }
                SeekButton(true) { playback.seek(item.position.coerceAtMost(Int.MAX_VALUE - 10000) + 10000) }
            }
        }
    }
}

@Composable
private fun SeekButton(forward: Boolean, seek: () -> Unit) {
    val label = stringResource(if (forward) R.string.seek_forward else R.string.seek_back)
    IconButton(seek, Modifier.semantics { contentDescription = label }) {
        Text(if (forward) "+10" else "−10", style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.clearAndSetSemantics {})
    }
}
