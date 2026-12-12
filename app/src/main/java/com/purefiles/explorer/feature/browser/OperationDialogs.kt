package com.purefiles.explorer.feature.browser

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.operations.*

@Composable
fun OperationMenu(count: Int, extractable: Boolean, choose: (Action) -> Unit) {
    DropdownMenuItem({ Text(stringResource(R.string.copy)) }, { choose(Action.COPY) })
    DropdownMenuItem({ Text(stringResource(R.string.move)) }, { choose(Action.MOVE) })
    if (count == 1) DropdownMenuItem({ Text(stringResource(R.string.rename)) }, { choose(Action.RENAME) })
    DropdownMenuItem({ Text(stringResource(R.string.pack_zip)) }, { choose(Action.PACK) })
    if (extractable) DropdownMenuItem({ Text(stringResource(R.string.extract_archive)) }, { choose(Action.EXTRACT) })
    HorizontalDivider()
    DropdownMenuItem({ Text(stringResource(R.string.to_trash)) }, { choose(Action.TRASH) })
    DropdownMenuItem({ Text(stringResource(R.string.delete_forever), color = MaterialTheme.colorScheme.error) },
        { choose(Action.DELETE) })
}

@Composable
fun OperationPanel(ops: Transfers, state: TransferState, browser: BrowserState) {
    val request = state.request ?: return
    val folder = browser.path.lastOrNull()?.ref as? FileRef.Local
    val action = request.action
    val collision = state.collision
    val title = when (action) {
        Action.PACK -> R.string.pack_zip
        Action.EXTRACT -> R.string.extract_archive
        Action.TRASH -> R.string.to_trash
        Action.COPY -> R.string.copy
        Action.MOVE -> R.string.move
        Action.DELETE -> R.string.delete
        Action.RENAME -> R.string.rename
    }
    val confirm = when (action) {
        Action.PACK -> R.string.pack_zip
        Action.EXTRACT -> R.string.extract_archive
        Action.TRASH -> R.string.to_trash
        Action.COPY -> R.string.copy_here
        Action.MOVE -> R.string.move_here
        Action.DELETE -> R.string.delete_forever
        Action.RENAME -> R.string.rename
    }
    val summary = stringResource(R.string.source_count, request.sources.first().path, request.sources.size)
    var rename by rememberSaveable(request) { mutableStateOf(request.sources.first().name) }
    var confirming by remember(request) { mutableStateOf(false) }
    val archive = action == Action.PACK || action == Action.EXTRACT
    val transferring = archive || action == Action.COPY || action == Action.MOVE
    if (transferring && !state.running && !state.finished && !confirming) {
        Text(summary, maxLines = 2, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            Button({ confirming = true }, enabled = folder != null && !browser.loading &&
                browser.error == null && browser.search == null && browser.category == null) { Text(stringResource(confirm)) }
            TextButton(ops::cancel) { Text(stringResource(R.string.cancel)) }
        }
        return
    }
    AlertDialog(
        onDismissRequest = { if (!state.running) ops.cancel() },
        title = { Text(stringResource(if (collision != null) R.string.exists else title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    state.finished -> {
                        val result = when (state.failure) {
                            Failure.ACCESS -> R.string.access_error
                            Failure.NO_SPACE -> R.string.no_space
                            Failure.INVALID -> R.string.invalid_destination
                            Failure.CHANGED -> R.string.changed
                            Failure.EXISTS -> R.string.exists
                            null -> if (state.cancelled) R.string.cancelled else R.string.done
                            else -> R.string.io_error
                        }
                        Text(stringResource(if (archive && (state.failure == Failure.INVALID ||
                            state.failure == Failure.IO)) R.string.archive_error else result))
                        if (archive && state.completed > 0) Text(state.progress?.name.orEmpty())
                        if (state.failure != null) {
                            Text(state.progress?.name.orEmpty())
                            if (action == Action.TRASH) Text(stringResource(R.string.trash_failed))
                        }
                        Text(stringResource(R.string.summary, state.completed, state.skipped, request.sources.size))
                    }
                    collision != null -> {
                        var repeat by remember(collision) { mutableStateOf(false) }
                        var replace by remember(collision) { mutableStateOf(false) }
                        Text(collision.name)
                        if (request.sources.size > 1) Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .toggleable(repeat, role = Role.Checkbox, onValueChange = { repeat = it })) {
                            Checkbox(repeat, null)
                            Text(stringResource(R.string.repeat_choice))
                        }
                        TextButton({ ops.decide(Conflict.SKIP, repeat) }) { Text(stringResource(R.string.skip)) }
                        TextButton({ ops.decide(Conflict.KEEP_BOTH, repeat) }) { Text(stringResource(R.string.keep)) }
                        if (collision.replaceable) TextButton({
                            if (replace) ops.decide(Conflict.REPLACE, repeat) else replace = true
                        }) {
                            Text(stringResource(if (replace) R.string.confirm_replace else R.string.replace_file),
                                color = MaterialTheme.colorScheme.error)
                        }
                    }
                    state.running -> {
                        val progress = state.progress
                        Text(progress?.name.orEmpty())
                        Text(stringResource(R.string.summary, state.completed, state.skipped, request.sources.size))
                        if (progress != null && progress.total > 0) {
                            if (progress.verifying) Text(stringResource(R.string.verifying))
                            LinearProgressIndicator(progress = { progress.bytes.toFloat() / progress.total })
                            Text(stringResource(R.string.byte_progress, progress.bytes, progress.total))
                        } else LinearProgressIndicator()
                    }
                    action == Action.RENAME -> OutlinedTextField(rename, { rename = it },
                        singleLine = true, label = { Text(stringResource(R.string.entry_name)) },
                        isError = !validName(rename))
                    else -> {
                        Text(summary)
                        if (archive) Text(stringResource(R.string.archive_policy))
                        if (transferring) Text(stringResource(R.string.destination, folder?.path.orEmpty()))
                        else {
                            request.sources.drop(1).take(9).forEach { Text(it.path) }
                            if (request.sources.size > 10) Text("…")
                            if (action == Action.TRASH) Text(stringResource(R.string.trash_warning))
                            else Text(stringResource(R.string.delete_warning), color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (state.finished) TextButton(ops::cancel) { Text(stringResource(android.R.string.ok)) }
            else if (!state.running) TextButton({
                ops.execute(folder, rename)
            }, enabled = action != Action.RENAME || validName(rename) && rename != request.sources.first().name) {
                Text(stringResource(confirm), color = if (action == Action.DELETE)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            if (!state.finished) TextButton(ops::cancel) { Text(stringResource(R.string.cancel)) }
        }
    )
}