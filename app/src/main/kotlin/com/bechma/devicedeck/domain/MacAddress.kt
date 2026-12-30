package com.bechma.devicedeck.domain

@JvmInline
value class MacAddress private constructor(val normalized: String) {

    fun toBytes(): ByteArray {
        val parts = normalized.split(':')
        return ByteArray(6) { index -> parts[index].toInt(16).toByte() }
    }

    override fun toString(): String = normalized

    companion object {
        private val HEX_ONLY_REGEX = Regex("^[0-9A-Fa-f]{12}$")

        fun parseOrNull(input: String): MacAddress? {
            val compact = input.trim()
                .replace(":", "")
                .replace("-", "")
                .replace(".", "")
                .replace(" ", "")
            if (!HEX_ONLY_REGEX.matches(compact)) return null
            val formatted = compact.uppercase()
                .chunked(2)
                .joinToString(":")
            return MacAddress(formatted)
        }

        fun parse(input: String): MacAddress =
            parseOrNull(input)
                ?: throw IllegalArgumentException(
                    "Invalid MAC address '$input'. Expected 12 hexadecimal digits (e.g. AA:BB:CC:DD:EE:FF).",
                )
    }
}
