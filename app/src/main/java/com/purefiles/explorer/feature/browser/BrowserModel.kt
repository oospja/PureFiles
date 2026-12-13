package com.purefiles.explorer.feature.browser

import android.app.Application
import android.net.Uri
import com.purefiles.explorer.integration.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.storage.FolderStore
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import java.io.IOException
import com.purefiles.explorer.data.*
import android.provider.DocumentsContract
import java.io.File

enum class Order { NAME, SIZE, DATE, TYPE }
enum class Kind { ALL, FILES, FOLDERS }
data class Location(val ref: FileRef, val name: String)
data class BrowserState(
    val category: Category? = null,
    val path: List<Location> = emptyList(),
    val entryDepth: Int = 1,
    val items: List<FileEntry> = emptyList(),
    val selected: Set<FileRef> = emptySet(),
    val order: Order = Order.NAME,
    val descending: Boolean = false,
    val grid: Boolean = false,
    val search: String? = null,
    val folderOnly: Boolean = false,
    val kind: Kind = Kind.ALL,
    val loading: Boolean = false,
    val error: Failure? = null
)

internal fun BrowserState.beginSearch() =
    copy(search = "", folderOnly = false, kind = Kind.ALL)

internal val BrowserState.canLimitSearch get() = category == null && path.size > 1

internal val BrowserState.searchRoot get() =
    if (search != null && !(canLimitSearch && folderOnly)) path.firstOrNull() else path.lastOrNull()

internal fun BrowserState.endSearch() = copy(search = null, folderOnly = false, kind = Kind.ALL)

private data class NamedEntry(val entry: FileEntry, val key: String)

fun List<FileEntry>.ordered(order: Order, descending: Boolean = false): List<FileEntry> {
    if (size < 2) return toList()
    val primary = when (order) {
        Order.NAME -> {
            val names = compareBy<NamedEntry> { it.key }
            val comparator = compareByDescending<NamedEntry> { it.entry.directory }
                .then(if (descending) names.reversed() else names)
            val keyed = mapTo(ArrayList(size)) { NamedEntry(it, it.name.lowercase()) }
            keyed.sortWith(comparator)
            return keyed.map { it.entry }
        }
        Order.SIZE -> compareBy<FileEntry> { it.size }
        Order.DATE -> compareBy<FileEntry> { it.modified }
        Order.TYPE -> compareBy<FileEntry> { it.mime }
    }
    return sortedWith(compareByDescending<FileEntry> { it.directory }
        .then(if (descending) primary.reversed() else primary).thenBy { it.name.lowercase() })
}

class BrowserModel(app: Application) : AndroidViewModel(app) {
    private fun trashStore() = com.purefiles.explorer.core.operations.Trash(
        android.os.Environment.getExternalStorageDirectory(),
        requireNotNull(getApplication<Application>().getExternalFilesDir(null)).resolve("trash")
    ) { android.os.Environment.isExternalStorageManager() }

