package com.purefiles.explorer.feature.browser

import android.content.*
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import com.purefiles.explorer.core.designsystem.EntrySymbol
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.data.*
import com.purefiles.explorer.core.designsystem.LocalAppearance
import java.text.DateFormat
import com.purefiles.explorer.core.model.*
import com.purefiles.explorer.core.operations.validName
import com.purefiles.explorer.core.operations.canExtract
import com.purefiles.explorer.core.operations.Action

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Browser(model: BrowserModel, access: Access, settings: () -> Unit, home: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    PlaybackDialog(model.playback)
    FolderReportDialog(model, access.showHidden)
    val context = LocalContext.current
    val library by model.library.collectAsStateWithLifecycle()
    val style = LocalAppearance.current
    val category = state.category
    val categoryTitle = category?.let { stringArrayResource(R.array.categories)[it.ordinal] }
    var useTree by rememberSaveable(access.tree, access.full) { mutableStateOf(!access.full || model.preferredTree && access.tree != null) }
    val tree = if (useTree || !access.full) access.tree else null
    val root = if (tree != null) access.folder.orEmpty() else stringResource(R.string.full)
    val operation by model.transfers.state.collectAsStateWithLifecycle()
    val selecting = state.selected.isNotEmpty()
    val back: () -> Unit = { model.back(home) }
    DisposableEffect(tree, access.showHidden, root) {
        model.start(tree, root, access.showHidden)
        onDispose { model.stop() }
    }
    LaunchedEffect(model) {
        model.requests.collect { outgoing ->
            try { context.startActivity(outgoing.chooser(context)) }
            catch (_: ActivityNotFoundException) { model.failed() }
            catch (_: SecurityException) { model.failed() }
        }
    }
    LaunchedEffect(operation.request, operation.choosing) {
        if (operation.choosing) return@LaunchedEffect
        if (operation.request?.action == Action.EXTRACT && state.search != null && category == null) {
            model.search(null)
        }
        val action = operation.request?.action
        if (category != null && (action == Action.COPY ||
                action == Action.MOVE || action == Action.PACK || action == Action.EXTRACT)) model.up(0)
    }
    if (operation.choosing) {
        ArchivePicker(operation, model.transfers)
        return
    }
    var creating by remember { mutableStateOf<Boolean?>(null) }
    creating?.let { directory ->
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { creating = null }, title = {
            Text(stringResource(if (directory) R.string.new_directory else R.string.new_file))
        }, text = {
            OutlinedTextField(name, { name = it }, singleLine = true,
                label = { Text(stringResource(R.string.entry_name)) },
                isError = name.isNotEmpty() && !validName(name))
        }, confirmButton = {
            TextButton({ model.create(name, directory); creating = null }, enabled = validName(name)) {
                Text(stringResource(R.string.create))
            }
        }, dismissButton = {
            TextButton({ creating = null }) { Text(stringResource(R.string.cancel)) }
        })
    }
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            if (selecting) {
                Text(state.selected.size.toString(), Modifier.weight(1f))
                val all = state.items.isNotEmpty() && state.selected.size == state.items.size
                val label = stringResource(if (all) R.string.clear else R.string.all)
                Checkbox(checked = all, onCheckedChange = { if (it) model.all() else model.clear() },
                    modifier = Modifier.semantics { contentDescription = label })
            } else {
                Text(categoryTitle ?: state.path.lastOrNull()?.name ?: root, Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                IconButton({ model.search(if (state.search == null) "" else null) }) {
                    Icon(if (state.search == null) Icons.Default.Search else Icons.Default.Close,
                        stringResource(if (state.search == null) R.string.search else R.string.close))
                }
                IconButton(model::grid) {
                    if (state.grid) Icon(Icons.AutoMirrored.Filled.List, stringResource(R.string.list_view))
                    else Icon(painterResource(R.drawable.grid_view), stringResource(R.string.grid_view))
                }
                Box {
                    IconButton({ menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.options)) }
                    DropdownMenu(menu, { menu = false }) {
                        if (category == null && state.path.lastOrNull()?.ref is FileRef.Local && state.search == null && !state.loading && operation.request == null) {
                            DropdownMenuItem({ Text(stringResource(R.string.new_directory)) }, { menu = false; creating = true })
                            DropdownMenuItem({ Text(stringResource(R.string.new_file)) }, { menu = false; creating = false })
                        }
                        DropdownMenuItem({ Text(stringResource(R.string.refresh)) }, { menu = false; model.reload() })
                        DropdownMenuItem({ Text(stringResource(R.string.access)) }, { menu = false; settings() })
                        if (operation.request == null && access.full && access.tree != null) DropdownMenuItem({
                            Text(if (useTree) stringResource(R.string.full) else access.folder.orEmpty())
                        }, { menu = false; useTree = !useTree })
                    }
                }
            }
        }
        OperationPanel(model.transfers, operation, state)
        if (state.search != null) {
            val focus = remember { FocusRequester() }
            LaunchedEffect(focus) { focus.requestFocus() }
            OutlinedTextField(state.search!!, { model.search(it) }, Modifier.fillMaxWidth().focusRequester(focus),
                placeholder = { Text(stringResource(R.string.search)) }, singleLine = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val labels = stringArrayResource(R.array.kinds)
                Kind.entries.forEach { kind ->
                    FilterChip(state.kind == kind, { model.filter(kind) }, { Text(labels[kind.ordinal]) })
                }
            }
            if (state.canLimitSearch) FilterChip(state.folderOnly, model::scope,
                { Text(stringResource(R.string.folder_only)) })
        } else {
            val scroll = rememberScrollState()
            LaunchedEffect(state.path, scroll.maxValue) {
                if (style.motion) scroll.animateScrollTo(scroll.maxValue) else scroll.scrollTo(scroll.maxValue)
            }
            if (category == null && state.path.size > 1) Row(Modifier.horizontalScroll(scroll), verticalAlignment = Alignment.CenterVertically) {
                state.path.forEachIndexed { index, location ->
                    if (index > 0) Text("›")
                    TextButton({ model.up(index) }) { Text(location.name) }
                }
            }
        }
        if (!selecting && state.search == null && operation.request == null && !state.loading && state.error == null) {
            var sorting by remember { mutableStateOf(false) }
            val orders = stringArrayResource(R.array.orders)
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.item_count, state.items.size), Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Box {
                    TextButton({ sorting = true }) {
                        Text(orders[state.order.ordinal])
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.descending) "↓" else "↑")
                    }
                    DropdownMenu(sorting, { sorting = false }) {
                        Text(stringResource(R.string.sort_by), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
                        Order.entries.forEach { order ->
                            DropdownMenuItem({ Text(orders[order.ordinal]) }, { sorting = false; model.sort(order) },
                                trailingIcon = { if (state.order == order) Text(if (state.descending) "↓" else "↑") })
                        }
                    }
                }
            }
        }
        if (state.loading) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            TextButton({ if (state.search != null) model.search(null) else model.stop() }) { Text(stringResource(R.string.cancel)) }
        } else if (state.error != null) {
            Text(stringResource(if (state.error == Failure.EXISTS) R.string.exists else R.string.browser_error), color = MaterialTheme.colorScheme.error)
            TextButton(model::reload) { Text(stringResource(R.string.retry)) }
        } else if (state.items.isEmpty() && state.search?.isBlank() != true) {
            Text(stringResource(if (state.search == null) R.string.empty_folder else R.string.no_results))
        }
        val date = remember { DateFormat.getDateInstance(DateFormat.SHORT) }
        key(state.path, state.order, state.descending, state.search) {
            LazyVerticalGrid(if (state.grid) GridCells.Adaptive(144.dp) else GridCells.Fixed(1),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(if (state.grid) 10.dp else 0.dp),
                contentPadding = PaddingValues(bottom = 16.dp)) {
                items(state.items, key = { it.ref.toString() }) { entry ->
                    val marked = entry.ref in state.selected
                    val colors = MaterialTheme.colorScheme
                    val sizeText = remember(entry.size, context) {
                        entry.size?.let { Formatter.formatFileSize(context, it) }
                    }
                    val dateText = remember(entry.modified, date) {
                        entry.modified?.let { date.format(java.util.Date(it)) }
                    }
                    val details = listOfNotNull(
                        if (entry.directory) stringResource(R.string.directory) else
                            entry.name.substringAfterLast('.', "").takeIf { it.length in 1..6 }?.uppercase() ?: stringResource(R.string.file),
                        sizeText, dateText
                    ).joinToString(" · ")
                    val modifier = Modifier.fillMaxWidth().heightIn(min = if (style.compact) 48.dp else 64.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (marked) colors.primaryContainer else if (state.grid) colors.surface else colors.background)
                        .semantics { selected = marked }
                        .combinedClickable(enabled = !state.loading || state.search != null, onClick = { model.enter(entry) },
                            onLongClick = { if (!state.loading) model.select(entry.ref) })
                        .padding(start = 8.dp, end = 2.dp, top = if (style.compact) 2.dp else 8.dp, bottom = if (style.compact) 2.dp else 8.dp)
                    val icon: @Composable () -> Unit = {
                        val preview = if (!entry.directory && (entry.mime?.startsWith("image/") == true ||
                                entry.mime?.startsWith("video/") == true)) {
                            produceState<android.graphics.Bitmap?>(null, entry) {
                                value = model.thumbnail(entry)
                            }.value
                        } else null
                        if (marked) Box(Modifier.size(if (state.grid) 56.dp else if (style.large) 48.dp else 40.dp).background(colors.primary, RoundedCornerShape(13.dp)),
                            contentAlignment = Alignment.Center) { Icon(Icons.Default.Check, null, tint = colors.onPrimary) }
                        else if (preview != null) Image(preview.asImageBitmap(), null,
                            Modifier.size(if (state.grid) 56.dp else if (style.large) 48.dp else 40.dp)
                                .clip(RoundedCornerShape(12.dp)), contentScale = ContentScale.Crop)
                        else EntrySymbol(entry.name, entry.directory, entry.mime, state.grid)
                    }
                    val info: @Composable () -> Unit = {
                        Text(entry.name, style = MaterialTheme.typography.titleSmall, minLines = if (state.grid) 2 else 1, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (state.search != null && entry.ref is FileRef.Local) {
                            val rootPath = (state.path.firstOrNull()?.ref as? FileRef.Local)?.path
                            val parent = entry.ref.path.substringBeforeLast('/')
                            Text(if (parent == rootPath) root else parent.removePrefix("$rootPath/"),
                                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(details, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = if (state.grid) 1 else 2, overflow = TextOverflow.Ellipsis)
                    }
                    var options by remember { mutableStateOf(false) }
                    val more: @Composable () -> Unit = {
                        if (marked && state.selected.size == 1 && !state.loading) Box {
                            IconButton({ options = true }) {
                                Icon(Icons.Default.MoreVert, stringResource(R.string.entry_options, entry.name))
                            }
                            DropdownMenu(options, { options = false }) {
                                if (!entry.directory) DropdownMenuItem({ Text(stringResource(R.string.share_files)) }, {
                                    options = false
                                    model.send(listOf(entry))
                                }, leadingIcon = { Icon(Icons.Default.Share, null) })
                                if (operation.request == null && entry.ref is FileRef.Local) {
                                    OperationMenu(1, !entry.directory && canExtract(entry.name)) {
                                        options = false
                                        model.transfers.prepare(it, listOf(entry.ref))
                                        model.clear()
                                    }
                                }
                                DropdownMenuItem({ Text(stringResource(R.string.clear)) }, {
                                    options = false
                                    model.clear()
                                }, leadingIcon = { Icon(Icons.Default.Close, null) })
                            }
                        } else if (!selecting && !state.loading) Box {
                            IconButton({ options = true }) {
                                Icon(Icons.Default.MoreVert, stringResource(R.string.entry_options, entry.name), tint = colors.onSurfaceVariant)
                            }
                            if (options) ModalBottomSheet(onDismissRequest = { options = false },
                                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                                containerColor = colors.surface) {
                                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                        EntrySymbol(entry.name, entry.directory, entry.mime)
                                        Column(Modifier.weight(1f)) {
                                            Text(entry.name, style = MaterialTheme.typography.titleMedium,
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            Text(details, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                        }
                                    }
                                    HorizontalDivider()
                                    val pinned = library.favorites.any { it.ref == entry.ref }
                                    DropdownMenuItem({ Text(stringResource(if (pinned) R.string.unpin else R.string.pin)) }, {
                                        options = false
                                        model.pin(Bookmark(entry.ref, entry.name, entry.directory, entry.mime))
                                    }, leadingIcon = { Icon(Icons.Default.Star, null) })
                                    if (!entry.directory) DropdownMenuItem({ Text(stringResource(R.string.share_files)) }, {
                                        options = false
                                        model.send(listOf(entry))
                                    }, leadingIcon = { Icon(Icons.Default.Share, null) })
                                    DropdownMenuItem({ Text(stringResource(if (entry.directory) R.string.open_entry else R.string.open_with)) }, {
                                        options = false
                                        if (entry.directory) model.enter(entry) else model.send(listOf(entry), false)
                                    }, leadingIcon = { Icon(painterResource(if (entry.directory) R.drawable.pref_folder else R.drawable.pref_export), null) })
                                    DropdownMenuItem({ Text(stringResource(R.string.select_entry)) }, {
                                        options = false
                                        model.select(entry.ref)
                                    }, leadingIcon = { Icon(Icons.Default.Check, null) })
                                    if (operation.request == null && entry.ref is FileRef.Local) {
                                        if (entry.directory) DropdownMenuItem({ Text(stringResource(R.string.scan_folder)) }, {
                                            options = false
                                            model.scanner.start(java.io.File(entry.ref.path), access.showHidden, false)
                                        }, leadingIcon = { Icon(Icons.Default.Info, null) })
                                        OperationMenu(1, !entry.directory && canExtract(entry.name)) {
                                            options = false
                                            model.transfers.prepare(it, listOf(entry.ref))
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (state.grid) Column(modifier) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            icon()
                            more()
                        }
                        Spacer(Modifier.height(10.dp))
                        Column(Modifier.padding(end = 8.dp, bottom = 4.dp)) { info() }
                    }
                    else Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                        icon()
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) { info() }
                        more()
                    }
                }
            }
        }
    }
}
