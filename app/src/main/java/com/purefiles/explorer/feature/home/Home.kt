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
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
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
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    val refreshLabel = stringResource(R.string.refresh)
    val update: () -> Unit = {
        if (!refreshing) {
            refreshing = true
            scope.launch {
                try { refresh() } finally { refreshing = false }
            }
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
                    Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    if (history) TextButton({ clear = true }) { Text(stringResource(R.string.clear_history)) }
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
                if (access.full) items(disk?.folders.orEmpty()) { file ->
                    val entry = Bookmark(FileRef.Local(file.path), file.name, true, null)
                    LibraryRow(entry, entry in state.favorites, { browse(entry) }, { model.pin(entry) })
                } else if (access.tree != null) item {
                    TextButton({ browse() }) { Text(access.folder.orEmpty()) }
                }
                if (rows.isNotEmpty()) item { Section(R.string.recent) { history = true } }
            }
            if (favorites && rows.isEmpty()) item { Text(stringResource(R.string.empty)) }
            items(rows) { item ->
                LibraryRow(item, state.favorites.any { it.ref == item.ref }, { browse(item) }, { model.pin(item) })
                if (favorites && item.ref is FileRef.Local) {
                    val parent = File(item.ref.path).parentFile
                    TextButton({ browse(parent?.takeIf { it != android.os.Environment.getExternalStorageDirectory() }?.let {
                        Bookmark(FileRef.Local(parent.path), parent.name, true, null)
                    }) }) { Text(stringResource(R.string.location)) }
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
private fun LibraryRow(item: Bookmark, pinned: Boolean, click: () -> Unit, pin: () -> Unit) {
    val style = LocalAppearance.current
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(onClick = click).heightIn(min = if (style.compact) 48.dp else 62.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(if (item.directory) R.drawable.dir else R.drawable.doc), null,
            Modifier.size(if (style.large) 36.dp else 28.dp), tint = colors.primary)
        Spacer(Modifier.width(14.dp))
        Text(item.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        IconButton(pin) {
            if (pinned) Icon(Icons.Default.Star, stringResource(R.string.unpin), tint = colors.primary)
            else Icon(painterResource(R.drawable.star_outline), stringResource(R.string.pin), tint = colors.onSurfaceVariant)
        }
    }
}
