package io.github.abdullahamr871.neuropad.adb

/**
 * What the user typed into the pairing notification: normally just the six digit code. On a
 * phone where the pairing port is not found by itself, "port code" works too.
 */
data class PairingEntry(val code: String, val port: Int = 0) {
    companion object {
        private val PORT_AND_CODE = Regex("^(?:.*[:\\s])?(\\d{4,5})[\\s,:]+(\\d{6})$")

        fun parse(text: String): PairingEntry? {
            val trimmed = text.trim()
            PORT_AND_CODE.find(trimmed)?.let { match ->
                val port = match.groupValues[1].toInt()
                if (port in 1024..65535) return PairingEntry(match.groupValues[2], port)
            }
            val digits = trimmed.filterNot { it == ' ' || it == '-' }
            return if (digits.length == 6 && digits.all { it in '0'..'9' }) PairingEntry(digits) else null
        }
    }
}
