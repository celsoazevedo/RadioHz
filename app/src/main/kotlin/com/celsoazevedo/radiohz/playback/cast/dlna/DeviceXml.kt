package com.celsoazevedo.radiohz.playback.cast.dlna

import android.util.Xml
import java.io.IOException
import java.io.StringReader
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException

/** An element of what a device sent: its name without a prefix, its own text and its children. */
internal class XmlNode(val name: String) {
    val children = mutableListOf<XmlNode>()
    private val own = StringBuilder()

    val text: String
        get() = own.toString().trim()

    fun addText(more: String) {
        own.append(more)
    }

    fun child(name: String): XmlNode? = children.find { it.name == name }

    /** This element and every one below it, in the order they are written. */
    fun all(): Sequence<XmlNode> = sequence {
        yield(this@XmlNode)
        children.forEach { yieldAll(it.all()) }
    }

    /** The first element called [name], at any depth. */
    fun find(name: String): XmlNode? = all().find { it.name == name }
}

/**
 * Reads XML a device sent, or null when it is not something to read. Devices write it badly, so
 * this takes a byte-order mark, what stands before the first element and after the last, prefixes
 * that nothing declares, and a bare ampersand. They may also be hostile: a document that declares a
 * type, and so could declare entities or name files, is refused, as is one deeper than [MAX_DEPTH]
 * or of more than [MAX_NODES] elements. Its size is capped where it is read.
 */
internal fun parseDeviceXml(bytes: ByteArray): XmlNode? {
    val text = decode(bytes)
    val start = text.indexOf('<')
    if (start < 0 || text.contains("<!DOCTYPE", ignoreCase = true)) return null
    return try {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setFeature(Xml.FEATURE_RELAXED, true)
        parser.setInput(StringReader(text.substring(start)))
        readTree(parser)
    } catch (_: XmlPullParserException) {
        null
    } catch (_: IOException) {
        null
    } catch (_: RuntimeException) {
        // The parser's own faults on input it did not expect.
        null
    }
}

private fun readTree(parser: XmlPullParser): XmlNode? {
    val open = ArrayDeque<XmlNode>()
    var nodes = 0
    while (true) {
        when (parser.next()) {
            XmlPullParser.START_TAG -> {
                if (open.size >= MAX_DEPTH || ++nodes > MAX_NODES) return null
                val node = XmlNode(parser.name.substringAfterLast(':'))
                open.lastOrNull()?.children?.add(node)
                open.addLast(node)
            }
            XmlPullParser.TEXT -> open.lastOrNull()?.addText(parser.text.orEmpty())
            XmlPullParser.END_TAG -> {
                val closed = open.removeLastOrNull() ?: return null
                if (open.isEmpty()) return closed
            }
            // Cut short: what was there may be missing what matters.
            XmlPullParser.END_DOCUMENT -> return null
        }
    }
}

/** The text of [bytes]: UTF-8, unless a byte-order mark or the declaration says otherwise. */
private fun decode(bytes: ByteArray): String {
    fun starts(vararg mark: Int) =
        bytes.size >= mark.size && mark.indices.all { bytes[it] == mark[it].toByte() }
    val declared = String(bytes, 0, minOf(bytes.size, DECLARATION), Charsets.ISO_8859_1).lowercase()
    val charset =
        when {
            starts(0xFE, 0xFF) || starts(0xFF, 0xFE) -> Charsets.UTF_16
            LATIN.any { it in declared.substringBefore("?>") } -> Charsets.ISO_8859_1
            else -> Charsets.UTF_8
        }
    return String(bytes, charset)
}

private val LATIN = listOf("iso-8859-1", "windows-1252")

/** How far into a document its declaration is looked for. */
private const val DECLARATION = 200

private const val MAX_DEPTH = 32
private const val MAX_NODES = 5_000

/** [text] as the content of an element or an attribute, without what XML cannot hold. */
internal fun xmlText(text: String): String = buildString {
    var i = 0
    while (i < text.length) {
        val c = text.codePointAt(i)
        i += Character.charCount(c)
        when {
            c == '&'.code -> append("&amp;")
            c == '<'.code -> append("&lt;")
            c == '>'.code -> append("&gt;")
            c == '"'.code -> append("&quot;")
            c == '\''.code -> append("&apos;")
            c == 0x9 || c == 0xA || c == 0xD -> append(' ')
            c in 0x20..0xD7FF || c in 0xE000..0xFFFD || c >= 0x10000 -> appendCodePoint(c)
        }
    }
}
