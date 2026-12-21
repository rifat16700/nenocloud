package com.drdisagree.teledrive.core.files

/**
 * Builds a sort key whose plain lexicographic order matches natural ("file 2" before "file 10")
 * order. Stored on rows so SQLite can sort and page by an index instead of comparing in memory.
 *
 * Digit runs are encoded as their length (two digits) followed by the digits without leading
 * zeros, and everything else is lowercased. Two-digit lengths order "9" before "10" and any
 * shorter number before any longer one, up to 99 digits.
 */
object NaturalOrder {

    fun key(name: String): String {
        val out = StringBuilder(name.length + 8)
        var index = 0
        while (index < name.length) {
            val char = name[index]
            if (char in '0'..'9') {
                var end = index
                while (end < name.length && name[end] in '0'..'9') end++
                var start = index
                while (start < end - 1 && name[start] == '0') start++
                val digits = name.substring(start, end)
                out.append(digits.length.coerceAtMost(MAX_DIGITS).toString().padStart(2, '0'))
                out.append(digits)
                index = end
            } else {
                out.append(char.lowercaseChar())
                index++
            }
        }
        return out.toString()
    }

    private const val MAX_DIGITS = 99
}
