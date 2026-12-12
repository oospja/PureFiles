package com.purefiles.explorer.feature.settings

import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.*
import com.purefiles.explorer.data.Appearance
import com.purefiles.explorer.feature.browser.BrowserModel
import com.purefiles.explorer.feature.home.StorageCard

@Composable
private fun Toggle(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Switch, onValueChange = change)
        .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, null)
    }
}

@Composable
private fun Group(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

fun parseHex(value: String): Int? = value.removePrefix("#").takeIf {
    it.matches(Regex("[0-9a-fA-F]{6}"))
}?.toInt(16)

@Composable
fun Customization(browser: BrowserModel, hidden: Boolean, changeHidden: (Boolean) -> Unit) {
    val library by browser.library.collectAsStateWithLifecycle()
    val disk by browser.storage.collectAsStateWithLifecycle()
    val style = library.style
    var reset by rememberSaveable { mutableStateOf(false) }
    var editing by rememberSaveable { mutableStateOf(false) }
    var hex by rememberSaveable { mutableStateOf("") }
    val modes = stringArrayResource(R.array.modes)
    val names = stringArrayResource(R.array.accents)
    Group(R.string.mode) {
        var menu by remember { mutableStateOf(false) }
        Box {
            OutlinedButton({ menu = true }) { Text(modes[style.mode]) }
            DropdownMenu(menu, { menu = false }) {
                modes.forEachIndexed { index, name ->
                    DropdownMenuItem({ Text(name) }, { menu = false; browser.style(style.copy(mode = index)) })
                }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) Toggle(R.string.dynamic_color, style.dynamic) {
            browser.style(style.copy(dynamic = it))
        }
    }
    Group(R.string.accent) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val labelWidth = 88.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
            val columns = (maxWidth / labelWidth).toInt().coerceIn(1, 3)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                accents.indices.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { index ->
                            val rgb = accents[index]
                            val active = !style.dynamic && style.rgb == rgb
                            Column(
                                Modifier.weight(1f).clip(MaterialTheme.shapes.small)
                                    .semantics { selected = active }
                                    .clickable {
                                        editing = false
                                        browser.style(style.copy(rgb = rgb, dynamic = false))
                                    }.padding(vertical = 6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(Modifier.size(38.dp).background(color(rgb), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    if (active) Icon(Icons.Default.Check, null, tint = Color.Black)
                                }
                                Text(names[index], style = MaterialTheme.typography.labelSmall,
                                    textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }
        TextButton({
            hex = "#%06X".format(style.rgb)
            editing = true
        }) { Text(stringResource(R.string.custom)) }
        if (editing) {
            val value = parseHex(hex)
            OutlinedTextField(hex, { hex = it }, label = { Text(stringResource(R.string.hex_field)) },
                singleLine = true, isError = value == null)
            if (value == null) Text(stringResource(R.string.invalid_hex), color = MaterialTheme.colorScheme.error)
            val rgb = value ?: style.rgb
            listOf(16, 8, 0).forEachIndexed { index, shift ->
                val channel = (rgb shr shift) and 255
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("RGB"[index] + " " + channel, Modifier.width(64.dp))
                    Slider(channel.toFloat(), {
                        val updated = (rgb and (255 shl shift).inv()) or (it.toInt() shl shift)
                        hex = "#%06X".format(updated)
                    }, valueRange = 0f..255f)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                Button({
                    browser.style(style.copy(rgb = rgb, dynamic = false))
                    editing = false
                }, enabled = value != null) { Text(stringResource(R.string.apply_color)) }
                TextButton({ editing = false }) { Text(stringResource(R.string.cancel)) }
            }
        }
    }
    Group(R.string.icons) {
        Toggle(R.string.colored, style.colorful) { browser.style(style.copy(colorful = it)) }
        Toggle(R.string.large_icons, style.large) { browser.style(style.copy(large = it)) }
    }
    Group(R.string.display) {
        Toggle(R.string.compact, style.compact) { browser.style(style.copy(compact = it)) }
        Toggle(R.string.grid_view, library.grid) { browser.setGrid(it) }
        Toggle(R.string.hidden, hidden, changeHidden)
        Toggle(R.string.motion, style.motion) { browser.style(style.copy(motion = it)) }
    }
    val preview = if (editing) style.copy(rgb = parseHex(hex) ?: style.rgb, dynamic = false) else style
    PureFilesTheme(preview) {
        Group(R.string.preview) {
            Text(stringResource(R.string.search_home), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            StorageCard(disk, null)
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.video), null, Modifier.size(if (style.large) 36.dp else 24.dp),
                    tint = categoryColor(1))
                Text(stringArrayResource(R.array.categories)[1], Modifier.padding(start = 10.dp))
            }
            disk?.folders?.firstOrNull()?.let { folder ->
                Row(Modifier.heightIn(min = if (style.compact) 48.dp else 62.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(painterResource(R.drawable.dir), null, Modifier.size(if (style.large) 36.dp else 28.dp),
                        tint = MaterialTheme.colorScheme.primary)
                    Text(folder.name, Modifier.padding(start = 10.dp))
                }
            }
        }
    }
    Toggle(R.string.background_tint, style.tinted) { browser.style(style.copy(tinted = it)) }
    OutlinedButton({ reset = true }) { Text(stringResource(R.string.reset_style)) }
    if (reset) AlertDialog(onDismissRequest = { reset = false },
        text = { Text(stringResource(R.string.reset_confirm)) },
        confirmButton = { TextButton({
            browser.style(Appearance())
            browser.setGrid(false)
            reset = false
            editing = false
        }) { Text(stringResource(R.string.reset_style)) } },
        dismissButton = { TextButton({ reset = false }) { Text(stringResource(R.string.cancel)) } })
}