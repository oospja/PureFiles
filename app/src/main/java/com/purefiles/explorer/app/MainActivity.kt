package com.purefiles.explorer.app

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import android.os.Bundle
import android.os.storage.StorageVolume
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.luminance
import com.purefiles.explorer.feature.home.LibraryScreen
import com.purefiles.explorer.feature.settings.Customization
import com.purefiles.explorer.feature.browser.*
import android.provider.Settings
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.PureFilesTheme

class MainActivity : ComponentActivity() {
    private var lastAccess: Boolean? = null
    private val browser by viewModels<BrowserModel>()
    private val model by viewModels<FilesViewModel>()
    private val removablePicker = registerForActivityResult(StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) result.data?.data?.let(model::select)
    }
    private val picker = registerForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) model.select(uri)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
        browser.refreshStorage()
        val full = android.os.Environment.isExternalStorageManager()
        if (lastAccess != full && packageManager.resolveContentProvider("$packageName.documents", 0) != null) {
            lastAccess = full
            contentResolver.notifyChange(android.provider.DocumentsContract.buildRootsUri("$packageName.documents"), null)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val library by browser.library.collectAsStateWithLifecycle()
            PureFilesTheme(library.style) {
                val light = MaterialTheme.colorScheme.background.luminance() > .5f
                LaunchedEffect(light) {
                    val system = if (light) SystemBarStyle.light(0, 0) else SystemBarStyle.dark(0)
                    enableEdgeToEdge(system, system)
                }
                Shell(state, model, browser, ::requestAccess, { volume ->
                    if (!tryLaunch {
                        val intent = volume.createOpenDocumentTreeIntent().apply {
                            flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                        }
                        removablePicker.launch(intent)
                    }) model.unavailable()
                }) {
                    if (!tryLaunch { picker.launch(null) }) model.unavailable()
                }
            }
        }
    }

    private fun requestAccess() {
        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
            "package:$packageName".toUri())
        if (!tryLaunch { startActivity(intent) } &&
            !tryLaunch { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
        ) model.unavailable()
    }

    private fun tryLaunch(action: () -> Unit): Boolean = try {
        action()
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}

private enum class Tab(val title: Int, val icon: ImageVector) {
    Home(R.string.home, Icons.Default.Home),
    Files(R.string.files, Icons.AutoMirrored.Filled.List),
    Favorites(R.string.favorites, Icons.Default.Star),
    Settings(R.string.settings, Icons.Default.Settings)
}

