package com.purefiles.explorer.integration

import android.app.Application
import com.purefiles.explorer.feature.browser.Playback
import com.purefiles.explorer.feature.browser.PlaybackDialog
import com.purefiles.explorer.core.model.FileEntry
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.core.storage.FolderStore
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.SavedTheme
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class IncomingState(
    val files: List<Incoming> = emptyList(),
    val preview: Preview? = null,
    val destination: Destination? = null,
    val busy: Boolean = true,
    val message: Int? = null,
    val saved: List<String> = emptyList(),
    val bytes: Long = 0,
)

class IncomingModel(application: Application) : AndroidViewModel(application) {
    private val store = IncomingStore(application)
    val player by lazy { Playback(getApplication(), viewModelScope, FolderStore(getApplication())) {} }
    private val mutable = MutableStateFlow(IncomingState())
    val state = mutable.asStateFlow()
    private var task: Job? = null

    fun initialize(intent: Intent, view: Boolean, local: Boolean) {
        if (task != null) return
        work {
            val type = mimeType(intent.type)
            val uris = if (view) {
                require(intent.action == Intent.ACTION_VIEW && (type in previewTypes || type in mediaViewTypes))
                listOf(requireNotNull(intent.data))
            } else {
                require(intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE)
                intent.attachments()
            }
            val files = uris.map {
                if (local && it.scheme == "content" && it.authority == getApplication<Application>().packageName + ".open")
                    Incoming(it, type, requireNotNull(it.lastPathSegment), null)
                else store.inspect(it, type)
            }
            val preview = if (view && files.single().mime !in mediaViewTypes) store.preview(files.single()) else null
            mutable.value = IncomingState(files, preview, busy = false)
        }
    }

    fun page(index: Int) {
        val state = mutable.value
        if (state.busy || index !in 0 until (state.preview?.pages ?: 0)) return
        work {
            val next = store.preview(state.files.single(), index)
            mutable.update { it.copy(preview = next, busy = false) }
        }
    }

    fun folder(uri: Uri) = work {
        val dest = store.destination(uri)
        mutable.update { it.copy(destination = dest, busy = false) }
    }

    fun save() {
        val current = mutable.value
        val folder = current.destination ?: return
        if (current.busy || current.message != null) return
        work {
            for (file in current.files) {
                val name = store.save(file, folder) { bytes -> mutable.update { it.copy(bytes = bytes) } }
                mutable.update { it.copy(saved = it.saved + name, bytes = 0) }
            }
            finish(R.string.done)
        }
    }

    fun cancel() { task?.cancel() }
    fun finish(message: Int) { mutable.update { it.copy(message = message, busy = false) } }

    private fun work(block: suspend () -> Unit) {
        mutable.update { it.copy(busy = true) }
        task = viewModelScope.launch(Dispatchers.IO) {
            try { block() }
            catch (e: CancellationException) {
                finish(R.string.cancelled)
                throw e
            } catch (_: TextLimit) { finish(R.string.text_limit) }
            catch (_: IncompleteWrite) { finish(R.string.partial_import) }
            catch (_: Exception) { finish(R.string.bad_attachment) }
        }
    }
}

class LocalViewerActivity : IncomingActivity(true)
class ViewerActivity : IncomingActivity(true)
class ImportActivity : IncomingActivity(false)

