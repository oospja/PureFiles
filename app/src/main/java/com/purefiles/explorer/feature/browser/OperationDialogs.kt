package com.purefiles.explorer.feature.browser

import android.text.format.Formatter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.integration.MAX_ATTACHMENTS
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.operations.*

@Composable
fun OperationMenu(count: Int, extractable: Boolean, batch: Boolean = false, choose: (Action) -> Unit) {
    @Composable fun command(label: Int, action: Action, symbol: @Composable () -> Unit) {
        DropdownMenuItem({ Text(stringResource(label), color = if (action == Action.DELETE)
            MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface) },
            { choose(action) }, leadingIcon = symbol)
    }
    command(R.string.copy, Action.COPY) { Icon(painterResource(R.drawable.copy_file), null) }
    if (!batch) command(R.string.move, Action.MOVE) { Icon(painterResource(R.drawable.pref_folder), null) }
    if (count == 1 || batch) command(R.string.rename, Action.RENAME) { Icon(Icons.Default.Edit, null) }
    command(R.string.pack_zip, Action.PACK) { Icon(painterResource(R.drawable.archive), null) }
    if (extractable) command(R.string.extract_archive, Action.EXTRACT) { Icon(painterResource(R.drawable.pref_export), null) }
    HorizontalDivider()
    if (!batch) command(R.string.to_trash, Action.TRASH) { Icon(painterResource(R.drawable.pref_trash), null) }
    command(R.string.delete_forever, Action.DELETE) { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }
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
    val summary = if (state.selected != null) request.sources.first().name + " · " +
        stringResource(R.string.archive_count, state.selected.size, state.entries.orEmpty().size)
    else stringResource(R.string.source_count, request.sources.first().path, request.sources.size)
    val batchRename = action == Action.RENAME && request.sources.size > 1
    var rename by rememberSaveable(request) { mutableStateOf(if (batchRename) "" else request.sources.first().name) }
    var confirming by remember(request) { mutableStateOf(false) }
    val archive = action == Action.PACK || action == Action.EXTRACT
    val transferring = archive || action == Action.COPY || action == Action.MOVE
    if (transferring && !state.running && !state.finished && !confirming) {
        Surface(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(if (archive) R.drawable.archive else R.drawable.dir), null,
                        tint = MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(if (state.selected != null) summary else
                            stringResource(R.string.source_count, request.sources.first().name, request.sources.size),
                            maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.destination, folder?.path ?: stringResource(R.string.folder)),
                            maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                    if (state.selected != null) IconButton({ ops.chooseEntries(true) }) {
                        Icon(painterResource(R.drawable.archive), stringResource(R.string.archive_edit))
                    }
                    TextButton(ops::cancel) { Text(stringResource(R.string.cancel)) }
                    Button({ confirming = true }, enabled = folder != null && !browser.loading &&
                        browser.error == null && browser.search == null && browser.category == null) {
                        Text(stringResource(confirm))
                    }
                }
            }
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
                        Text(progress?.name.orEmpty(), style = MaterialTheme.typography.titleSmall)
                        Text(stringResource(R.string.summary, state.completed, state.skipped, request.sources.size),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (progress != null && progress.total > 0) {
                            if (progress.verifying) Text(stringResource(R.string.verifying))
                            val fraction = (progress.bytes.toFloat() / progress.total).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                            val context = LocalContext.current
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(Formatter.formatShortFileSize(context, progress.bytes) + " / " +
                                    Formatter.formatShortFileSize(context, progress.total),
                                    Modifier.weight(1f), style = MaterialTheme.typography.labelMedium)
                                Text(java.text.NumberFormat.getPercentInstance().format(fraction),
                                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                            }
                        } else LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                    action == Action.RENAME -> {
                        OutlinedTextField(rename, { rename = it }, singleLine = true,
                            label = { Text(stringResource(if (batchRename) R.string.batch_name else R.string.entry_name)) },
                            isError = rename.isNotEmpty() && !validName(rename))
                        if (batchRename) {
                            Text(stringResource(R.string.batch_hint, request.sources.size))
                            if (validName(rename)) request.sources.take(3).forEachIndexed { index, file ->
                                val next = numberedName(rename, index, file.name, file in request.directories)
                                Text(next, color = if (validName(next)) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                    else -> {
                        Text(summary, style = MaterialTheme.typography.bodyMedium)
                        if (transferring) {
                            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Icon(painterResource(R.drawable.dir), null, tint = MaterialTheme.colorScheme.primary)
                                    Text(stringResource(R.string.destination, folder?.path.orEmpty()),
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                            if (archive) Text(stringResource(R.string.archive_policy),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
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
            }, enabled = action != Action.RENAME || validName(rename) && (batchRename || rename != request.sources.first().name)) {
                Text(stringResource(confirm), color = if (action == Action.DELETE)
                    MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = {
            if (!state.finished) TextButton(ops::cancel) { Text(stringResource(R.string.cancel)) }
        }
    )
}
@Composable
internal fun SelectionBar(model: BrowserModel, state: BrowserState) {
    val chosen = remember(state.items, state.selected) { state.items.filter { it.ref in state.selected } }
    val transfer by model.transfers.state.collectAsStateWithLifecycle()
    val enabled = transfer.request == null && !state.loading && chosen.size == state.selected.size
    val writable = chosen.all { it.ref is FileRef.Local }
    val shareable = chosen.size <= MAX_ATTACHMENTS && chosen.none { it.directory }
    var more by remember(state.selected) { mutableStateOf(false) }
    fun prepare(action: Action) {
        more = false
        model.transfers.prepare(action, chosen.map { it.ref },
            if (action == Action.RENAME) chosen.filter { it.directory }.map { it.ref }.toSet() else emptySet())
        model.clear()
    }
    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
        NavigationBarItem(false, { prepare(Action.TRASH) }, enabled = enabled && writable,
            icon = { Icon(Icons.Default.Delete, null) }, label = { Text(stringResource(R.string.delete)) })
        NavigationBarItem(false, { prepare(Action.MOVE) }, enabled = enabled && writable,
            icon = { Icon(painterResource(R.drawable.pref_folder), null) }, label = { Text(stringResource(R.string.move)) })
        NavigationBarItem(false, { more = true }, enabled = enabled && (writable || shareable),
            icon = {
                Box {
                    Icon(Icons.Default.MoreVert, null)
                    DropdownMenu(more, { more = false }) {
                        if (shareable) {
                            DropdownMenuItem({ Text(stringResource(R.string.share_files)) }, {
                                more = false
                                model.send(chosen)
                            }, leadingIcon = { Icon(Icons.Default.Share, null) })
                        }
                        if (writable) OperationMenu(chosen.size, false, batch = true, choose = ::prepare)
                    }
                }
            }, label = { Text(stringResource(R.string.more)) })
    }
}
