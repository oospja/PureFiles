package com.purefiles.explorer.feature.home

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.*
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.data.*
import com.purefiles.explorer.feature.browser.BrowserModel
import java.io.File

private val pictures = listOf(R.drawable.photo, R.drawable.video, R.drawable.music,
    R.drawable.paper, R.drawable.download, R.drawable.apk, R.drawable.archive)

@Composable
fun StorageCard(storage: Storage?, onClick: (() -> Unit)?) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    fun size(bytes: Long) = Formatter.formatShortFileSize(context, bytes)
    Row(Modifier.fillMaxWidth().background(colors.primaryContainer, RoundedCornerShape(20.dp))
        .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.drive), null, Modifier.size(32.dp), tint = colors.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            if (storage == null || storage.total <= 0) Text(stringResource(R.string.unavailable))
            else {
                val used = storage.total - storage.free
                Text(size(used) + " / " + size(storage.total), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.available_space, size(storage.free)), style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(8.dp))
                val fraction = (used.toDouble() / storage.total).coerceIn(0.0, 1.0).toFloat()
                Box(
                    Modifier.fillMaxWidth().height(7.dp).progressSemantics(fraction)
                        .clip(CircleShape).background(colors.onSurface.copy(alpha = .14f))
                ) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(colors.primary, CircleShape))
                }
            }
        }
        Icon(painterResource(R.drawable.next), null, Modifier.size(20.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(model: BrowserModel, access: Access, favorites: Boolean, open: () -> Unit,
                  configure: () -> Unit, openTrash: () -> Unit, refresh: suspend () -> Unit) {
    val state by model.library.collectAsStateWithLifecycle()
    val disk by model.storage.collectAsStateWithLifecycle()
    var history by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val narrow = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() < 360.dp } || LocalDensity.current.fontScale > 1.15f
    val categories = stringArrayResource(R.array.categories)
    val canBrowse = access.full || access.tree != null
    fun browse(item: Bookmark? = null, category: Category? = null, search: Boolean = false) {
        if (!canBrowse) return configure()
        model.navigate(item, category, search)
        open()
    }
    BackHandler(history || expanded) { history = false; expanded = false }
    if (clear) AlertDialog(onDismissRequest = { clear = false },
        text = { Text(stringResource(R.string.confirm_history)) },
        confirmButton = { TextButton({ model.clearHistory(); clear = false; history = false }) {
            Text(stringResource(R.string.clear_history))
        } }, dismissButton = { TextButton({ clear = false }) { Text(stringResource(R.string.cancel)) } })
    val rows = when {
        favorites -> state.favorites
        history -> state.recent
        else -> state.recent.take(5)
    }
    var refreshing by remember { mutableStateOf(false) }
    val refreshLabel = stringResource(R.string.refresh)
    val update: () -> Unit = { refreshing = true }
    // Commit the active state to PullToRefreshBox before a fast refresh can finish.
    // Otherwise both writes can land in one frame and leave the pull at its threshold.
    LaunchedEffect(refreshing) {
        if (refreshing) {
            try { refresh() } finally { refreshing = false }
        }
    }
    val content: @Composable () -> Unit = {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 20.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val title = when {
                        favorites -> R.string.favorites
                        history -> R.string.recent
                        else -> R.string.app_name
                    }
                    if (history) IconButton({ history = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                    Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    if (history) TextButton({ clear = true }) { Text(stringResource(R.string.clear_history)) }
                    else if (favorites) {
                        if (rows.isNotEmpty()) IconButton({ browse() }) {
                            Icon(Icons.Default.Add, stringResource(R.string.browse_files))
                        } else Spacer(Modifier.height(48.dp))
                    }
                    else if (access.full) IconButton(openTrash) {
                        Icon(Icons.Default.Delete, stringResource(R.string.trash))
                    }
                }
                if (state.error) Text(stringResource(R.string.error), color = colors.error)
            }
            if (!favorites && !history) {
                item {
                    Column(if (state.style.motion) Modifier.animateContentSize() else Modifier) {
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth().background(colors.surfaceVariant, RoundedCornerShape(24.dp))
                            .clickable { browse(search = true) }.heightIn(min = 50.dp).padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Search, null, tint = colors.onSurfaceVariant)
                            Spacer(Modifier.width(12.dp))
                            Text(stringResource(R.string.search_home), color = colors.onSurfaceVariant)
                        }
                        Spacer(Modifier.height(12.dp))
                        StorageCard(disk) { browse() }
                        if (access.full) {
                            val shown = Category.entries.take(if (expanded) 7 else 5)
                            val groups = if (narrow) shown.chunked(if (LocalDensity.current.fontScale > 1.5f) 1 else 2)
                                else listOf(shown.take(3)) + shown.drop(3).chunked(2)
                            for (group in groups) {
                                Spacer(Modifier.height(9.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    for (category in group) {
                                        val index = category.ordinal
                                        Column(Modifier.weight(1f).background(colors.surface, RoundedCornerShape(16.dp))
                                            .clickable { browse(category = category) }.padding(12.dp)) {
                                            Icon(painterResource(pictures[index]), null,
                                                Modifier.size(if (state.style.large) 32.dp else 24.dp), tint = categoryColor(index))
                                            Spacer(Modifier.height(6.dp))
                                            Text(categories[index], style = MaterialTheme.typography.labelLarge)
                                        }
                                    }
                                }
                            }
                            TextButton({ expanded = !expanded }) {
                                Text(stringResource(if (expanded) R.string.less else R.string.categories_all))
                            }
                        } else TextButton(configure) { Text(stringResource(R.string.manage)) }
                        Section(R.string.folders) { browse() }
                    }
                }
                if (access.full) items(disk?.folders.orEmpty(), key = { "folder:" + it.path }) { file ->
                    val entry = Bookmark(FileRef.Local(file.path), file.name, true, null)
                    val modified = disk?.modified?.get(file.path)?.takeIf { it > 0 }
                    val date = remember(modified) {
                        modified?.let { java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it)) }
                    }
                    LibraryRow(entry, state.favorites.any { it.ref == entry.ref }, { browse(entry) }, { model.pin(entry) },
                        detail = date?.let { stringResource(R.string.modified_on, it) })
                } else if (access.tree != null) item {
                    TextButton({ browse() }) { Text(access.folder.orEmpty()) }
                }
                if (rows.isNotEmpty()) item { Section(R.string.recent) { history = true } }
            }
            if (favorites && rows.isEmpty()) item {
                Column(Modifier.fillParentMaxWidth().padding(horizontal = 24.dp, vertical = 72.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(84.dp).background(colors.primary.copy(alpha = .12f), CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(painterResource(R.drawable.star_outline), null, Modifier.size(42.dp), tint = colors.primary)
                    }
                    Text(stringResource(R.string.empty), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
                    Text(stringResource(R.string.favorite_hint), color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium)
                    Button({ browse() }, Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.browse_files)) }
                }
            }
            val groups = if (favorites) listOf(rows.filter { it.directory }, rows.filterNot { it.directory }) else listOf(rows)
            groups.forEachIndexed { index, entries ->
                if (favorites && entries.isNotEmpty()) item {
                    Text(stringResource(if (index == 0) R.string.folders else R.string.files) + " · " + entries.size,
                        Modifier.padding(top = 20.dp, bottom = 8.dp), color = colors.primary,
                        style = MaterialTheme.typography.labelLarge)
                }
                items(entries) { item ->
                    val parent = (item.ref as? FileRef.Local)?.let { File(it.path).parentFile }
                    val root = android.os.Environment.getExternalStorageDirectory()
                    val location: (() -> Unit)? = if (parent == null) null else ({
                        browse(parent.takeIf { it != root }?.let { Bookmark(FileRef.Local(it.path), it.name, true, null) })
                    })
                    val detail = when (parent) {
                        null -> item.name.substringAfterLast('.', "").uppercase().takeIf { it.length in 1..6 }
                        root -> stringResource(R.string.full)
                        else -> parent.name
                    }
                    LibraryRow(item, state.favorites.any { it.ref == item.ref }, { browse(item) }, { model.pin(item) },
                        detail, location)
                }
            }
        }
    }
    if (history) content()
    else ElasticRefresh(
        motion = state.style.motion,
        isRefreshing = refreshing,
        onRefresh = update,
        modifier = Modifier.fillMaxSize().semantics {
            customActions = listOf(CustomAccessibilityAction(refreshLabel) { update(); true })
        }
    ) { content() }
}

