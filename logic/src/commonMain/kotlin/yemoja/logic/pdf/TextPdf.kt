package yemoja.logic.pdf

import kotlin.math.roundToLong

/*
 * A document of lines of text, written as a PDF.
 *
 * See ../../../../../../doc.md — the layer's own document is logic/doc.md.
 */

/**
 * TextPdf writes lines of text as a PDF, in fonts every reader of one already holds.
 *
 * **Helvetica and its bold, unembedded, in the Windows Latin encoding.** Every PDF reader carries
 * them, so the file needs no font of its own and no library to make one. The cost is the
 * character set: Western European letters print, and anything outside it, Greek or Cyrillic or
 * Chinese, prints as `?`. `FEAT-27`.
 *
 * **The whole file is ASCII.** A character past 127 is written as an octal escape inside its
 * string, so the document is text and is written as text, and its offsets are counted in
 * characters. Nothing is compressed.
 *
 * Lines are wrapped by an estimate of their width rather than by the fonts' metrics, which this
 * does not carry. The estimate errs wide for ordinary text, so a wrapped line is sometimes shorter
 * than it need be. A line of wide capitals can still run past the right margin.
 */
object TextPdf {

    /** Style is how a line is set: its size and its weight. */
    enum class Style(val size: Double, val bold: Boolean) {
        TITLE(18.0, true),
        HEADING(12.0, true),
        BODY(11.0, false),
        NOTE(9.0, false),
    }

    /**
     * Line is one line of the document, with a box to tick before it where [ticked] is set.
     *
     * An [indented] line starts where a ticked line's text does, with no box. Immutable.
     */
    class Line(
        val text: String,
        val style: Style = Style.BODY,
        val ticked: Boolean = false,
        val indented: Boolean = false,
    )

