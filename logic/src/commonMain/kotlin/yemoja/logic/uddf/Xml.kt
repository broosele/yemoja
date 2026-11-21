package yemoja.logic.uddf

import nl.adaptivity.xmlutil.EventType
import nl.adaptivity.xmlutil.XmlException
import nl.adaptivity.xmlutil.XmlReader
import nl.adaptivity.xmlutil.xmlStreaming

/*
 * A document read into a tree, which is all the XML this layer wants to know about.
 *
 * See ../../../../../../doc.md — the mapping this feeds is logic/uddf.md.
 */

/**
 * Tag is one element of a document: what it is called, what it carries and what it says.
 *
 * Not called an element, which is [yemoja.data.Element]'s word here for one value of several.
 *
 * **Names are local ones.** A prefix and the namespace behind it are dropped, because the only
 * documents read here are UDDF ones and a UDDF file puts everything in one namespace. A document
 * that mixed two would have its names run together, which is a reason to look at this again
 * rather than something the mapping can meet today.
 *
 * Immutable.
 */
internal class Tag(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<Tag>,
    /** The text directly inside it, with what its children say left out. */
    val said: String,
) {

    /** Every child called [name], in the order the document holds them. */
    fun all(name: String): List<Tag> = children.filter { it.name == name }

    /** The first child called [name], or absent where it has none. */
    fun one(name: String): Tag? = children.firstOrNull { it.name == name }

    /** What the first child called [name] says, or absent where it says nothing. */
    fun text(name: String): String? = one(name)?.said?.trim()?.ifEmpty { null }

    /**
     * The first tag called [name] anywhere inside this one, or absent where there is none.
     *
     * **[apart] is not gone into.** A dive's fields are spread over `informationbeforedive` and
     * `informationafterdive`, and which of the two holds a given one is a detail of the format
     * this mapping would rather not repeat. Searching for the name finds it either way; the
     * samples are excluded because a waypoint carries names a dive also uses.
     */
    fun find(name: String, apart: Set<String> = emptySet()): Tag? {
        for (child in children) {
            if (child.name == name) return child
            if (child.name in apart) continue
            child.find(name, apart)?.let { return it }
        }
        return null
    }

    /**
     * Every tag called [name] anywhere inside this one, not going into [apart].
     *
     * What [find] does for one, for all of them. Used to gather the items a document holds
     * wherever it happens to keep them, which spares this reader from knowing the shape of every
     * container the format wraps them in.
     */
    fun everywhere(name: String, apart: Set<String> = emptySet()): List<Tag> {
        val found = ArrayList<Tag>()
        for (child in children) {
            if (child.name == name) found += child
            else if (child.name !in apart) found += child.everywhere(name, apart)
        }
        return found
    }

    /** Everything said inside this tag and everything inside that, run together. */
    fun everything(): String =
        (said + children.joinToString("") { it.everything() }).trim()
}

/**
 * UddfFormatException is thrown where a document is not one, or is not UDDF.
 *
 * What reads the XML is not named outside this package, so a caller catches one thing rather
 * than whatever the reader of the day happens to raise.
 */
class UddfFormatException(message: String) : Exception(message)

/** [text] as a tree. Throws [UddfFormatException] where it is not a document. */
internal fun tagsIn(text: String): Tag {
    val reader = try {
        xmlStreaming.newGenericReader(text)
    } catch (refused: XmlException) {
        throw UddfFormatException(refused.message ?: "it is not XML")
    }
    try {
        while (reader.hasNext()) {
            if (reader.next() == EventType.START_ELEMENT) return tagAt(reader)
        }
    } catch (refused: XmlException) {
        throw UddfFormatException(refused.message ?: "it is not XML")
    }
    throw UddfFormatException("it should hold at least one tag, and held none")
}

/** The tag the reader has just started, and everything inside it. */
private fun tagAt(reader: XmlReader): Tag {
    val name = reader.localName
    val attributes = LinkedHashMap<String, String>()
    for (at in 0..<reader.attributeCount) {
        attributes[reader.getAttributeLocalName(at)] = reader.getAttributeValue(at)
    }
    val children = ArrayList<Tag>()
    val said = StringBuilder()
    while (reader.hasNext()) {
        when (reader.next()) {
            EventType.START_ELEMENT -> children += tagAt(reader)
            EventType.END_ELEMENT -> return Tag(name, attributes, children, said.toString())
            // An entity reference is an event of its own and carries what it stands for, so a
            // `&amp;` in a diver's notes is a character rather than a gap.
            EventType.TEXT, EventType.CDSECT, EventType.ENTITY_REF -> said.append(reader.text)
            else -> Unit
        }
    }
    return Tag(name, attributes, children, said.toString())
}

/**
 * [bytes] as text, in the encoding a byte-order mark or the XML declaration names, and UTF-8 where
 * neither names one, which is XML's own default.
 *
 * Only what a logbook has been met in: UTF-8, UTF-16 by its mark, ISO-8859-1 and Windows-1252.
 * Anything else is read as UTF-8, as all of it used to be.
 */
internal fun decoded(bytes: ByteArray): String {
    fun at(index: Int): Int = bytes[index].toInt() and 0xFF
    if (bytes.size >= 2 && at(0) == 0xFE && at(1) == 0xFF) return wide(bytes, bigEndian = true)
    if (bytes.size >= 2 && at(0) == 0xFF && at(1) == 0xFE) return wide(bytes, bigEndian = false)
    // The declaration is in ASCII whatever it goes on to declare, so it reads the same either way.
    val head = CharArray(minOf(bytes.size, DECLARATION)) { at(it).toChar() }.concatToString()
    val named = ENCODING.find(head.substringBefore("?>"))?.groupValues?.get(1)?.lowercase()
    return when (named) {
        "iso-8859-1", "latin1", "iso_8859-1" -> CharArray(bytes.size) { at(it).toChar() }.concatToString()
        "windows-1252", "cp1252" -> CharArray(bytes.size) { index ->
            val byte = at(index)
            if (byte in 0x80..0x9F) WINDOWS_1252[byte - 0x80] else byte.toChar()
        }.concatToString()

        else -> bytes.decodeToString()
    }
}

/** [bytes] read two at a time after their mark. */
private fun wide(bytes: ByteArray, bigEndian: Boolean): String {
    val out = StringBuilder((bytes.size - 2) / 2)
    var index = 2
    while (index + 1 < bytes.size) {
        val first = bytes[index].toInt() and 0xFF
        val second = bytes[index + 1].toInt() and 0xFF
        out.append((if (bigEndian) (first shl 8) or second else (second shl 8) or first).toChar())
        index += 2
    }
    return out.toString()
}

/** How far into a file its declaration is looked for, in bytes. */
private const val DECLARATION = 200

private val ENCODING = Regex("""encoding\s*=\s*["']([A-Za-z0-9._-]+)["']""")

/** What Windows-1252 puts at 0x80 to 0x9F, where ISO-8859-1 has control characters. */
private const val WINDOWS_1252 =
    "€\u0081‚ƒ„…†‡ˆ‰Š‹Œ\u008DŽ\u008F" +
        "\u0090‘’“”•–—˜™š›œ\u009DžŸ"