abstract class IncomingActivity(private val view: Boolean) : ComponentActivity() {
    private val model by viewModels<IncomingModel>()
    private val folder = registerForActivityResult(OpenDocumentTree()) { it?.let(model::folder) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(androidx.activity.SystemBarStyle.dark(0), androidx.activity.SystemBarStyle.dark(0))
        model.initialize(intent, view, this is LocalViewerActivity)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val close = { if (state.busy) model.cancel() else finish() }
            BackHandler { close() }
            SavedTheme {
                val media = state.files.singleOrNull()
                if (view && media != null && media.mime in mediaViewTypes) {
                    LaunchedEffect(media) {
                        model.player.open(FileEntry(FileRef.Content(media.uri), media.name, false,
                            media.mime, media.size, null, emptySet()))
                    }
                    PlaybackDialog(model.player) { finish() }
                    return@SavedTheme
                }
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(if (view) state.files.firstOrNull()?.name ?: stringResource(R.string.app_name)
                            else stringResource(R.string.import_title), maxLines = 2,
                            style = MaterialTheme.typography.titleLarge)
                        when {
                            state.message != null -> {
                                Text(stringResource(if (view && state.message == R.string.bad_attachment) R.string.preview_error else state.message!!))
                                LazyColumn(Modifier.weight(1f)) { items(state.saved) { Text(it) } }
                            }
                            state.busy -> {
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                                state.files.getOrNull(state.saved.size)?.let { file ->
                                    Text(file.name)
                                    Text(stringResource(R.string.import_progress, state.saved.size,
                                        state.files.size, state.bytes))
                                }
                            }
                            view -> {
                                val preview = state.preview
                                preview?.bitmap?.let { bitmap ->
                                    var zoom by remember(bitmap) { mutableFloatStateOf(1f) }
                                    var pan by remember(bitmap) { mutableStateOf(Offset.Zero) }
                                    Box(Modifier.weight(1f).fillMaxWidth().clipToBounds()
                                        .pointerInput(bitmap) {
                                            detectTransformGestures { _, delta, factor, _ ->
                                                zoom = (zoom * factor).coerceIn(1f, 6f)
                                                val x = size.width * (zoom - 1) / 2
                                                val y = size.height * (zoom - 1) / 2
                                                pan = Offset((pan.x + delta.x).coerceIn(-x, x),
                                                    (pan.y + delta.y).coerceIn(-y, y))
                                            }
                                        }) {
                                        Image(bitmap.asImageBitmap(), state.files.first().name,
                                            Modifier.fillMaxSize().graphicsLayer {
                                                scaleX = zoom
                                                scaleY = zoom
                                                translationX = pan.x
                                                translationY = pan.y
                                            })
                                    }
                                    if (preview.pages > 0) Row(Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                        TextButton({ model.page(preview.page - 1) }, enabled = preview.page > 0) {
                                            Text(stringResource(R.string.prev_page))
                                        }
                                        Text("${preview.page + 1} / ${preview.pages}")
                                        TextButton({ model.page(preview.page + 1) }, enabled = preview.page + 1 < preview.pages) {
                                            Text(stringResource(R.string.next_page))
                                        }
                                    }
                                }
                                preview?.entries?.let { names ->
                                    if (names.isEmpty()) Text(stringResource(R.string.zip_empty))
                                    LazyColumn(Modifier.weight(1f)) {
                                        items(names) { Text(it, Modifier.padding(vertical = 6.dp)) }
                                    }
                                }
                                state.preview?.text?.let {
                                    Text(it.ifEmpty { stringResource(R.string.empty_text) },
                                        Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                        fontFamily = FontFamily.Monospace)
                                }
                            }
                            else -> {
                                LazyColumn(Modifier.weight(1f)) {
                                    items(state.files) { file ->
                                        Text(file.name, Modifier.padding(vertical = 6.dp))
                                        file.size?.let { Text(android.text.format.Formatter.formatFileSize(this@IncomingActivity, it)) }
                                    }
                                }
                                Text(stringResource(R.string.import_policy))
                                OutlinedButton({
                                    try { folder.launch(null) }
                                    catch (_: android.content.ActivityNotFoundException) { model.finish(R.string.access_error) }
                                }) { Text(state.destination?.name ?: stringResource(R.string.folder)) }
                                Button(model::save, enabled = state.destination != null) { Text(stringResource(R.string.save_files)) }
                            }
                        }
                        TextButton(close) {
                            Text(stringResource(if (state.busy || !view && state.message == null) R.string.cancel else R.string.close))
                        }
                    }
                }
            }
        }
    }
}