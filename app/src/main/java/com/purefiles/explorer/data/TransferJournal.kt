package com.purefiles.explorer.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

// Entries contain only random identifiers. A dead process cannot clear its own marker.
internal class TransferJournal(private val context: Context) {
    private companion object {
        val key = stringSetPreferencesKey("active_transfers")
        val session = UUID.randomUUID().toString() + ":"
    }

    val interrupted = context.settings.data.map { prefs ->
        prefs[key].orEmpty().any { !it.startsWith(session) }
    }

    suspend fun acknowledge() {
        context.settings.edit { prefs ->
            prefs[key] = prefs[key].orEmpty().filter { it.startsWith(session) }.toSet()
        }
    }

    suspend fun <T> track(block: suspend () -> T): T {
        val id = session + UUID.randomUUID()
        context.settings.edit { it[key] = it[key].orEmpty() + id }
        try {
            return block()
        } finally {
            withContext(NonCancellable) {
                try {
                    context.settings.edit { prefs ->
                        val remaining = prefs[key].orEmpty() - id
                        if (remaining.isEmpty()) prefs.remove(key) else prefs[key] = remaining
                    }
                } catch (_: java.io.IOException) {
                    // A stale warning on next launch is safer than hiding the transfer result.
                }
            }
        }
    }
}
