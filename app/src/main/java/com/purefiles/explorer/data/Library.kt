package com.purefiles.explorer.data

import android.content.Context
import androidx.core.net.toUri
import android.os.Environment
import android.os.StatFs
import androidx.datastore.preferences.core.*
import com.purefiles.explorer.core.model.*
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.json.JSONArray

enum class Category { PHOTO, VIDEO, MUSIC, DOCUMENT, DOWNLOAD, APK, ARCHIVE }

private val documentExtensions = setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "rtf", "epub", "csv", "md", "markdown", "json", "xml", "txt")

private val archiveExtensions = setOf("zip", "rar", "7z", "tar", "jar", "gzip", "gz", "bz2", "xz")

fun Category.matches(item: FileEntry): Boolean {
    if (item.directory) return false
    fun extension() = item.name.substringAfterLast('.', "").lowercase()
    return when (this) {
        Category.PHOTO -> item.mime?.startsWith("image/") == true
        Category.VIDEO -> item.mime?.startsWith("video/") == true
        Category.MUSIC -> item.mime?.startsWith("audio/") == true
        Category.DOCUMENT -> item.mime?.startsWith("text/") == true ||
            extension() in documentExtensions
        Category.DOWNLOAD -> (item.ref as? FileRef.Local)?.path?.contains("/Download/", true) == true
        Category.APK -> extension() == "apk"
        Category.ARCHIVE -> extension() in archiveExtensions
    }
}

data class Appearance(
    val mode: Int = 0, val rgb: Int = 0xA6E87A, val colorful: Boolean = true,
    val large: Boolean = false, val compact: Boolean = false, val motion: Boolean = true,
    val tinted: Boolean = false, val dynamic: Boolean = false,
)

data class Bookmark(val ref: FileRef, val name: String, val directory: Boolean, val mime: String?)
data class LibraryState(
    val style: Appearance = Appearance(),
    val favorites: List<Bookmark> = emptyList(),
    val recent: List<Bookmark> = emptyList(),
    val grid: Boolean = false,
    val error: Boolean = false,
)
data class Storage(val total: Long, val free: Long, val folders: List<File>,
                   val modified: Map<String, Long> = emptyMap())

internal val styleKey = stringPreferencesKey("appearance")
private val pins = stringPreferencesKey("pins")
private val history = stringPreferencesKey("history")
private val layout = booleanPreferencesKey("grid")

private fun records(raw: String?): List<Bookmark> {
    val array = JSONArray(raw ?: "[]")
    return List(array.length()) { index ->
        val item = array.getJSONArray(index)
        val value = item.getString(0)
        val ref = if (value.startsWith('/')) FileRef.Local(value) else FileRef.Content(value.toUri())
        Bookmark(ref, item.getString(1), item.getBoolean(2), item.getString(3).ifBlank { null })
    }
}

internal fun readAppearance(prefs: androidx.datastore.preferences.core.Preferences): Appearance {
    val a = JSONArray(prefs[styleKey] ?: "[]")
    return Appearance(a.optInt(0,0).coerceIn(0,3), a.optInt(1,0xA6E87A) and 0xffffff,
        a.optBoolean(2,true), a.optBoolean(3), a.optBoolean(4), a.optBoolean(5,true),
        a.optBoolean(6), a.optBoolean(7))
}

internal fun encodeAppearance(a: Appearance) = JSONArray().put(a.mode).put(a.rgb).put(a.colorful)
    .put(a.large).put(a.compact).put(a.motion).put(a.tinted).put(a.dynamic).toString()

class Library(private val context: Context) {
    val state = context.settings.data.map { prefs ->
        val style = readAppearance(prefs)
        LibraryState(style, records(prefs[pins]), records(prefs[history]), prefs[layout] == true)
    }.flowOn(Dispatchers.IO).catch { emit(LibraryState(error = true)) }

    suspend fun storage() = withContext(Dispatchers.IO) {
        val root = Environment.getExternalStorageDirectory()
        val stat = StatFs(root.path)
        val folders = if (Environment.isExternalStorageManager()) {
            listOf("DCIM","Download","Documents","Music","Pictures","Movies").map { File(root, it) }
                .filter { it.isDirectory && it.canRead() && it.canonicalFile == it }
        } else emptyList()
        Storage(stat.totalBytes, stat.availableBytes, folders, folders.associate { it.path to it.lastModified() })
    }

    suspend fun style(a: Appearance) {
        context.settings.edit { it[styleKey] = encodeAppearance(a) }
    }

    suspend fun grid(enabled: Boolean) { context.settings.edit { it[layout] = enabled } }
    suspend fun clearRecent() { context.settings.edit { it.remove(history) } }

    suspend fun record(item: Bookmark, favorite: Boolean) = withContext(Dispatchers.IO) {
        val key = if (favorite) pins else history
        context.settings.edit { prefs ->
            val list = records(prefs[key]).toMutableList()
            val found = list.removeAll { it.ref == item.ref }
            if (!favorite || !found) list.add(0, item)
            val array = JSONArray()
            for (row in if (favorite) list else list.take(100)) {
                val path = when (val ref = row.ref) {
                    is FileRef.Local -> ref.path
                    is FileRef.Content -> ref.uri.toString()
                }
                array.put(JSONArray().put(path).put(row.name).put(row.directory).put(row.mime.orEmpty()))
            }
            prefs[key] = array.toString()
        }
    }
}