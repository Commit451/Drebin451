package com.commit451.drebin451.model

/** Shared limits for project IDs, releases and their files. */
object BuildFiles {
    const val MAX_FILES = 32
    const val MAX_FILE_SIZE_BYTES = 1L shl 30
    const val MAX_ICON_BYTES = 2L * 1024 * 1024
    const val MAX_LABEL_LENGTH = 128
    private val projectIdPattern = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
    private val separator = Regex("[^a-z0-9._-]+")

    fun isValidProjectId(id: String): Boolean = projectIdPattern.matches(id)

    /** Count Unicode code points consistently on Android, web, and the server. */
    fun isValidLabel(text: String): Boolean {
        var characters = 0
        var index = 0
        while (index < text.length) {
            val c = text[index++]
            if (++characters > MAX_LABEL_LENGTH || c.isISOControl() || c == '\u2028' || c == '\u2029') return false
            if (c.isLowSurrogate()) return false
            if (c.isHighSurrogate() && text.getOrNull(index++)?.isLowSurrogate() != true) return false
        }
        return true
    }

    /** A suggestion only. The chosen ID stays the same across platforms and releases. */
    fun suggestedProjectId(fileName: String): String = fileName.substringBeforeLast('.')
        .ifBlank { fileName }.lowercase().replace(separator, "-")
        .trim('.', '-', '_').take(100)

    private val reserved = Regex("(con|prn|aux|nul|clock\\$|conin\\$|conout\\$|(?:com|lpt)[1-9¹²³])", RegexOption.IGNORE_CASE)

    /** Each archive must extract to distinct ordinary files at the root, even on macOS/Windows. */
    fun isValidFileName(name: String): Boolean = name.isNotBlank() && name != "." && name != ".." &&
        name.encodeToByteArray().size <= 255 && name == name.trim() && !name.endsWith('.') &&
        !reserved.matches(name.substringBefore('.').trimEnd()) && name.none {
            it.isISOControl() || it in "/\\\":*?<>|'\u061c\u200e\u200f" ||
                it in '\u2028'..'\u202e' || it in '\u2066'..'\u2069'
        }
}
