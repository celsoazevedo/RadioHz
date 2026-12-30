package com.celsoazevedo.radiohz.playback

/**
 * The value of the field [name] in [text], a station's song information written as fields,
 * `text="So What" song_spot="M"`: what stands between the quote after `name=` and the next quote. A
 * field whose name only ends in [name] is another field. Null when [text] has no such field, or
 * none that ends. It reads [text] once; the caller caps it, as it is text from the network.
 */
internal fun quotedField(text: String, name: String): String? {
    val opening = "$name=\""
    var start = text.indexOf(opening)
    while (start > 0 && (text[start - 1].isLetterOrDigit() || text[start - 1] == '_')) {
        start = text.indexOf(opening, start + 1)
    }
    if (start < 0) return null
    val value = start + opening.length
    val end = text.indexOf('"', value)
    return if (end < 0) null else text.substring(value, end)
}
