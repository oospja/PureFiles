package com.purefiles.explorer.feature.browser

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.operations.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.text.DateFormat
import java.util.Date

data class BinState(val items: List<Trashed> = emptyList(), val busy: Boolean = false, val failed: Boolean = false, val cancelled: Boolean = false)

class TrashController internal constructor(
    private val scope: CoroutineScope,
    private val store: () -> Trash,
    private val journal: com.purefiles.explorer.data.TransferJournal,
    private val refresh: () -> Unit,
) {
    private val mutable = MutableStateFlow(BinState())
    val state = mutable.asStateFlow()
    private var job: Job? = null

    fun cancel() { job?.cancel() }

    fun run(entries: List<Trashed> = emptyList(), purge: Boolean = false) {
        if (mutable.value.busy) return
        mutable.value = BinState(busy = true)
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) {
                    val bin = store()
                    if (entries.isNotEmpty()) journal.track {
                        entries.forEach { bin.finish(it, purge) }
                    }
                    bin.list()
                }
                mutable.value = BinState(result)
            } catch (e: CancellationException) {
                mutable.value = BinState(failed = true, cancelled = true)
                throw e
            } catch (_: Exception) {
                mutable.value = BinState(failed = true)
            } finally {
                if (entries.isNotEmpty()) refresh()
            }
        }
    }
}

@Composable
fun TrashPanel(controller: TrashController, close: () -> Unit) {
    val state by controller.state.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<List<Trashed>?>(null) }
    LaunchedEffect(controller) { controller.run() }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(close) { Text(stringResource(R.string.back)) }
            Text(stringResource(R.string.trash), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(R.string.trash_warning))
            when {
                state.busy -> {
                    LinearProgressIndicator()
                    TextButton(controller::cancel) { Text(stringResource(R.string.cancel)) }
                }
                state.failed -> {
                    Text(stringResource(if (state.cancelled) R.string.trash_cancelled else R.string.trash_error))
                    TextButton({ controller.run() }) { Text(stringResource(R.string.retry)) }
                }
                state.items.isEmpty() -> Text(stringResource(R.string.trash_empty))
                else -> TextButton({ confirm = state.items }) { Text(stringResource(R.string.trash_clear)) }
            }
        }
        items(state.items, key = { it.id.toString() }) { entry ->
            HorizontalDivider()
            Text(entry.original.path)
            Text(DateFormat.getDateTimeInstance().format(Date(entry.time)) +
                (entry.bytes?.let { " · " + Formatter.formatShortFileSize(LocalContext.current, it) } ?: ""),
                style = MaterialTheme.typography.bodySmall)
            FlowRow {
                TextButton({ controller.run(listOf(entry)) }) { Text(stringResource(R.string.restore)) }
                TextButton({ confirm = listOf(entry) }) { Text(stringResource(R.string.delete_forever),
                    color = MaterialTheme.colorScheme.error) }
            }
        }
    }
    confirm?.let { entries ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(entries.singleOrNull()?.original?.name ?: stringResource(R.string.trash_clear)) },
            text = { Text(stringResource(R.string.delete_warning)) },
            confirmButton = { TextButton({ confirm = null; controller.run(entries, true) }) {
                Text(stringResource(R.string.delete_forever), color = MaterialTheme.colorScheme.error)
            } },
            dismissButton = { TextButton({ confirm = null }) { Text(stringResource(R.string.cancel)) } })
    }
}
