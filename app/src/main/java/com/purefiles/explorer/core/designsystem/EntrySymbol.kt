package com.purefiles.explorer.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.purefiles.explorer.R

private val pictures = intArrayOf(R.drawable.photo, R.drawable.video, R.drawable.music,
    R.drawable.paper, R.drawable.download, R.drawable.apk, R.drawable.archive)

@Composable
internal fun EntrySymbol(name: String, directory: Boolean, mime: String?, grid: Boolean = false) {
    val type = remember(name, directory, mime) {
        when {
            directory -> -1
            mime?.startsWith("image/") == true -> 0
            mime?.startsWith("video/") == true -> 1
            mime?.startsWith("audio/") == true -> 2
            else -> when (name.substringAfterLast('.', "").lowercase()) {
                "jpg", "jpeg", "png", "webp", "heic", "gif" -> 0
                "mp4", "webm", "mkv", "avi", "mov" -> 1
                "mp3", "m4a", "flac", "wav", "aac", "ogg", "opus" -> 2
                "apk" -> 5
                "zip", "rar", "7z", "gz", "gzip", "jar", "tar", "xz" -> 6
                "pdf", "doc", "docx", "txt", "md", "xml", "json", "csv", "odt", "xls", "xlsx", "ppt", "pptx" -> 3
                else -> -2
            }
        }
    }
    val color = when (type) {
        -1 -> MaterialTheme.colorScheme.primary
        -2 -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> categoryColor(type)
    }
    val size = if (grid) 56.dp else if (LocalAppearance.current.large) 48.dp else 40.dp
    Box(Modifier.size(size).background(color.copy(alpha = .11f), RoundedCornerShape(13.dp)),
        contentAlignment = Alignment.Center) {
        Icon(painterResource(if (directory) R.drawable.dir else pictures.getOrNull(type) ?: R.drawable.doc), null,
            Modifier.size(size * .60f), tint = color)
    }
}
