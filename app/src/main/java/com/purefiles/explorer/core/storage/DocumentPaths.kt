package com.purefiles.explorer.core.storage

import com.purefiles.explorer.core.operations.validName
import java.io.File
import java.io.FileNotFoundException
import java.nio.file.Files

/** Only relative paths below the designated public directory. Never accept a URI or absolute path. */
internal class DocumentPaths(private val root: File) {
    fun resolve(relative: String): File {
        if (relative.length > 4096 || root.canonicalFile != root || !root.isDirectory || !root.canRead())
            throw FileNotFoundException()
        if (relative.isEmpty()) return root
        var file = root
        for (part in relative.split('/')) {
            if (!validName(part) || part.startsWith('.') || part.equals("Android", true) ||
                part.any { it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) throw FileNotFoundException()
            file = file.resolve(part)
            if (Files.isSymbolicLink(file.toPath())) throw FileNotFoundException()
        }
        if (file.canonicalFile != file || !file.canRead() || !(file.isFile || file.isDirectory))
            throw FileNotFoundException()
        return file
    }
}
