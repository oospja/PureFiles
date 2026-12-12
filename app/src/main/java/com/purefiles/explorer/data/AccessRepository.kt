package com.purefiles.explorer.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import android.provider.DocumentsContract
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import com.purefiles.explorer.core.model.FileRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

internal val Context.settings by preferencesDataStore("settings")
private val orderKey = stringPreferencesKey("order")
private val descendingKey = booleanPreferencesKey("descending")
private val gridKey = booleanPreferencesKey("grid")
private val limited = booleanPreferencesKey("limited")
private val hidden = booleanPreferencesKey("hidden")
private val tree = stringPreferencesKey("tree")

data class Access(
    val full: Boolean, val restricted: Boolean, val showHidden: Boolean,
    val folder: String?, val tree: Uri?, val missing: Boolean
)

class AccessRepository(private val context: Context) {
    private val storage = context.getSystemService(StorageManager::class.java)

    val removable = callbackFlow {
        val callback = object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) {
                if (volume.isRemovable) trySend(Unit)
            }
        }
        storage.registerStorageVolumeCallback(context.mainExecutor, callback)
        trySend(Unit)
        awaitClose { storage.unregisterStorageVolumeCallback(callback) }
    }.conflate().map {
        storage.storageVolumes.filter { it.isRemovable &&
            (it.state == Environment.MEDIA_MOUNTED || it.state == Environment.MEDIA_MOUNTED_READ_ONLY)
        }.map { volume -> volume.getDescription(context) to volume }
    }.flowOn(Dispatchers.IO)

    private val resolver = context.contentResolver

    suspend fun read() = withContext(Dispatchers.IO) {
        val prefs = context.settings.data.first()
        val uri = prefs[tree]?.let(Uri::parse)
        val name = uri?.let { folderName(it) }
        Access(Environment.isExternalStorageManager(), prefs[limited] == true,
            prefs[hidden] == true, name, uri.takeIf { name != null }, uri != null && name == null)
    }

    private fun folderName(uri: Uri): String? {
        if (resolver.persistedUriPermissions.none { it.uri == uri && it.isReadPermission }) return null
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
        return resolver.query(root, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
            null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }

    suspend fun layout(): Triple<String?, Boolean, Boolean> {
        val prefs = context.settings.data.first()
        return Triple(prefs[orderKey], prefs[descendingKey] == true, prefs[gridKey] == true)
    }

    suspend fun layout(order: String, descending: Boolean, grid: Boolean) {
        context.settings.edit {
            it[orderKey] = order
            it[descendingKey] = descending
            it[gridKey] = grid
        }
    }

    internal suspend fun transferSettings(uri: Uri, restore: Boolean): PortableSettings = withContext(Dispatchers.IO) {
        require(uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
            !uri.authority.orEmpty().startsWith(context.packageName + "."))
        if (restore) {
            val saved = requireNotNull(resolver.openInputStream(uri)).use(PortableSettings::read)
            context.settings.edit {
                it[styleKey] = encodeAppearance(saved.style)
                it[orderKey] = saved.order
                it[descendingKey] = saved.descending
                it[gridKey] = saved.grid
                it[hidden] = saved.hidden
            }
            saved
        } else {
            val prefs = context.settings.data.first()
            val saved = PortableSettings(readAppearance(prefs), prefs[orderKey] ?: "NAME",
                prefs[descendingKey] == true, prefs[gridKey] == true, prefs[hidden] == true)
            requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(saved.encode().toByteArray()) }
            saved
        }
    }

    suspend fun restrict() { context.settings.edit { it[limited] = true } }
    suspend fun setHidden(value: Boolean) { context.settings.edit { it[hidden] = value } }

    suspend fun select(uri: Uri) = withContext(Dispatchers.IO) {
        FileRef.Content(uri)
        require(uri.authority != context.packageName + ".documents" && DocumentsContract.isTreeUri(uri))
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val old = context.settings.data.first()[tree]?.let(Uri::parse)
        val existing = resolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission }
        resolver.takePersistableUriPermission(uri, flags)
        try {
            requireNotNull(folderName(uri))
            context.settings.edit {
                it[tree] = uri.toString()
                it[limited] = true
            }
        } catch (error: Exception) {
            if (!existing) release(uri)
            throw error
        }
        if (old != null && old != uri) release(old)
    }

    private fun release(uri: Uri) {
        try {
            resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {
            // The provider may already have revoked this grant.
        }
    }
}