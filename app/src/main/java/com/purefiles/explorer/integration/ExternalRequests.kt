package com.purefiles.explorer.integration

import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat
import com.purefiles.explorer.core.model.FileRef
import com.purefiles.explorer.core.operations.validName

const val MAX_ATTACHMENTS = 100
const val DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
const val ODT = "application/vnd.oasis.opendocument.text"
internal val sourceTypes = setOf("text/csv", "text/comma-separated-values", "text/markdown", "application/json", "application/xml", "text/xml")
private val genericTypes = setOf("application/octet-stream", "application/mp4", "audio/*", "video/*", "*/*")
private val mp3Aliases = setOf("audio/mp3", "audio/x-mp3", "audio/x-mpeg")
val mediaViewTypes = setOf("audio/mpeg", "audio/mp3", "audio/x-mp3", "video/mp4", "audio/mp4")
fun resolvedType(name: String, raw: String?): String? {
    val type = raw?.substringBefore(';')?.trim()?.lowercase()
    if (type == "text/comma-separated-values") return "text/csv"
    if (type == "text/xml") return "application/xml"
    if (type in mp3Aliases) return "audio/mpeg"
    val extension = name.substringAfterLast('.', "").lowercase()
    if (type == "application/zip" && extension == "odt") return ODT
    if (type == "application/zip" && extension == "docx") return DOCX
    if (!type.isNullOrEmpty() && type !in genericTypes) return type
    return when (extension) {
        "mp3" -> "audio/mpeg"
        "mp4" -> "video/mp4"
        "m4a" -> "audio/mp4"
        "pdf" -> "application/pdf"
        "docx" -> DOCX
        "odt" -> ODT
        "csv" -> "text/csv"
        "md", "markdown" -> "text/markdown"
        "json" -> "application/json"
        "xml" -> "application/xml"
        else -> type
    }
}

val previewTypes = sourceTypes + setOf(ODT, DOCX, "application/pdf", "application/zip", "text/plain", "image/jpeg", "image/png", "image/webp")
private val mimePattern = Regex("[a-z0-9!#$&^_.+-]+/(?:[a-z0-9!#$&^_.+-]+|\\*)")

fun mimeType(raw: String?): String {
    val type = requireNotNull(raw).substringBefore(';').trim().lowercase()
    require(type == "*/*" || mimePattern.matches(type))
    return type
}

fun accepts(pattern: String, actual: String) = pattern == "*/*" || pattern == actual ||
    (pattern.endsWith("/*") && actual.startsWith(pattern.dropLast(1)))

fun importName(raw: String?, fallback: String): String {
    val clean = raw?.trim()?.replace(Regex("[\u202A-\u202E\u2066-\u2069]"), "")
    return clean?.takeIf { validName(it) && !it.startsWith('.') && it.toByteArray().size <= 220 } ?: fallback
}

fun externalSource(uri: Uri, ownAuthority: String): FileRef.Content {
    require(uri.isHierarchical && uri.userInfo == null && uri.fragment == null)
    require(uri.authority == uri.encodedAuthority && !uri.authority.equals(ownAuthority, true))
    require(!uri.path.isNullOrBlank() && uri.pathSegments.none { it == ".." })
    return FileRef.Content(uri)
}

data class PickFilter(val type: String, val extra: List<String>, val multiple: Boolean) {
    fun matches(actual: String) = accepts(type, actual) && (extra.isEmpty() || extra.any { accepts(it, actual) })

    companion object {
        fun parse(intent: Intent): PickFilter {
            require(intent.action == Intent.ACTION_GET_CONTENT)
            val types = intent.getStringArrayExtra(Intent.EXTRA_MIME_TYPES).orEmpty()
            require(types.size <= MAX_ATTACHMENTS)
            return PickFilter(mimeType(intent.type), types.map(::mimeType),
                intent.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false))
        }
    }
}

fun Intent.attachments(): List<Uri> {
    val streams = when (action) {
        Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java))
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        else -> emptyList()
    }
    val uris = streams.ifEmpty {
        val clip = clipData
        if (clip == null) listOfNotNull(data) else {
            require(clip.itemCount in 1..MAX_ATTACHMENTS)
            List(clip.itemCount) { requireNotNull(clip.getItemAt(it).uri) }
        }
    }
    require(uris.size in 1..MAX_ATTACHMENTS)
    if (action == Intent.ACTION_SEND) require(uris.size == 1)
    return uris.distinct()
}

data class Attachment(val uri: Uri, val mime: String)

fun List<Attachment>.readIntent(action: String? = null): Intent {
    require(size in 1..MAX_ATTACHMENTS && all { it.uri.scheme == "content" })
    val items = ArrayList(map { it.uri })
    val common = if (all { it.mime == first().mime }) first().mime else "*/*"
    val clip = ClipData("PureFiles", map { it.mime }.distinct().toTypedArray(), ClipData.Item(items.first()))
    items.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
    return Intent().also { intent ->
        intent.action = action
        intent.clipData = clip
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        when (action) {
            Intent.ACTION_SEND -> intent.setType(common).putExtra(Intent.EXTRA_STREAM, items.first())
            Intent.ACTION_SEND_MULTIPLE -> intent.setType(common).putParcelableArrayListExtra(Intent.EXTRA_STREAM, items)
            else -> if (size == 1) intent.setDataAndType(items.first(), common)
        }
    }
}

data class Outgoing(val files: List<Attachment>, val share: Boolean, val internal: Boolean = false) {
    fun chooser(context: Context): Intent {
        val action = when {
            !share -> Intent.ACTION_VIEW
            files.size == 1 -> Intent.ACTION_SEND
            else -> Intent.ACTION_SEND_MULTIPLE
        }
        if (internal) return files.readIntent(Intent.ACTION_VIEW).setClass(context, LocalViewerActivity::class.java)
        val excluded = if (share) ImportActivity::class.java else ViewerActivity::class.java
        return Intent.createChooser(files.readIntent(action), null).putExtra(
            Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(ComponentName(context, excluded)))
    }
}