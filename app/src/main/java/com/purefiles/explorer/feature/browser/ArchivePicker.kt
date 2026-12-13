package com.purefiles.explorer.feature.browser

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.EntrySymbol

// Keep exact ZIP names for extraction, including explicit empty directories.
internal fun archiveChildren(entries: List<String>, prefix: String): Map<String, List<String>> =
    entries.asSequence().filter { it.startsWith(prefix) && it != prefix }
        .groupBy { path ->
            val separator = path.indexOf('/', prefix.length)
            if (separator < 0) path else path.substring(0, separator + 1)
        }.toSortedMap(compareBy<String> { !it.endsWith('/') }.thenBy { it.lowercase() }.thenBy { it })

@Composable
internal fun ArchivePicker(state: TransferState, ops: Transfers) {
    val name = state.request?.sources?.single()?.name ?: return
    val entries = state.entries
    val selected = state.selected.orEmpty()
    val path = state.archivePath
    val rows = remember(entries, path) { archiveChildren(entries.orEmpty(), path).entries.toList() }
    val visible = remember(rows) { rows.flatMap { it.value }.toSet() }
    val selecting = selected.isNotEmpty()
    fun back() {
        when {
            selecting -> ops.selectEntries(emptySet())
            path.isNotEmpty() -> ops.browseArchive(path.dropLast(1).substringBeforeLast('/', "").let {
                if (it.isEmpty()) "" else "$it/"
            })
            else -> ops.cancel()
        }
    }
    BackHandler { back() }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(::back) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(if (selecting) R.string.clear else R.string.back))
            }
            Text(if (selecting) selected.size.toString() else name, Modifier.weight(1f),
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (selecting) {
                val all = selected.containsAll(visible)
                val label = stringResource(if (all) R.string.clear else R.string.all)
                Checkbox(all, { ops.selectEntries(if (it) selected + visible else selected - visible) },
                    Modifier.semantics { contentDescription = label })
            }
        }
        if (path.isNotEmpty()) {
            Text("$name / " + path.removeSuffix("/").replace("/", " / "), Modifier.padding(12.dp),
                color = colors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        when {
            entries == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            rows.isEmpty() -> Text(stringResource(R.string.zip_empty), Modifier.padding(12.dp))
            else -> {
                key(path) {
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(rows, key = { it.key }) { (full, members) ->
                            val folder = full.endsWith('/')
                            val title = full.removePrefix(path).removeSuffix("/")
                            val marked = selected.containsAll(members)
                            fun toggle() = ops.selectEntries(if (marked) selected - members.toSet() else selected + members)
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .background(if (marked) colors.primaryContainer else colors.background)
                                .semantics { this.selected = marked }
                                .combinedClickable(onLongClickLabel = stringResource(R.string.select_entry),
                                    onLongClick = ::toggle, onClick = {
                                        if (folder && !selecting) ops.browseArchive(full) else toggle()
                                    })
                                .padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                if (marked) Box(Modifier.size(40.dp).background(colors.primary, RoundedCornerShape(13.dp)),
                                    contentAlignment = Alignment.Center) {
                                    Icon(Icons.Default.Check, null, tint = colors.onPrimary)
                                } else EntrySymbol(title, folder, null)
                                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                if (selecting) Button({ ops.chooseEntries(false) },
                    Modifier.fillMaxWidth().padding(vertical = 10.dp).heightIn(min = 52.dp)) {
                    Icon(painterResource(R.drawable.pref_export), null)
                    Spacer(Modifier.width(10.dp))
                    Text(stringResource(R.string.unpack_selected))
                } else Box(Modifier.fillMaxWidth().heightIn(min = 72.dp), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.archive_hold), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant)
                }
            }
        }
    }
}