    private val journal = TransferJournal(app)
    val interrupted = journal.interrupted.catch { emit(false) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    fun acknowledgeInterruption() = viewModelScope.launch {
        try { journal.acknowledge() } catch (_: IOException) { failed() }
    }

    val trash = TrashController(viewModelScope, ::trashStore, journal) {
        refreshStorage()
        if (current.path.isNotEmpty()) reload()
    }
    val transfers = Transfers(viewModelScope, ::trashStore, journal) {
        refreshStorage()
        if (current.path.isNotEmpty()) reload()
    }
    private val libraryStore = Library(app)
    val library = libraryStore.state.stateIn(viewModelScope, SharingStarted.Eagerly, LibraryState())
    private val disk = MutableStateFlow<Storage?>(null)
    val storage = disk.asStateFlow()
    private var target: Bookmark? = null
    val preferredTree get() = target?.ref is FileRef.Content
    private var requestedCategory: Category? = null
    private var jump = false
    private var searching = false

    private fun save(block: suspend Library.() -> Unit) = viewModelScope.launch {
        try { libraryStore.block() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed() }
    }

    fun refreshStorage() = save {
        disk.value = this.storage()
    }
    private val transferMessage = MutableStateFlow<Int?>(null)
    val settingsMessage = transferMessage.asStateFlow()
    fun clearSettingsMessage() { transferMessage.value = null }

    fun transferSettings(uri: Uri, restore: Boolean, refresh: () -> Unit) {
        viewModelScope.launch {
            try {
                val saved = settings.transferSettings(uri, restore)
                if (restore) {
                    mutable.value = current.copy(grid = saved.grid, descending = saved.descending,
                        order = Order.valueOf(saved.order))
                    refresh()
                }
                transferMessage.value = com.purefiles.explorer.R.string.done
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { transferMessage.value = com.purefiles.explorer.R.string.settings_failure }
        }
    }

    fun style(value: Appearance) = save { this.style(value) }
    fun setGrid(value: Boolean) {
        mutable.value = current.copy(grid = value)
        save { this.grid(value) }
    }
    fun pin(item: Bookmark) = save { record(item, true) }
    fun clearHistory() = save { this.clearRecent() }
    fun navigate(item: Bookmark? = null, category: Category? = null, search: Boolean = false) {
        target = item
        requestedCategory = category
        searching = search
        jump = true
    }

    private val settings = AccessRepository(app)
    private var initialized = false
    private val store = FolderStore(app)
    val scanner = FolderScanner(viewModelScope)
    val playback = Playback(app, viewModelScope, store) { file ->
        save { record(Bookmark(file.ref, file.name, false, file.mime), false) }
    }
    private val mutable = MutableStateFlow(BrowserState())
    val state = mutable.asStateFlow()
    private val current get() = mutable.value
    private var hidden = false
    private var task: Job? = null
    private val launches = Channel<Outgoing>(Channel.RENDEZVOUS)
    val requests = launches.receiveAsFlow()

    fun start(tree: Uri?, name: String, showHidden: Boolean) {
        hidden = showHidden
        val root = Location(store.root(tree), name)
        val item = target
        val category = requestedCategory
        val query = searching
        val reset = jump
        target = null
        requestedCategory = null
        searching = false
        jump = false
        val next = if (!reset && current.path.firstOrNull() == root) current else BrowserState(
            path = listOf(root), grid = current.grid, order = current.order, descending = current.descending)
        fun display(base: BrowserState) {
            if (!reset) return load(base)
            val ref = item?.ref
            val path = when (ref) {
                is FileRef.Local -> {
                    val origin = root.ref as? FileRef.Local
                    if (origin == null || !ref.path.startsWith(origin.path + "/")) {
                        mutable.value = base.copy(error = Failure.ACCESS)
                        return
                    }
                    val folder = if (item.directory) File(ref.path) else File(ref.path).parentFile
                    listOf(root) + generateSequence(folder) { it.parentFile }
                        .takeWhile { it.path != origin.path }.toList().asReversed()
                        .map { Location(FileRef.Local(it.path), it.name) }
                }
                is FileRef.Content -> {
                    if (tree == null || ref.uri.authority != tree.authority ||
                        DocumentsContract.getTreeDocumentId(ref.uri) != DocumentsContract.getTreeDocumentId(tree)) {
                        mutable.value = base.copy(error = Failure.ACCESS)
                        return
                    }
                    if (item.directory && ref != root.ref) listOf(root, Location(ref, item.name)) else listOf(root)
                }
                null -> listOf(root)
            }
            val targetState = base.copy(path = path, entryDepth = path.size, category = category)
            val landing = if (query) targetState.beginSearch() else targetState.endSearch()
            if (item != null && !item.directory) {
                mutable.value = landing
                enter(FileEntry(item.ref, item.name, false, item.mime, null, null, emptySet()))
            } else load(landing)
        }
        if (initialized) return display(next)
        mutable.value = next.copy(loading = true)
        task = viewModelScope.launch {
            try {
                val (order, descending, grid) = settings.layout()
                initialized = true
                display(next.copy(order = Order.entries.find { it.name == order } ?: Order.NAME,
                    descending = descending, grid = grid))
            } catch (_: IOException) { failed(); stop() }
        }
    }

    fun create(name: String, directory: Boolean) {
        val folder = current.path.lastOrNull()?.ref as? FileRef.Local ?: return
        if (current.loading) return
        runTask(current) {
            store.create(folder, name, directory)
            withContext(Dispatchers.Main) { reload() }
        }
    }

    suspend fun thumbnail(item: FileEntry) = store.thumbnail(item)

    fun reload() = load(current)
    // Retain at most one visible folder during typing. Always verify matches on disk.
    private var searchSource: List<FileEntry>? = null

    fun search(query: String?) {
        val state = current
        if (state.search == null && !state.loading && state.error == null &&
            state.category == null && state.path.lastOrNull()?.ref is FileRef.Local &&
            state.items.size <= 15000) searchSource = state.items
        val next = when {
            query == null -> state.endSearch()
            state.search == null -> state.beginSearch().copy(search = query)
            else -> state.copy(search = query)
        }
        load(next, typing = query != null)
    }
    fun filter(kind: Kind) = load(current.copy(kind = kind))
    fun scope() = load(current.copy(folderOnly = !current.folderOnly))
    private fun saveLayout(state: BrowserState) {
        viewModelScope.launch {
            try { settings.layout(state.order.name, state.descending, state.grid) }
            catch (_: IOException) { failed() }
        }
    }
    fun sort(order: Order) {
        val next = current.copy(order = order, descending = order == current.order && !current.descending)
        val folder = next.path.lastOrNull()?.ref as? FileRef.Local
        if (folder == null || next.category != null || next.loading || next.error != null || next.items.isEmpty()) {
            load(next)
        } else {
            runTask(next) {
                store.checkFolder(folder)
                val sorted = next.items.ordered(next.order, next.descending)
                withContext(Dispatchers.Main) { mutable.value = current.copy(items = sorted) }
            }
        }
        saveLayout(current)
    }
    fun grid() {
        mutable.value = current.copy(grid = !current.grid)
        saveLayout(current)
    }
    fun select(ref: FileRef) {
        val set = current.selected
        mutable.value = current.copy(selected = if (ref in set) set - ref else set + ref)
    }
    fun all() { mutable.value = current.copy(selected = current.items.map { it.ref }.toSet()) }
    fun clear() { mutable.value = current.copy(selected = emptySet()) }
    fun up(index: Int) = load(current.copy(category = null, path = current.path.take(index + 1),
        entryDepth = if (index + 1 < current.entryDepth) 1 else current.entryDepth, search = null))

    fun fromFilesTab() {
        mutable.value = current.copy(entryDepth = 1)
    }

    fun back(leave: () -> Unit) {
        val state = current
        val transferring = transfers.state.value.request != null
        when {
            state.selected.isNotEmpty() -> clear()
            state.search != null -> search(null)
            state.category != null && transferring -> up(0)
            state.path.size > (if (transferring) 1 else state.entryDepth) -> up(state.path.lastIndex - 1)
            transferring -> transfers.cancel()
            else -> leave()
        }
    }
    fun stop() {
        scanner.cancel()
        task?.cancel()
        mutable.value = current.copy(loading = false, error = if (current.loading) Failure.UNAVAILABLE else current.error)
    }
    fun failed() { mutable.value = current.copy(error = Failure.UNAVAILABLE) }

    fun enter(item: FileEntry) {
        if (current.loading && current.search == null) return
        if (current.selected.isNotEmpty()) return select(item.ref)
        if (item.directory) {
            val state = current
            val root = state.path.first()
            val path = when {
                state.search == null -> state.path + Location(item.ref, item.name)
                item.ref is FileRef.Local && root.ref is FileRef.Local ->
                    listOf(root) + generateSequence(File(item.ref.path)) { it.parentFile }
                        .takeWhile { it.path != root.ref.path }.toList().asReversed()
                        .map { Location(FileRef.Local(it.path), it.name) }
                else -> listOf(root, Location(item.ref, item.name))
            }
            load(state.endSearch().copy(path = path, category = null,
                entryDepth = if (state.search == null) state.entryDepth else 1))
        } else {
            if (item.ref is FileRef.Local && com.purefiles.explorer.core.operations.canExtract(item.name)
                && transfers.state.value.request == null) {
                transfers.prepare(com.purefiles.explorer.core.operations.Action.EXTRACT, listOf(item.ref))
                if (current.items.isEmpty() && current.search == null) reload()
                return
            }
            val file = item.copy(mime = resolvedType(item.name, item.mime))
            if (file.mime in playableTypes) {
                playback.open(file)
                if (current.items.isEmpty()) reload()
            } else send(listOf(file), false, file.mime in previewTypes)
        }
    }

    fun send(items: List<FileEntry>, share: Boolean = true, internal: Boolean = false) {
        if (current.loading) return
        runTask(current) {
            require(items.size in 1..MAX_ATTACHMENTS && items.none { it.directory })
            val attachments = items.map { Attachment(store.open(it.ref), it.mime ?: "application/octet-stream") }
            launches.send(Outgoing(attachments, share, internal))
            if (!share) {
                val file = items.single()
                libraryStore.record(Bookmark(file.ref, file.name, false, file.mime), false)
                if (current.items.isEmpty()) withContext(Dispatchers.Main) { reload() }
            }
        }
    }

    private fun load(next: BrowserState, typing: Boolean = false) {
        if (!typing) searchSource = null
        val source = searchSource
        val input = next.copy(items = emptyList(), selected = emptySet())
        val folder = input.searchRoot ?: return
        val showHidden = hidden
        runTask(input) {
            val query = input.search?.trim()
            val local = input.path.lastOrNull()?.ref as? FileRef.Local
            if (query != null) {
                if (query.isEmpty()) return@runTask
                if (source != null && local != null) {
                    store.checkFolder(local)
                    val preview = source.filter { entry ->
                        ensureActive()
                        (input.kind == Kind.ALL || entry.directory == (input.kind == Kind.FOLDERS)) &&
                            entry.name.contains(query, true)
                    }.ordered(input.order, input.descending)
                    withContext(Dispatchers.Main) { mutable.value = current.copy(items = preview) }
                }
                if (typing) delay(250)
            }
            if (input.category != null && query == null) {
                val rows = store.category(input.category, showHidden)
                    .ordered(input.order, input.descending)
                withContext(Dispatchers.Main) { mutable.value = current.copy(items = rows) }
                return@runTask
            }
            val queue = ArrayDeque<FileRef>()
            queue.add(folder.ref)
            val visited = hashSetOf<FileRef>()
            val results = linkedMapOf<FileRef, FileEntry>()
            var partial = false
            var lastUpdate = System.nanoTime()
            var reported = 0
            while (queue.isNotEmpty()) {
                ensureActive()
                val parent = queue.removeFirst()
                if (!visited.add(parent)) continue
                val children = try {
                    if (query != null && parent is FileRef.Local) store.matching(parent, query, includeDirectories = true)
                    else store.list(parent)
                }
                catch (e: Exception) {
                    if (e is CancellationException || parent == folder.ref) throw e
                    partial = true
                    continue
                }
                for (entry in children) {
                    ensureActive()
                    if (!showHidden && entry.name.startsWith('.')) continue
                    if (query != null) {
                        if (entry.directory) queue.add(entry.ref)
                        if (!entry.name.contains(query, true)) continue
                        if (input.kind == Kind.FILES && entry.directory ||
                            input.kind == Kind.FOLDERS && !entry.directory) continue
                    }
                    results[entry.ref] = entry
                    if (query != null && results.size > reported &&
                        System.nanoTime() - lastUpdate > 400_000_000L) {
                        val preview = results.values.toList()
                        withContext(Dispatchers.Main) { mutable.value = current.copy(items = preview) }
                        lastUpdate = System.nanoTime()
                        reported = results.size
                    }
                }
            }
            val sorted = results.values.toList().ordered(input.order, input.descending)
            withContext(Dispatchers.Main) {
                mutable.value = current.copy(items = sorted, error = if (partial) Failure.ACCESS else null)
            }
        }
    }

    private fun runTask(input: BrowserState, work: suspend CoroutineScope.() -> Unit) {
        task?.cancel()
        mutable.value = input.copy(loading = true, error = null)
        task = viewModelScope.launch {
            try { withContext(Dispatchers.IO, work) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                val failure = when (e) {
                    is SecurityException -> Failure.ACCESS
                    is java.nio.file.FileAlreadyExistsException -> Failure.EXISTS
                    is IOException -> Failure.IO
                    else -> Failure.UNAVAILABLE
                }
                mutable.value = current.copy(error = failure,
                    items = if (input.search != null || failure == Failure.ACCESS) emptyList() else current.items)
            } finally {
                if (isActive) mutable.value = current.copy(loading = false)
            }
        }
    }
}