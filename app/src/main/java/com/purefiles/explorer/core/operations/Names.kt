package com.purefiles.explorer.core.operations

import java.io.File
import java.nio.file.Files

fun validName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." &&
        name.none { it.isISOControl() || it in "/\\:*?\"<>|" } &&
        !name.endsWith(' ') && !name.endsWith('.') && name.toByteArray().size <= 255

fun createNew(parent: File, name: String, directory: Boolean) {
    require(validName(name))
    val target = parent.toPath().resolve(name)
    if (directory) Files.createDirectory(target) else Files.createFile(target)
}