package com.purefiles.explorer.feature.browser

import android.os.Environment
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

data class Request(val action: Action, val sources: List<File>, val directories: Set<File> = emptySet())
data class Decision(val conflict: Conflict, val repeat: Boolean)
data class TransferState(
    val request: Request? = null,
    val archivePath: String = "",
    val choosing: Boolean = false,
    val entries: List<String>? = null,
    val selected: Set<String>? = null,
    val running: Boolean = false,
    val collision: Collision? = null,
    val progress: Progress? = null,
    val completed: Int = 0,
    val skipped: Int = 0,
    val failure: Failure? = null,
    val cancelled: Boolean = false,
    val finished: Boolean = false,
)

class Transfers internal constructor(
    private val scope: CoroutineScope,
    private val trash: () -> Trash,
    private val journal: com.purefiles.explorer.data.TransferJournal,
    private val refresh: () -> Unit,
) {
    private val mutable = MutableStateFlow(TransferState())
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var answer: CompletableDeferred<Decision>? = null

    fun prepare(action: Action, sources: Collection<FileRef>, directories: Set<FileRef> = emptySet()) {
        if (sources.isEmpty() || mutable.value.running || sources.any { it !is FileRef.Local }) return
        val files = sources.map { File((it as FileRef.Local).path) }
        job?.cancel()
        val request = Request(action, files, directories.map { File((it as FileRef.Local).path) }.toSet())
        val choose = action == Action.EXTRACT && files.single().extension.lowercase() in setOf("zip", "jar")
        mutable.value = TransferState(request = request, choosing = choose)
        if (choose) job = scope.launch {
            try {
                val names = withContext(Dispatchers.IO) {
                    val engine = LocalOperations(Environment.getExternalStorageDirectory(),
                        allowed = { Environment.isExternalStorageManager() })
                    require(engine.attributes(files.single()).isRegularFile)
                    zipContents(files.single())
                }
                mutable.update { it.copy(entries = names, selected = emptySet()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(choosing = false, finished = true,
                    failure = if (e is SecurityException) Failure.ACCESS else Failure.IO) }
            }
        }
    }

    fun browseArchive(path: String) {
        mutable.update { it.copy(archivePath = path) }
    }

    fun chooseEntries(choose: Boolean) {
        if (!choose && mutable.value.selected.isNullOrEmpty()) return
        mutable.update { it.copy(choosing = choose) }
    }

    fun selectEntries(names: Set<String>) {
        mutable.update { it.copy(selected = names) }
    }

    fun cancel() {
        job?.cancel()
        if (!mutable.value.running) mutable.value = TransferState()
    }

    fun decide(policy: Conflict, repeat: Boolean) {
        answer?.complete(Decision(policy, repeat))
    }

    fun execute(destination: FileRef.Local?, name: String? = null) {
        val request = mutable.value.request ?: return
        if (mutable.value.running || mutable.value.finished) return
        val selected = mutable.value.selected
        if (mutable.value.choosing || selected?.isEmpty() == true) return
        mutable.value = TransferState(request, running = true)
        job = scope.launch {
            var policy: Decision? = null
            try {
                journal.track { withContext(Dispatchers.IO) {
                    val engine = LocalOperations(Environment.getExternalStorageDirectory(),
                        allowed = { Environment.isExternalStorageManager() })
                    if (request.action == Action.PACK || request.action == Action.EXTRACT) {
                        val target = Archives(engine).run(request.sources, File(requireNotNull(destination).path),
                            request.action == Action.EXTRACT, selected) { item -> mutable.update { it.copy(progress = item) } }
                        mutable.update { it.copy(completed = request.sources.size, progress = Progress(target.name, 0, 0)) }
                        return@withContext
                    }
                    val paths = request.sources.toSet()
                    val names = if (request.action == Action.RENAME && request.sources.size > 1) {
                        require(validName(requireNotNull(name)))
                        request.sources.mapIndexed { index, source ->
                            ensureActive()
                            val directory = engine.attributes(source).isDirectory
                            if (directory != (source in request.directories)) throw ChangedSource()
                            numberedName(name, index, source.name, directory).also { require(validName(it)) }
                        }
                    } else null
                    for ((index, source) in request.sources.withIndex()) {
                        ensureActive()
                        if (generateSequence(source.parentFile) { it.parentFile }.any { it in paths }) {
                            mutable.update { it.copy(skipped = it.skipped + 1) }
                            continue
                        }
                        mutable.update { it.copy(progress = Progress(source.name, 0, 0)) }
                        val done = if (request.action == Action.TRASH) {
                            trash().put(source) { item -> mutable.update { it.copy(progress = item) } }
                            true
                        } else engine.perform(request.action, source, destination?.let { File(it.path) }, names?.get(index) ?: name,
                            resolve = { collision ->
                                val previous = policy
                                if (previous != null && (previous.conflict != Conflict.REPLACE || collision.replaceable)) {
                                    previous.conflict
                                } else {
                                    val decision = withContext(Dispatchers.Main) {
                                        val pending = CompletableDeferred<Decision>()
                                        answer = pending
                                        mutable.update { it.copy(collision = collision) }
                                        pending.await()
                                    }
                                    mutable.update { it.copy(collision = null) }
                                    if (decision.repeat) policy = decision
                                    decision.conflict
                                }
                            },
                            report = { item -> mutable.update { it.copy(progress = item) } },
                            batchSources = paths)
                        mutable.update {
                            if (done) it.copy(completed = it.completed + 1)
                            else it.copy(skipped = it.skipped + 1)
                        }
                    }
                } }
            } catch (e: CancellationException) {
                mutable.update { it.copy(cancelled = true) }
                throw e
            } catch (e: Exception) {
                val failure = when (e) {
                    is SecurityException, is java.nio.file.AccessDeniedException -> Failure.ACCESS
                    is NoSpace -> Failure.NO_SPACE
                    is InvalidDestination, is IllegalArgumentException -> Failure.INVALID
                    is ChangedSource -> Failure.CHANGED
                    is java.nio.file.FileAlreadyExistsException -> Failure.EXISTS
                    else -> Failure.IO
                }
                mutable.update { it.copy(failure = failure) }
            } finally {
                answer = null
                mutable.update { it.copy(running = false, finished = true, collision = null) }
                refresh()
            }
        }
    }
}