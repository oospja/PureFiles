package com.purefiles.explorer.feature.browser

import android.os.Environment
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.io.File

data class ScanState(
    val root: File, val hashes: Boolean, val processed: Int = 0,
    val result: FolderReport? = null, val failed: Boolean = false
)

class FolderScanner(private val scope: CoroutineScope) {
    private val mutable = MutableStateFlow<ScanState?>(null)
    val state = mutable.asStateFlow()
    private var task: Job? = null

    fun start(root: File, hidden: Boolean, hashes: Boolean) {
        cancel()
        val initial = ScanState(root, hashes)
        mutable.value = initial
        task = scope.launch {
            try {
                val owner = coroutineContext.job
                val result = withContext(Dispatchers.IO) {
                    val local = LocalOperations(Environment.getExternalStorageDirectory(),
                        { Environment.isExternalStorageManager() })
                    FolderAnalysis(local).scan(root, hashes, hidden) { count ->
                        mutable.update { if (owner.isActive) initial.copy(processed = count) else it }
                    }
                }
                mutable.value = initial.copy(result = result)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (isActive) mutable.value = initial.copy(failed = true) }
        }
    }

    fun cancel() {
        task?.cancel()
        mutable.value = null
    }
}

@Composable
fun FolderReportDialog(model: BrowserModel, hidden: Boolean) {
    val scanner = model.scanner
    val current by scanner.state.collectAsStateWithLifecycle()
    val state = current ?: return
    val result = state.result
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = scanner::cancel,
        title = { Text(state.root.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.failed) Text(stringResource(R.string.browser_error))
                else if (result == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.scan_progress, state.processed))
                } else {
                    Text(Formatter.formatFileSize(context, result.bytes), style = MaterialTheme.typography.headlineMedium)
                    Text(stringResource(R.string.scan_stats, result.files, result.folders))
                    if (!hidden) Text(stringResource(R.string.scan_hidden))
                    if (result.skipped > 0) Text(stringResource(R.string.scan_skipped, result.skipped))
                    if (!state.hashes) TextButton({ scanner.start(state.root, hidden, true) }) {
                        Text(stringResource(R.string.scan_duplicates))
                    } else {
                        Text(stringResource(R.string.scan_found, result.duplicates.size))
                        LazyColumn(Modifier.weight(1f, fill = false)) {
                            result.duplicates.forEachIndexed { index, group ->
                                item {
                                    HorizontalDivider()
                                    Text(stringResource(R.string.scan_group, index + 1),
                                        style = MaterialTheme.typography.titleSmall)
                                }
                                itemsIndexed(group) { _, file ->
                                    Text(file.relativeTo(state.root).path)
                                    TextButton({
                                        scanner.cancel()
                                        model.transfers.prepare(Action.TRASH, listOf(FileRef.Local(file.path)))
                                    }) { Text(stringResource(R.string.to_trash)) }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(scanner::cancel) {
                Text(stringResource(if (result == null && !state.failed) R.string.cancel else R.string.close))
            }
        }
    )
}
