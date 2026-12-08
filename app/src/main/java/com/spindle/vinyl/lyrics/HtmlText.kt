package com.spindle.vinyl.lyrics

/** HTML character references, decoded without Android's Html (so it runs in plain-JVM tests). */
internal object HtmlText {
    private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z][a-zA-Z0-9]{1,31});")

    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "ndash" to "–", "mdash" to "—", "hellip" to "…", "lsquo" to "‘", "rsquo" to "’",
        "ldquo" to "“", "rdquo" to "”", "middot" to "·", "copy" to "©", "reg" to "®", "eacute" to "é",
    )

    /** "&#58;", "&#x3A;", "&amp;" and the other common names; unknown ones are left as they are. */
    fun decode(s: String): String {
        if (s.indexOf('&') < 0) return s
        return ENTITY.replace(s) { m ->
            val body = m.groupValues[1]
            if (body.startsWith("#")) {
                val code = if (body.length > 1 && (body[1] == 'x' || body[1] == 'X')) body.substring(2).toIntOrNull(16) else body.substring(1).toIntOrNull()
                if (code == null || code == 0 || code > 0x10FFFF || code in 0xD800..0xDFFF) m.value else String(Character.toChars(code))
            } else {
                NAMED[body] ?: NAMED[body.lowercase()] ?: m.value
            }
        }
    }
}
