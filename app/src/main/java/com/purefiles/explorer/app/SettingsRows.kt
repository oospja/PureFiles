package com.purefiles.explorer.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R
import com.purefiles.explorer.core.designsystem.*

@Composable
internal fun SettingsGroup(title: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), Modifier.padding(start = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
            Column(content = content)
        }
    }
}

@Composable
internal fun SettingsDivider() {
    HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.09f))
}

@Composable
internal fun AppearanceRow(onClick: () -> Unit) {
    val style = LocalAppearance.current
    val accent = if (style.dynamic && android.os.Build.VERSION.SDK_INT >= 31) {
        stringResource(R.string.dynamic_color)
    } else {
        stringArrayResource(R.array.accents).getOrNull(accents.indexOf(style.rgb))
            ?: "#%06X".format(style.rgb)
    }
    SettingsRow(R.drawable.pref_palette, stringResource(R.string.appearance),
        stringArrayResource(R.array.modes)[style.mode] + " · " + accent, onClick = onClick)
}

@Composable
internal fun SettingsRow(icon: Int, title: String, detail: String? = null,
                        error: Boolean = false, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
        .heightIn(min = if (detail == null) 58.dp else 74.dp)
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(colors.primary.copy(alpha = .10f), RoundedCornerShape(13.dp)),
            contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(23.dp), tint = colors.primary)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodyMedium,
                color = if (error) colors.error else colors.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.pref_next), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
    }
}
