package com.purefiles.explorer.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.purefiles.explorer.R
import com.purefiles.explorer.feature.browser.BrowserModel

@Composable
internal fun SettingsTransfer(browser: BrowserModel, refresh: () -> Unit) {
    var pending by rememberSaveable { mutableStateOf<Uri?>(null) }
    val message by browser.settingsMessage.collectAsStateWithLifecycle()
    val export = rememberLauncherForActivityResult(CreateDocument("text/plain")) {
        if (it != null) browser.transferSettings(it, false, refresh)
    }
    val restore = rememberLauncherForActivityResult(OpenDocument()) { pending = it }
    SettingsGroup(R.string.settings_transfer) {
        SettingsRow(R.drawable.pref_export, stringResource(R.string.settings_export), stringResource(R.string.export_detail)) {
            export.launch("PureFiles-settings.txt")
        }
        SettingsDivider()
        SettingsRow(R.drawable.pref_import, stringResource(R.string.settings_import), stringResource(R.string.import_detail)) {
            restore.launch(arrayOf("text/plain", "application/octet-stream"))
        }
    }
    pending?.let { uri ->
        AlertDialog(onDismissRequest = { pending = null },
            text = { Text(stringResource(R.string.settings_replace)) },
            confirmButton = { TextButton({
                pending = null
                browser.transferSettings(uri, true, refresh)
            }) { Text(stringResource(R.string.settings_import)) } },
            dismissButton = { TextButton({ pending = null }) { Text(stringResource(R.string.cancel)) } })
    }
    message?.let {
        AlertDialog(onDismissRequest = browser::clearSettingsMessage,
            text = { Text(stringResource(it)) },
            confirmButton = { TextButton(browser::clearSettingsMessage) { Text(stringResource(android.R.string.ok)) } })
    }
}