    /** [lines] as a PDF, on as many A4 pages as they need. */
    fun write(lines: List<Line>): String {
        val pages = paged(lines)
        val objects = ArrayList<String>()
        val firstPage = FIRST_PAGE
        val kids = pages.indices.joinToString(" ") { "${firstPage + 2 * it} 0 R" }
        objects += "<< /Type /Catalog /Pages 2 0 R >>"
        objects += "<< /Type /Pages /Kids [$kids] /Count ${pages.size} >>"
        objects += font("Helvetica")
        objects += font("Helvetica-Bold")
        for ((index, content) in pages.withIndex()) {
            val contents = firstPage + 2 * index + 1
            objects += "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $WIDTH $HEIGHT] " +
                "/Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents $contents 0 R >>"
            objects += "<< /Length ${content.length} >>\nstream\n$content\nendstream"
        }
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = ArrayList<Int>()
        for ((index, body) in objects.withIndex()) {
            offsets += out.length
            out.append("${index + 1} 0 obj\n").append(body).append("\nendobj\n")
        }
        val xref = out.length
        out.append("xref\n0 ${objects.size + 1}\n0000000000 65535 f \n")
        for (offset in offsets) out.append(offset.toString().padStart(10, '0')).append(" 00000 n \n")
        out.append("trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        return out.toString()
    }

    private fun font(name: String): String =
        "<< /Type /Font /Subtype /Type1 /BaseFont /$name /Encoding /WinAnsiEncoding >>"

    /** The content stream of each page, a new page begun wherever the next line would not fit. */
    private fun paged(lines: List<Line>): List<String> {
        val pages = ArrayList<String>()
        var page = StringBuilder()
        var y = HEIGHT - MARGIN
        var first = true
        for (line in lines) {
            val style = line.style
            val leading = style.size * LEADING
            val before = if (first) 0.0 else spaceBefore(style)
            val indent = if (line.ticked || line.indented) TICK_INDENT else 0.0
            for ((part, text) in wrapped(line.text, style, WIDTH - 2 * MARGIN - indent).withIndex()) {
                val needed = (if (part == 0) before else 0.0) + leading
                if (y - needed < MARGIN) {
                    pages += page.toString()
                    page = StringBuilder()
                    y = HEIGHT - MARGIN
                } else {
                    y -= if (part == 0) before else 0.0
                }
                y -= leading
                if (line.ticked && part == 0) {
                    val side = style.size * TICK_SIZE
                    page.append("0.6 w ${number(MARGIN)} ${number(y - side * 0.1)} ")
                        .append("${number(side)} ${number(side)} re S\n")
                }
                val face = if (style.bold) "F2" else "F1"
                page.append("BT /$face ${number(style.size)} Tf ${number(MARGIN + indent)} ${number(y)} Td ")
                    .append("(").append(escaped(text)).append(") Tj ET\n")
            }
            first = false
        }
        pages += page.toString()
        return pages
    }

    private fun spaceBefore(style: Style): Double = when (style) {
        Style.TITLE, Style.HEADING -> style.size * 0.8
        else -> 0.0
    }

    /** [text] broken at spaces into lines no wider than [width] by the estimate, a longer word cut. */
    internal fun wrapped(text: String, style: Style, width: Double): List<String> {
        val most = (width / (style.size * if (style.bold) BOLD_EM else REGULAR_EM)).toInt().coerceAtLeast(1)
        val lines = ArrayList<String>()
        var current = StringBuilder()
        for (word in text.split(' ')) {
            var rest = word
            while (rest.length > most) {
                if (current.isNotEmpty()) {
                    lines += current.toString()
                    current = StringBuilder()
                }
                lines += rest.take(most)
                rest = rest.drop(most)
            }
            val joined = if (current.isEmpty()) rest.length else current.length + 1 + rest.length
            if (joined > most) {
                lines += current.toString()
                current = StringBuilder(rest)
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(rest)
            }
        }
        lines += current.toString()
        return lines
    }

    /**
     * [text] as the inside of a PDF string.
     *
     * ASCII as itself, the rest as octal, and `?` where the encoding has no place for a character.
     */
    internal fun escaped(text: String): String {
        val out = StringBuilder()
        for (char in text) {
            val code = winAnsiOf(char)
            when {
                code == null -> out.append('?')
                char == '(' || char == ')' || char == '\\' -> out.append('\\').append(char)
                code in PRINTABLE -> out.append(char)
                else -> out.append('\\').append(code.toString(8).padStart(3, '0'))
            }
        }
        return out.toString()
    }

    /** Where [char] sits in the fonts' Windows Latin encoding, or null where it has no place. */
    private fun winAnsiOf(char: Char): Int? {
        val code = char.code
        return when {
            code in PRINTABLE -> code
            code in 0xA0..0xFF -> code
            else -> WIN_ANSI_EXTRA[char]
        }
    }

    /** [value] to two decimals at most, with a point whatever the machine's locale. */
    private fun number(value: Double): String {
        val hundredths = (value * 100).roundToLong()
        val whole = hundredths / 100
        val fraction = (hundredths % 100).toInt()
        return when {
            fraction == 0 -> whole.toString()
            fraction % 10 == 0 -> "$whole.${fraction / 10}"
            else -> "$whole.${fraction.toString().padStart(2, '0')}"
        }
    }

    /** A4, in points. */
    private const val WIDTH = 595.0
    private const val HEIGHT = 842.0
    private const val MARGIN = 56.0

    /** A line's height as a multiple of its type's size. */
    private const val LEADING = 1.4

    /** The widest an average character is taken to be, as a fraction of the type's size. */
    private const val REGULAR_EM = 0.55
    private const val BOLD_EM = 0.6

    /** How far text with a box before it is set in, and the box's side as a fraction of the type's size. */
    private const val TICK_INDENT = 18.0
    private const val TICK_SIZE = 0.8

    /** The catalog, the page tree and two fonts come first, so the first page is the fifth object. */
    private const val FIRST_PAGE = 5

    private val PRINTABLE = 0x20..0x7E

    /** The characters the encoding puts between 128 and 159, where Latin-1 has none. */
    private val WIN_ANSI_EXTRA: Map<Char, Int> = mapOf(
        '€' to 0x80, '‚' to 0x82, 'ƒ' to 0x83, '„' to 0x84, '…' to 0x85, '†' to 0x86, '‡' to 0x87,
        'ˆ' to 0x88, '‰' to 0x89, 'Š' to 0x8A, '‹' to 0x8B, 'Œ' to 0x8C, 'Ž' to 0x8E, '‘' to 0x91,
        '’' to 0x92, '“' to 0x93, '”' to 0x94, '•' to 0x95, '–' to 0x96, '—' to 0x97, '˜' to 0x98,
        '™' to 0x99, 'š' to 0x9A, '›' to 0x9B, 'œ' to 0x9C, 'ž' to 0x9E, 'Ÿ' to 0x9F,
    )
}
