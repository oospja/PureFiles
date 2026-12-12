package com.purefiles.explorer.integration

import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.SavedTheme
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.storage.FolderStore
import com.purefiles.explorer.data.AccessRepository
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.Channel

data class PickerState(
    val path: List<FileRef> = emptyList(),
    val rows: List<FileEntry> = emptyList(),
    val selected: Set<FileEntry> = emptySet(),
    val busy: Boolean = true,
    val error: Boolean = false,
)

class PickerModel(app: Application) : AndroidViewModel(app) {
    private val store = FolderStore(app)
    private val access = AccessRepository(app)
    private val incoming = IncomingStore(app)
    private val mutable = MutableStateFlow(PickerState())
    val state = mutable.asStateFlow()
    val result = Channel<Intent>()
    private lateinit var filter: PickFilter
    private var hidden = false

    fun initialize(request: PickFilter) {
        if (::filter.isInitialized) return
        filter = request
        work {
            val mode = access.read()
            hidden = mode.showHidden
            if (mode.full || mode.tree != null) {
                load(listOf(store.root(if (mode.full) null else mode.tree)))
            } else mutable.value = PickerState(busy = false)
        }
    }

    private fun work(block: suspend () -> Unit) {
        mutable.update { it.copy(busy = true, error = false) }
        viewModelScope.launch(Dispatchers.IO) {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { mutable.update { it.copy(busy = false, error = true) } }
        }
    }

    private suspend fun load(path: List<FileRef>) {
        val rows = store.list(path.last()).filter {
            (hidden || !it.name.startsWith('.')) &&
                (it.directory || filter.matches(it.mime ?: "application/octet-stream"))
        }.sortedWith(compareByDescending<FileEntry> { it.directory }.thenBy { it.name.lowercase() })
        mutable.update { it.copy(path = path, rows = rows, busy = false) }
    }

    fun up() = work { load(mutable.value.path.dropLast(1)) }

    fun choose(file: FileEntry) {
        val current = mutable.value
        if (current.busy) return
        when {
            file.directory -> work { load(current.path + file.ref) }
            !filter.multiple -> submit(setOf(file))
            file in current.selected -> mutable.value = current.copy(selected = current.selected - file)
            current.selected.size < MAX_ATTACHMENTS -> mutable.value = current.copy(selected = current.selected + file)
            else -> mutable.value = current.copy(error = true)
        }
    }

    fun submit(files: Set<FileEntry>) = work {
        val items = files.map {
            val mime = it.mime ?: "application/octet-stream"
            require(!it.directory && filter.matches(mime))
            Attachment(store.open(it.ref), mime)
        }
        result.send(items.readIntent())
    }

    fun picked(intent: Intent) = work {
        val uris = intent.attachments()
        require(filter.multiple || uris.size == 1)
        val items = uris.map {
            val file = incoming.inspect(it, filter.type)
            require(filter.matches(file.mime))
            Attachment(file.uri, file.mime)
        }
        result.send(items.readIntent())
    }
}

class PickerActivity : ComponentActivity() {
    private val model by viewModels<PickerModel>()
    private val documents = registerForActivityResult(StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) it.data?.let(model::picked)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(RESULT_CANCELED)
        val filter = try { PickFilter.parse(intent) } catch (_: Exception) {
            finish()
            return
        }
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        model.initialize(filter)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(model) {
                setResult(RESULT_OK, model.result.receive())
                finish()
            }
            BackHandler(!state.busy && state.path.size > 1) { model.up() }
            SavedTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.safeDrawingPadding().padding(16.dp)) {
                        Text(stringResource(if (filter.multiple) R.string.pick_many else R.string.pick_one),
                            style = MaterialTheme.typography.titleLarge)
                        Row {
                            if (state.path.size > 1) TextButton(model::up, enabled = !state.busy) {
                                Text(stringResource(R.string.back))
                            }
                            TextButton({
                                val open = Intent(Intent.ACTION_OPEN_DOCUMENT).setType(filter.type)
                                    .addCategory(Intent.CATEGORY_OPENABLE)
                                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, filter.multiple)
                                if (filter.extra.isNotEmpty()) open.putExtra(Intent.EXTRA_MIME_TYPES, filter.extra.toTypedArray())
                                try { documents.launch(open) }
                                catch (_: android.content.ActivityNotFoundException) { finish() }
                            }, enabled = !state.busy && state.selected.isEmpty()) { Text(stringResource(R.string.locations)) }
                        }
                        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        if (state.error) Text(stringResource(R.string.bad_attachment))
                        if (!state.busy && state.rows.isEmpty()) Text(stringResource(R.string.no_results))
                        key(state.path) {
                            LazyColumn(Modifier.weight(1f)) {
                                items(state.rows) { entry ->
                                    TextButton({ model.choose(entry) }, Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                        enabled = !state.busy) {
                                        if (filter.multiple && !entry.directory) Checkbox(entry in state.selected, null)
                                        Text(entry.name, Modifier.weight(1f), color = MaterialTheme.colorScheme.onBackground)
                                        if (entry.directory) Text(stringResource(R.string.directory))
                                    }
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            TextButton({ finish() }) { Text(stringResource(R.string.cancel)) }
                            if (filter.multiple) Button({ model.submit(state.selected) },
                                enabled = !state.busy && state.selected.isNotEmpty()) {
                                Text(stringResource(R.string.select_entry) + " (${state.selected.size})")
                            }
                        }
                    }
                }
            }
        }
    }
}