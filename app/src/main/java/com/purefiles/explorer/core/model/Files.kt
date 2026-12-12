package com.purefiles.explorer.core.model

import android.net.Uri

sealed interface FileRef {
    data class Local(val path: String) : FileRef {
        init { require(path.startsWith('/') && ".." !in path.split('/') && '\u0000' !in path) }
    }
    data class Content(val uri: Uri) : FileRef {
        init { require(uri.scheme == "content" && !uri.authority.isNullOrBlank()) }
    }
}

enum class Capability { READ, WRITE, RENAME, DELETE, CREATE }
data class FileEntry(
    val ref: FileRef, val name: String, val directory: Boolean, val mime: String?,
    val size: Long?, val modified: Long?, val capabilities: Set<Capability>
)

enum class Conflict { ASK, SKIP, REPLACE, KEEP_BOTH }
enum class Status { QUEUED, RUNNING, CANCELLED, FAILED, COMPLETE }
enum class Failure { ACCESS, UNAVAILABLE, IO, NO_SPACE, EXISTS, INVALID, CHANGED }

data class OperationTask(
    val id: String, val sources: List<FileRef>, val destination: FileRef?,
    val processed: Long = 0, val total: Long? = null,
    val status: Status = Status.QUEUED, val errors: List<Failure> = emptyList(),
    val conflict: Conflict = Conflict.ASK
)