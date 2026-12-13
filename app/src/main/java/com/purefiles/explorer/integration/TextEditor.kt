package com.purefiles.explorer.integration

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.shape.RoundedCornerShape
import com.purefiles.explorer.core.designsystem.ViewerHeader
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.rememberViewerControls

@Composable
internal fun TextEditor(state: IncomingState, edit: (String) -> Unit, save: () -> Unit, close: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val controls = rememberViewerControls(!state.writing && !confirm, state.notice)
    val exit = {
        if (!state.writing) {
            if (state.draft != state.baseline) confirm = true else close()
        }
    }
    BackHandler { exit() }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.discard_prompt)) },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.discard_edits)) } },
        dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.cancel)) } }
    )
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().then(controls.input).padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (controls.visible) ViewerHeader(state.files.single().name, exit, enabled = !state.writing)
            val text = state.draft ?: requireNotNull(state.preview?.text)
            // Keep large drafts in the ViewModel, out of the activity saved-state Bundle.
            CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                Box(Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp)) {
                    if (text.isEmpty() && state.draft == null) Text(stringResource(R.string.empty_text))
                    BasicTextField(text, { controls.interact(); edit(it) }, Modifier.fillMaxSize(),
                        readOnly = state.draft == null || state.writing,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            color = MaterialTheme.colorScheme.onBackground, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
                }
            }
            if (controls.visible) {
                Surface(shape = RoundedCornerShape(20.dp)) {
                    Row(Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        val dirty = state.draft != state.baseline
                        Text(state.notice?.let { stringResource(it) } ?: if (dirty) stringResource(R.string.unsaved_changes)
                            else stringResource(R.string.char_count, text.length),
                            Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.bodySmall,
                            color = if (dirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        if (state.writing) CircularProgressIndicator(Modifier.size(24.dp))
                        else Button({ if (state.draft == null) edit(text) else save() },
                            contentPadding = PaddingValues(horizontal = 14.dp), modifier = Modifier.heightIn(min = 48.dp)) {
                            Icon(if (state.draft == null) Icons.Default.Edit else Icons.Default.Check, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(if (state.draft == null) R.string.edit_text_file else R.string.save_copy))
                        }
                    }
                }
            }
        }
    }
}
