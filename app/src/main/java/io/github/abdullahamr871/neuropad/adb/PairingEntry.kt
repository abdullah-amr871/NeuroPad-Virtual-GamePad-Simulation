package io.github.abdullahamr871.neuropad.adb

/**
 * What the user typed into the pairing notification: normally just the six digit code. On a
 * phone where the pairing port is not found by itself, "port code" works too.
 *
 * Deliberately without a regular expression: Android's engine rejects patterns that the JVM
 * running the unit tests accepts (it reads "[:" as the start of a named class).
 */
data class PairingEntry(val code: String, val port: Int = 0) {
    companion object {
        fun parse(text: String): PairingEntry? {
            // Arabic and other keyboards may type their own digits.
            val normal = text.map { if (it.isDigit()) '0' + Character.digit(it, 10) else it }.joinToString("")
            val groups = normal.split(' ', ':', ',', '-', '\n', '\t').filter { it.isNotEmpty() }
            if (groups.isEmpty()) return null
            val last = groups.last()
            val before = groups.getOrNull(groups.size - 2)
            if (last.isCode() && before != null) {
                val port = before.takeIf { it.length in 4..5 && it.all(Char::isDigit) }?.toInt() ?: 0
                return if (port in 1024..65535) PairingEntry(last, port) else null
            }
            val joined = groups.joinToString("")
            return if (joined.isCode()) PairingEntry(joined) else null
        }

        private fun String.isCode() = length == 6 && all { it in '0'..'9' }
    }
}