@Composable
private fun Shell(state: ScreenState, model: FilesViewModel, browser: BrowserModel, allow: () -> Unit, pickVolume: (StorageVolume) -> Unit, pick: () -> Unit) {
    val interrupted by browser.interrupted.collectAsStateWithLifecycle()
    if (interrupted) AlertDialog(
        onDismissRequest = { browser.acknowledgeInterruption() },
        title = { Text(stringResource(R.string.transfer_interrupted)) },
        text = { Text(stringResource(R.string.check_transfer)) },
        confirmButton = {
            TextButton({ browser.acknowledgeInterruption() }) { Text(stringResource(android.R.string.ok)) }
        }
    )
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    var binOpen by rememberSaveable { mutableStateOf(false) }
    var customizing by rememberSaveable { mutableStateOf(false) }
    val access = state.access
    val ready = access != null && (access.full || access.restricted)
    var origin by rememberSaveable { mutableStateOf(Tab.Home) }
    var settling by remember { mutableStateOf(false) }
    fun leaveFiles() {
        settling = true
        tab = origin
    }
    LaunchedEffect(settling, tab) {
        if (settling) {
            kotlinx.coroutines.delay(500)
            settling = false
        }
    }
    BackHandler(binOpen || tab != Tab.Home || settling) {
        when {
            binOpen -> binOpen = false
            customizing -> customizing = false
            tab == Tab.Files && ready -> browser.back(::leaveFiles)
            !settling -> tab = Tab.Home
        }
    }
    Scaffold(bottomBar = {
        val transfer by browser.transfers.state.collectAsStateWithLifecycle()
        if (tab == Tab.Files && transfer.choosing) return@Scaffold
        val files by browser.state.collectAsStateWithLifecycle()
        if (ready && tab == Tab.Files && !binOpen && files.selected.size > 1 && (access?.full == true || access?.tree != null)) {
            SelectionBar(browser, files)
        } else if (ready) NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
            Tab.entries.forEach { item ->
                val largeText = LocalDensity.current.fontScale > 1.45f
                NavigationBarItem(tab == item, { binOpen = false
                    customizing = false
                    if (item == Tab.Files && tab != Tab.Files) {
                        origin = Tab.Home
                        browser.fromFilesTab()
                    }
                    tab = item },
                    icon = { Icon(item.icon, if (largeText) stringResource(item.title) else null) },
                    label = if (largeText) null else { { Text(stringResource(item.title)) } },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer))
            }
        }
    }) { insets ->
        if (binOpen && access?.full == true) {
            Box(Modifier.padding(insets)) { TrashPanel(browser.trash) { binOpen = false } }
            return@Scaffold
        }
        if (tab == Tab.Files && access != null && (access.full || access.tree != null)) {
            Box(Modifier.padding(insets)) {
                Browser(browser, access, { tab = Tab.Settings }, ::leaveFiles)
            }
            return@Scaffold
        }
        if (ready && (tab == Tab.Home || tab == Tab.Favorites)) {
            Box(Modifier.padding(insets)) {
                LibraryScreen(browser, access, tab == Tab.Favorites, { origin = tab; tab = Tab.Files },
                    { tab = Tab.Settings }, openTrash = { binOpen = true }) {
                        val accessJob = model.refresh()
                        browser.refreshStorage().join()
                        accessJob.join()
                    }
            }
            return@Scaffold
        }
        key(tab, ready, customizing) {
            Column(Modifier.padding(insets).fillMaxSize().verticalScroll(rememberScrollState())
                .padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (customizing) IconButton({ customizing = false }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back))
                    }
                    val title = if (customizing) R.string.appearance else if (!ready) R.string.app_name else tab.title
                    Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                    if (ready && !customizing) RefreshMenu { model.refresh() }
                }
                if (state.error != null) {
                    Text(stringResource(R.string.error), color = MaterialTheme.colorScheme.error)
                    Button({ model.refresh() }) { Text(stringResource(R.string.retry)) }
                    if (access == null) OutlinedButton(pick) { Text(stringResource(R.string.folder)) }
                } else if (access == null) {
                    CircularProgressIndicator()
                } else if (!ready) {
                    Text(stringResource(R.string.intro))
                    Button(allow) { Text(stringResource(R.string.allow)) }
                    OutlinedButton({ model.restrict() }) { Text(stringResource(R.string.limited)) }
                } else if (customizing) {
                    Customization(browser, access.showHidden) { model.hidden(it) }
                } else {
                    if (tab == Tab.Settings) {
                        SettingsGroup(R.string.settings_app) {
                            AppearanceRow { customizing = true }
                        }
                    }
                    val volumes by model.removable.collectAsStateWithLifecycle()
                    SettingsGroup(R.string.access) {
                        SettingsRow(R.drawable.pref_access,
                            stringResource(if (access.full) R.string.manage else R.string.allow),
                            stringResource(if (access.full) R.string.full else R.string.restricted), onClick = allow)
                        SettingsDivider()
                        SettingsRow(R.drawable.pref_folder, stringResource(R.string.folder),
                            when {
                                access.missing -> stringResource(R.string.missing)
                                access.folder != null -> stringResource(R.string.selected_folder, access.folder)
                                else -> stringResource(R.string.folder_hint)
                            }, error = access.missing, onClick = pick)
                    }
                    if (volumes.isNotEmpty()) {
                        SettingsGroup(R.string.removable_storage) {
                            volumes.forEachIndexed { index, (name, volume) ->
                                if (index > 0) SettingsDivider()
                                SettingsRow(R.drawable.pref_folder, name, stringResource(R.string.removable_hint)) {
                                    pickVolume(volume)
                                }
                            }
                        }
                    }
                    if (tab == Tab.Settings) SettingsTransfer(browser) { model.refresh() }
                }
            }
        }
    }
}

@Composable
private fun RefreshMenu(refresh: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.options)) }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.refresh)) }, onClick = {
                open = false
                refresh()
            })
        }
    }
}