package com.purefiles.explorer.data

import java.io.InputStream

internal data class PortableSettings(
    val style: Appearance, val order: String, val descending: Boolean,
    val grid: Boolean, val hidden: Boolean
) {
    fun encode(): String = with(style) {
        listOf("PureFiles/1", mode, rgb, colorful, large, compact, motion, tinted, dynamic,
            order, descending, grid, hidden).joinToString("\n", postfix = "\n")
    }

    companion object {
        fun read(input: InputStream): PortableSettings {
            val bytes = ByteArray(513)
            var size = 0
            while (size < bytes.size) {
                val n = input.read(bytes, size, bytes.size - size)
                if (n < 0) break
                require(n > 0)
                size += n
            }
            require(size <= 512)
            val fields = bytes.decodeToString(0, size, throwOnInvalidSequence = true)
                .removeSuffix("\n").lines()
            require(fields.size == 13 && fields.first() == "PureFiles/1")
            fun flag(index: Int) = fields[index].toBooleanStrict()
            val mode = fields[1].toInt()
            val rgb = fields[2].toInt()
            require(mode in 0..3 && rgb in 0..0xffffff)
            require(fields[9] in setOf("NAME", "SIZE", "DATE", "TYPE"))
            return PortableSettings(Appearance(mode, rgb, flag(3), flag(4), flag(5), flag(6),
                flag(7), flag(8)), fields[9], flag(10), flag(11), flag(12))
        }
    }
}
