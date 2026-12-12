package com.purefiles.explorer.app

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.purefiles.explorer.data.*
import com.purefiles.explorer.core.model.Failure
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

data class ScreenState(val access: Access? = null, val error: Failure? = null)

class FilesViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = AccessRepository(application)
    private val lock = Mutex()
    private val current = MutableStateFlow(ScreenState())
    val state = current.asStateFlow()
    val removable = repository.removable.catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun refresh() = update {}
    fun restrict() = update { repository.restrict() }
    fun select(uri: Uri) = update { repository.select(uri) }
    fun hidden(value: Boolean) = update { repository.setHidden(value) }
    fun unavailable() { current.update { it.copy(error = Failure.UNAVAILABLE) } }

    private fun update(action: suspend () -> Unit) = viewModelScope.launch {
        lock.withLock {
            try {
                action()
                current.value = ScreenState(repository.read())
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val failure = when (error) {
                    is SecurityException -> Failure.ACCESS
                    is java.io.IOException -> Failure.IO
                    else -> Failure.UNAVAILABLE
                }
                current.value = ScreenState(error = failure)
            }
        }
    }
}