@Composable
private fun Section(title: Int, show: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
        TextButton(show) { Text(stringResource(R.string.show_all)) }
    }
}

@Composable
private fun LibraryRow(item: Bookmark, pinned: Boolean, click: () -> Unit, pin: () -> Unit,
                       detail: String? = null, location: (() -> Unit)? = null) {
    val style = LocalAppearance.current
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = if (style.compact) 48.dp else 62.dp),
        verticalAlignment = Alignment.CenterVertically) {
        EntrySymbol(item.name, item.directory, item.mime)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
            if (detail != null) Text(detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        if (location == null) {
            IconButton(pin) {
                if (pinned) Icon(Icons.Default.Star, stringResource(R.string.unpin), tint = colors.primary)
                else Icon(painterResource(R.drawable.star_outline), stringResource(R.string.pin), tint = colors.onSurfaceVariant)
            }
        } else {
            var menu by remember(item.ref) { mutableStateOf(false) }
            Box {
                IconButton({ menu = true }) {
                    Icon(Icons.Default.MoreVert, stringResource(R.string.entry_options, item.name), tint = colors.onSurfaceVariant)
                }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem({ Text(stringResource(R.string.location)) }, { menu = false; location() },
                        leadingIcon = { Icon(painterResource(R.drawable.pref_folder), null) })
                    DropdownMenuItem({ Text(stringResource(if (pinned) R.string.unpin else R.string.pin)) },
                        { menu = false; pin() }, leadingIcon = { Icon(Icons.Default.Star, null) })
                }
            }
        }
    }
}
